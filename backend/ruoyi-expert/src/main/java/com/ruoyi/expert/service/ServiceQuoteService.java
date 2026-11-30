package com.ruoyi.expert.service;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import com.ruoyi.expert.domain.ExpertProfile;
import com.ruoyi.expert.domain.ServicePreparation.Expert;
import com.ruoyi.expert.domain.ServicePreparation.Workload;
import java.util.UUID;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONWriter;
import com.alibaba.fastjson2.TypeReference;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.ServiceFinance.Estimate;
import com.ruoyi.expert.domain.ServiceFinance.Item;
import com.ruoyi.expert.domain.ServiceFinance.Standard;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 预算和派单共用的人民币测算规则。仅提交审批或正式派单时由调用方事务冻结快照。 */
@Service
public class ServiceQuoteService {
    private final JdbcTemplate db;

    public ServiceQuoteService(JdbcTemplate db) {
        this.db = db;
    }

    public Estimate initial(String serviceType, String region, int expertCount, int personDays) {
        require(expertCount >= 1 && expertCount <= 100 && personDays >= expertCount
                && personDays <= expertCount * 365, "预计专家人数须为 1 至 100 人，每位专家的预计工作天数为 1 至 365 天");
        return initial(serviceType, region, List.of(new Workload("GENERAL", "DAY", expertCount, personDays)));
    }

    public boolean enabled(String dictionary, String code) {
        return code != null && db.queryForObject("""
                select count(*) from sys_dict_data where dict_type=? and dict_value=? and status='0'
                """, Integer.class, "service_" + dictionary, code) > 0;
    }

    String label(String dictionary, String code) {
        var labels = db.queryForList("""
                select dict_label from sys_dict_data where dict_type=? and dict_value=? and status='0'
                order by dict_sort,dict_code limit 1
                """, String.class, "service_" + dictionary, code);
        return labels.isEmpty() ? code : labels.getFirst();
    }

    static void requireDailyUnit(String unit) {
        require("DAY".equals(unit), "专家服务费仅按天计价，请填写工作天数");
    }

    public void validateWorkloads(List<Workload> workloads) {
        require(workloads != null && !workloads.isEmpty() && workloads.size() <= 100, "请填写预计专家工作量");
        int count = 0;
        for (var w : workloads) {
            requireDailyUnit(w == null ? null : w.unit());
            require(enabled("grade", w.grade()) && enabled("unit", w.unit())
                    && w.people() != null && w.people() > 0 && w.people() <= 100 && w.quantity() != null
                    && w.quantity() >= w.people() && w.quantity() <= 365 * w.people(), "请核对人数、档位和总工作量");
            count += w.people();
        }
        require(count <= 100, "预计专家总人数最多为 100");
    }

    public Estimate initial(String type, String region, List<Workload> workloads) {
        validateWorkloads(workloads);
        return calculate(type, region, workloads.stream().map(w -> new Entry(null, w)).toList());
    }

    private Map<String, Set<String>> gradesByTitle() {
        var grades = new LinkedHashMap<String, Set<String>>();
        var rows = db.queryForRowSet("""
                select dict_value,dict_label from sys_dict_data where dict_type='service_title_grade' and status='0'
                """);
        while (rows.next()) {
            String title = ExpertProfile.normalizeProfessionalTitle(rows.getString("dict_value"));
            grades.computeIfAbsent(title, key -> new LinkedHashSet<>()).add(rows.getString("dict_label"));
        }
        return grades;
    }

    void validateProfileTitle(ExpertProfile profile, ExpertProfile previous) {
        String title = profile.getProfessionalTitle();
        if (title == null || title.isEmpty() || (previous != null && title.equals(previous.getProfessionalTitle()))) {
            return;
        }
        require(gradesByTitle().getOrDefault(title, Set.of()).size() == 1,
                "职称「" + title + "」未对应唯一的计价档位，请从职称职务列表中重新选择或联系管理员核对职称映射");
    }

    public Estimate arrangement(String type, String region, List<Expert> experts) {
        var entries = new ArrayList<Entry>();
        var titleGrades = gradesByTitle();
        for (var e : experts) {
            var titles = db.queryForList("select professional_title from expert_profile where user_id=?",
                    String.class, e.userId());
            String title = titles.isEmpty() ? null : ExpertProfile.normalizeProfessionalTitle(titles.getFirst());
            var grades = title == null || title.isEmpty()
                    ? db.queryForList("""
                            select distinct d.dict_label from sys_dict_data d
                            where d.dict_type='service_expert_grade' and d.status='0' and d.dict_value=?
                              and not exists(select 1 from expert_profile p where p.user_id=?
                                  and nullif(trim(p.professional_title),'') is not null)
                            """, String.class, e.userId().toString(), e.userId())
                    : List.copyOf(titleGrades.getOrDefault(title, Set.of()));
            require(grades.size() == 1, "专家 " + e.userId() + " 的档案职称尚未映射到计价档位，请先补配");
            entries.add(new Entry(e.userId(), new Workload(grades.getFirst(), e.billingUnit(), 1, e.workDays())));
        }
        validateWorkloads(entries.stream().map(Entry::work).toList());
        return calculate(type, region, entries);
    }

    private record Entry(Long expert, Workload work) {
    }

    private Standard standard(String type, String grade) {
        var rates = db.query(
                """
                select standard_version,unit_rate,travel_per_person from expert_service_fee_standard
                where service_type=? and grade=? and billing_unit='DAY' and enabled=1 and effective_at<=current_timestamp
                order by is_demo asc,effective_at desc,standard_version desc limit 1
                """,
                (r, i) -> new Standard(r.getString(1), r.getBigDecimal(2), r.getBigDecimal(3)), type, grade);
        require(!rates.isEmpty(), "当前服务类型和职称档位尚无生效日费率，请先配置费用标准");
        return rates.getFirst();
    }

    private Estimate calculate(String type, String region, List<Entry> entries) {
        require(enabled("service_type", type) && enabled("region", region), "请选择已启用的服务类型和地区类别");
        var items = new ArrayList<Item>();
        var versions = new LinkedHashSet<String>();
        Map<Long, Integer> quantities = new LinkedHashMap<>();
        int days = 0, people = 0;
        for (var entry : entries) {
            var w = entry.work();
            var rate = standard(type, w.grade());
            versions.add(rate.version());
            String basis = w.grade() + " · " + rate.dailyRate() + " 元/天 × " + w.quantity();
            items.add(new Item("SERVICE", rate.dailyRate().multiply(BigDecimal.valueOf(w.quantity())), basis,
                    entry.expert(), w.grade(), w.unit(), w.quantity(), rate.dailyRate(), rate.version()));
            if ("TRAVEL".equals(region)) {
                items.add(new Item("TRAVEL", rate.travelPerPerson().multiply(BigDecimal.valueOf(w.people())),
                        rate.travelPerPerson() + " 元/人 × " + w.people(), entry.expert(), w.grade(), "PERSON",
                        w.people(), rate.travelPerPerson(), rate.version()));
            }
            days += w.quantity();
            people += w.people();
            if (entry.expert() != null)
                quantities.put(entry.expert(), w.quantity());
        }
        var total = items.stream().map(Item::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        require(total.compareTo(new BigDecimal("99999999999999.99")) <= 0, "测算金额超过可登记范围");
        String version = versions.size() == 1 ? versions.iterator().next() : "MULTIPLE";
        return new Estimate(null, version, List.copyOf(items), total, type, region, days, people, quantities);
    }

    public List<Map<String, Object>> versions() {
        return db.queryForList("""
                select standard_version,service_type,grade,billing_unit,unit_rate as daily_rate,travel_per_person,
                       effective_at,enabled,is_demo from expert_service_fee_standard
                where billing_unit='DAY'
                order by effective_at desc,standard_version desc,service_type,grade
                """);
    }

    public void publish(String version, String type, String grade, String unit, BigDecimal rate,
            BigDecimal travel, java.time.LocalDateTime effective) {
        requireDailyUnit(unit);
        require(enabled("service_type", type) && enabled("grade", grade) && enabled("unit", unit),
                "请选择已启用的服务类型、职称档位和计价单位");
        db.update(
                """
                insert into expert_service_fee_standard
                (standard_version,service_type,grade,billing_unit,unit_rate,travel_per_person,is_demo,enabled,effective_at)
                values(?,?,?,?,?,?,0,1,?)
                """,
                version, type, grade, unit, rate, travel, effective);
    }

    public void save(String preparationId, int round, String stage, Estimate quote) {
        require(round > 0 && ("INITIAL".equals(stage) || "DISPATCH".equals(stage)), "预算测算阶段无效");
        db.update("""
                insert into expert_service_preparation_quote
                (quote_id,preparation_id,budget_round,stage,standard_version,service_type,region,
                 person_days,expert_count,expert_days,items,total) values(?,?,?,?,?,?,?,?,?,?,?,?)
                """, UUID.randomUUID().toString(), preparationId, round, stage, quote.standardVersion(),
                quote.serviceType(), quote.region(), quote.personDays(), quote.expertCount(),
                JSON.toJSONString(quote.expertDays(), JSONWriter.Feature.WriteNonStringKeyAsString),
                JSON.toJSONString(quote.items()), quote.total());
    }

    public Estimate saved(String preparationId, int round, String stage) {
        return db.query("""
                select * from expert_service_preparation_quote where preparation_id=? and budget_round=? and stage=?
                """, ServiceQuoteService::read, preparationId, round, stage).stream().findFirst().orElse(null);
    }

    Estimate dispatch(String orderId) {
        return db.query("""
                select q.* from expert_service_preparation p join expert_service_preparation_quote q
                on q.preparation_id=p.preparation_id where p.order_id=? and q.stage='DISPATCH'
                order by q.budget_round desc limit 1
                """, ServiceQuoteService::read, orderId).stream().findFirst().orElse(null);
    }

    private static Estimate read(ResultSet r, int index) throws SQLException {
        return new Estimate(r.getString("quote_id"), r.getString("standard_version"),
                JSON.parseArray(r.getString("items"), Item.class), r.getBigDecimal("total"),
                r.getString("service_type"), r.getString("region"), r.getInt("person_days"),
                r.getInt("expert_count"),
                JSON.parseObject(r.getString("expert_days"), new TypeReference<Map<Long, Integer>>() {
                }));
    }

    private static void require(boolean valid, String message) {
        if (!valid)
            throw new ServiceException(message);
    }
}
