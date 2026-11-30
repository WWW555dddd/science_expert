package com.ruoyi.expert.service;

import java.util.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.multipart.MultipartFile;
import com.ruoyi.expert.integration.ServicePrivateFileStore;
import com.ruoyi.expert.service.ServiceDocumentService.CheckedUpload;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.ServicePreparation.*;
import com.ruoyi.expert.domain.ServiceFinance.Estimate;
import com.ruoyi.expert.domain.ServiceTaskRequests;

@Service
public class ServicePreparationService {
    private final JdbcTemplate db;
    private final ServiceOperator operator;
    @org.springframework.beans.factory.annotation.Autowired
    private WorkflowStore workflowStore;
    private final ServiceTaskService tasks;
    private final ServicePreparationNumbers numbers;
    private final ServicePreparationInvitations invitations;
    @org.springframework.beans.factory.annotation.Autowired
    ServiceInvitationConsent consent;

    private final ServiceQuoteService quotes;
    private final ServicePrivateFileStore files;
    private final ServiceExpertAvailabilityService expertAvailability;

    public ServicePreparationService(JdbcTemplate db, ServiceOperator operator, ServiceTaskService tasks,
            ServiceQuoteService quotes, ServicePrivateFileStore files,
            ServiceExpertAvailabilityService expertAvailability) {
        this.files = files;
        this.quotes = quotes;
        this.expertAvailability = expertAvailability;
        this.db = db;
        this.operator = operator;
        this.tasks = tasks;
        this.numbers = new ServicePreparationNumbers(db);
        this.invitations = new ServicePreparationInvitations(db);
    }

    private static final String ACTIVE_ROLE_USERS = """
        from sys_user u join sys_user_role ur on ur.user_id=u.user_id join sys_role r on ur.role_id=r.role_id
        where u.status='0' and u.del_flag='0' and r.status='0' and r.del_flag='0'
        """;
    private static final String ROLE_USERS = ACTIVE_ROLE_USERS + " and u.dept_id=? and r.role_key=?";
    static final String DISPATCH_EXPERT_USERS = ACTIVE_ROLE_USERS + " and r.role_key='expert'";

    // 简化版按专家角色选人；档案标识仅用于关联，不作为资格或服务状态筛选条件。
    private static final String EXPERT_COLUMNS = """
        select distinct coalesce(nullif((select concat('',max(a.approved_id)) from expert_approved a where a.user_id=u.user_id),''),
          concat('EXPERT-',u.user_id)) approved_id,
          coalesce(nullif(trim(u.nick_name),''),nullif(trim(u.user_name),''),concat('专家 ',u.user_id)) real_name,u.user_id
        """;
    static final String EXPERTS = EXPERT_COLUMNS + ROLE_USERS + " order by real_name,u.user_id";
    private List<Map<String, Object>> dispatchExperts() {
        return db.queryForList(EXPERT_COLUMNS + DISPATCH_EXPERT_USERS + " order by real_name,u.user_id");
    }

    private boolean isDispatchExpert(Long user) {
        return user != null && db.queryForObject("select count(*) " + DISPATCH_EXPERT_USERS + " and u.user_id=?",
                Integer.class, user) > 0;
    }

    private boolean role(Long user, String role) {
        if (user == null)
            return false;
        String sql = "select count(*) " + ACTIVE_ROLE_USERS
                + " and u.dept_id=? and r.role_key=? and u.user_id=?";
        return db.queryForObject(sql, Integer.class,
                operator.organizationId(), role, user) > 0;
    }

    private static void require(boolean condition, String message) {
        if (!condition)
            throw new ServiceException(message);
    }

    private static boolean filled(String s) {
        return s != null && !s.isBlank();
    }

    private static boolean text(String s, int max) {
        return filled(s) && s.length() <= max;
    }

    private Long me() {
        return operator.userId();
    }

    private LocalDateTime now() {
        return workflowStore == null ? ServiceSchedule.now() : workflowStore.now();
    }

    private boolean assigned(Map<String, Object> p, String key, String role) {
        return Objects.equals(p.get(key), me()) && role(me(), role);
    }

    private boolean business(Map<String, Object> p) {
        return assigned(p, "business_operator_id", "business_operator");
    }

    private boolean applicant(Map<String, Object> p) {
        return business(p) || assigned(p, "customer_id", "service_customer");
    }

    private boolean financeUser(Long user) {
        return role(user, "service_finance") || role(user, "service_finance_senior");
    }

    private boolean budgetReader(Map<String, Object> demand) {
        return reviewer(demand) && ("REVIEW".equals(demand.get("status"))
                || db.queryForObject("""
                        select count(*) from expert_service_preparation_budget
                        where preparation_id=? and reviewer_id=?
                        """, Integer.class, demand.get("preparation_id"), me()) > 0);
    }

    private boolean reviewer(Map<String, Object> p) {
        if (!financeUser(me()) || Objects.equals(me(), p.get("applicant_id"))
                || Objects.equals(me(), p.get("business_operator_id")) || Objects.equals(me(), p.get("customer_id")))
            return false;
        return !beneficiaries(p, quotes).contains(me());
    }

    static Set<Long> beneficiaries(Map<String, Object> p, ServiceQuoteService quotes) {
        Set<Long> users = new HashSet<>();
        Arrangement a = arrangement(p);
        if (a != null && a.experts() != null)
            for (var e : a.experts())
                if (e != null)
                    users.add(e.userId());
        var q = quotes.saved(p.get("preparation_id").toString(), ((Number) p.get("budget_round")).intValue(),
                "INITIAL");
        if (q != null && q.expertDays() != null)
            users.addAll(q.expertDays().keySet());
        return users;
    }

    private static Arrangement arrangement(Map<String, Object> p) {
        return JSON.parseObject(Objects.toString(p.get("arrangement"), "null"), Arrangement.class);
    }

    private static boolean canEdit(Map<String, Object> p) {
        return p.get("approved_budget") != null && Set.of("APPROVED", "REVIEW").contains(p.get("status"));
    }

    private Map<String, Object> load(String id, boolean lock) {
        var rows = db.queryForList(
                "select * from expert_service_preparation where preparation_id=? and organization_id=?"
                        + (lock ? " for update" : ""),
                id, operator.organizationId());
        require(!rows.isEmpty(), "准备事项不存在");
        var p = rows.getFirst();
        var staff = db.queryForList(
                "select version staff_version,first_finance_id,second_finance_id,report_id,credit_id from expert_service_preparation_staff where preparation_id=?",
                id);
        if (staff.isEmpty())
            p.put("staff_version", 0);
        else
            p.putAll(staff.getFirst());
        return p;
    }

    public Map<String, Object> search(com.ruoyi.expert.domain.ServiceSearch filter) {
        var args = new ArrayList<Object>();
        var sql = new StringBuilder("""
                from expert_service_preparation p
                left join expert_service_demand_version v on v.preparation_id=p.preparation_id
                  and v.version=(select max(d.version) from expert_service_demand_version d where d.preparation_id=p.preparation_id)
                where p.organization_id=? and p.order_id is null and (
                    (p.business_operator_id=? and ?=1) or (p.customer_id=? and ?=1) or
                    (?=1 and p.customer_id<>? and p.business_operator_id<>? and coalesce(p.applicant_id,0)<>?
                     and (p.status='REVIEW' or exists(select 1 from expert_service_preparation_budget b
                         where b.preparation_id=p.preparation_id and b.reviewer_id=?))
                     and coalesce(json_contains(nullif(p.arrangement,''),json_object('userId',cast(? as unsigned)), '$.experts'),0)=0
                     and not exists(select 1 from expert_service_preparation_quote q where q.preparation_id=p.preparation_id
                         and q.budget_round=p.budget_round and q.stage='INITIAL'
                         and json_contains_path(q.expert_days,'one',concat('$."',?, '"')))))
                """);
        Collections.addAll(args, operator.organizationId(), me(), role(me(), "business_operator") ? 1 : 0,
                me(), role(me(), "service_customer") ? 1 : 0, financeUser(me()) ? 1 : 0, me(), me(), me(), me(), me(), me());
        if (filter.keyword() != null) {
            sql.append(" and (locate(?,p.source_ref)>0 or locate(?,json_unquote(json_extract(v.demand,'$.serviceScope')))>0)");
            Collections.addAll(args, filter.keyword(), filter.keyword());
        }
        if (filter.status() != null) { sql.append(" and p.status=?"); args.add(filter.status()); }
        if (filter.serviceType() != null) {
            sql.append(" and json_unquote(json_extract(v.demand,'$.serviceType'))=?");
            args.add(filter.serviceType());
        }
        if (filter.location() != null) {
            sql.append(" and (locate(?,json_unquote(json_extract(v.demand,'$.serviceLocation')))>0 or exists (select 1 from expert_service_demand_location dl where dl.preparation_id=p.preparation_id and dl.version=v.version and (locate(?,dl.area_path)>0 or locate(?,dl.address)>0)))");
            Collections.addAll(args, filter.location(), filter.location(), filter.location());
        }
        if (filter.fromDate() != null) { sql.append(" and p.created_at>=?"); args.add(filter.fromDate()); }
        if (filter.toDate() != null) { sql.append(" and p.created_at<?"); args.add(filter.toDate().plusDays(1)); }
        var total = db.queryForObject("select count(*) " + sql, Long.class, args.toArray());
        sql.append(" order by p.created_at desc,p.preparation_id limit ? offset ?");
        Collections.addAll(args, filter.pageSize(), (filter.pageNum()-1) * filter.pageSize());
        var rows = db.queryForList("select p.preparation_id,p.source_ref,p.status " + sql, args.toArray());
        return Map.of("rows", rows, "total", total);
    }

    private boolean orderWorker(String order) {
        return db.queryForObject(
                """
            select count(*) from expert_service_member m join expert_service_order o on o.order_id=m.order_id
            where o.organization_id=? and m.order_id=? and m.user_id=? and m.member_status='ACTIVE' and m.responsibility='BUSINESS'
            """,
                Integer.class, operator.organizationId(), order, me()) > 0;
    }

    public Map<String, Object> orderDetail(String order) {
        if (!role(me(), "business_operator") || !orderWorker(order))
            throw new ServiceException("仅本单经办可查阅原需求", 403);
        var ids = db.queryForList(
                "select preparation_id from expert_service_preparation where organization_id=? and order_id=?",
                String.class, operator.organizationId(), order);
        return ids.isEmpty() ? null : detail(ids.getFirst());
    }

    public Map<String, Object> detail(String id) {
        var p = load(id, false);
        boolean worker = business(p), customer = assigned(p, "customer_id", "service_customer");
        String order = (String) p.get("order_id");
        if (order != null && !(worker && orderWorker(order)))
            throw new ServiceException(customer ? "此需求已建单，请从服务工单查看服务结果" : "无权查看准备事项", 403);
        if (order == null && !(worker || customer || budgetReader(p)))
            throw new ServiceException("无权查看准备事项", 403);
        var name = namesForRequest();
        p.put("customerName", name.apply(p.get("customer_id")));
        p.put("businessOperatorName", name.apply(p.get("business_operator_id")));
        String state = p.get("status").toString();
        var versions = db.queryForList(
                "select version,demand,submitted_by,submitted_at from expert_service_demand_version where preparation_id=? order by version desc",
                id);
        for (var row : versions) {
            if (customer || worker)
                row.put("attachments", attachments(id, ((Number) row.get("version")).intValue()));
            row.put("demand", JSON.parseObject(row.get("demand").toString(), Demand.class));
            row.put("submittedAt", row.remove("submitted_at"));
            row.put("submittedBy", row.remove("submitted_by"));
            row.put("submitterName", name.apply(row.get("submittedBy")));
        }
        Demand demand = versions.isEmpty() ? null : (Demand) versions.getFirst().get("demand");
        p.put("demandVersion", versions.isEmpty() ? 0 : versions.getFirst().get("version"));
        p.put("demandHistory", versions);
        p.put("demand", demand);
        if (customer && !worker)
            return customerDetail(id, p);
        p.put("revision", revision(id));
        var decisions = db.queryForList(
                "select version,decision,note,reviewer_id,reviewed_at from expert_service_demand_intake where preparation_id=? order by version desc",
                id);
        for (var row : decisions) {
            row.put("reviewedAt", row.remove("reviewed_at"));
            row.put("reviewerName", name.apply(row.get("reviewer_id")));
        }
        p.put("intakeHistory", decisions);
        var budgets = db.queryForList(
                """
            select b.*,f.kind,f.source_role,f.previous_approved,f.approved_amount from expert_service_preparation_budget b
            left join expert_service_preparation_budget_fact f on b.preparation_id=f.preparation_id and b.budget_round=f.budget_round
            where b.preparation_id=? order by b.budget_round desc
            """,
                id);
        for (var budget : budgets) {
            budget.put("applicantName", name.apply(budget.get("applicant_id")));
            budget.put("reviewerName", name.apply(budget.get("reviewer_id")));
            budget.put("referenceEstimate",
                    quotes.saved(id, ((Number) budget.get("budget_round")).intValue(), "INITIAL"));
            if (budget.get("kind") == null)
                budget.put("kind", "INITIAL");
            budget.put("sourceRole", budget.get("source_role") != null ? budget.get("source_role")
                    : Objects.equals(p.get("customer_id"), budget.get("applicant_id")) ? "CUSTOMER" : "BUSINESS");
            budget.put("previousApproved", budget.get("previous_approved"));
            budget.put("approvedAmount",
                    "APPROVED".equals(budget.get("decision"))
                            ? Objects.requireNonNullElse(budget.get("approved_amount"), budget.get("amount"))
                            : null);
        }
        var returns = db.queryForList(
                "select * from expert_service_demand_return where preparation_id=? order by version desc", id);
        for (var change : returns)
            change.put("returnedByName", name.apply(change.get("returned_by")));
        p.put("demandReturns", returns);
        int invalidatedThrough = returns.isEmpty() ? 0
                : ((Number) returns.getFirst().get("budget_round")).intValue();
        for (var budget : budgets)
            budget.put("supersededDemand", ((Number) budget.get("budget_round")).intValue() <= invalidatedThrough);
        if (demand != null) {
            Estimate reference = budgets.stream()
                    .filter(b -> ((Number) b.get("budget_round")).intValue() > invalidatedThrough
                            && "INITIAL".equals(b.get("kind")))
                    .findFirst()
                    .map(b -> (Estimate) b.get("referenceEstimate")).orElse(null);
            try {
                p.put("initialEstimate", reference != null ? reference : initial(demand));
            } catch (ServiceException unavailable) {
                p.put("initialEstimateError", unavailable.getMessage());
            }
        }
        p.put("budgets", budgets);
        p.put("effectiveBudgetReviewerId", budgets.stream()
                .filter(b -> ((Number) b.get("budget_round")).intValue() > invalidatedThrough
                        && "APPROVED".equals(b.get("decision")))
                .findFirst().map(b -> b.get("reviewer_id")).orElse(null));
        if (!worker) {
            var result = new LinkedHashMap<String, Object>();
            for (String key : List.of("preparation_id", "source_ref", "source_system", "status", "demandVersion",
                    "demand", "customerName", "businessOperatorName", "budget_round", "approved_budget", "budgets",
                    "initialEstimate", "initialEstimateError")) {
                result.put(key, p.get(key));
            }
            result.put("canReview", "REVIEW".equals(state) && reviewer(p));
            return result;
        }
        p.put("canReturnDemand", worker && RETURNABLE.contains(state) && order == null);
        p.put("canStaff", worker && ("APPROVED".equals(state) || order != null));
        p.put("firstFinanceName", name.apply(p.get("first_finance_id")));
        p.put("secondFinanceName", name.apply(p.get("second_finance_id")));
        p.put("reportOfficerName", name.apply(p.get("report_id")));
        p.put("creditOfficerName", name.apply(p.get("credit_id")));
        if (worker) {
            var history = db.queryForList(
                    "select * from expert_service_preparation_staff_log where preparation_id=? order by version desc",
                    id);
            for (var row : history) {
                row.put("changedByName", name.apply(row.get("changed_by")));
                row.put("firstFinanceName", name.apply(row.get("first_finance_id")));
                row.put("secondFinanceName", name.apply(row.get("second_finance_id")));
                row.put("reportName", name.apply(row.get("report_id")));
                row.put("creditName", name.apply(row.get("credit_id")));
            }
            p.put("staffHistory", history);
        }
        p.put("canIntake", worker && "INTAKE".equals(state));
        p.put("canSubmit", worker && Set.of("DRAFT", "RETURNED").contains(state));
        p.put("canReview", "REVIEW".equals(state) && reviewer(p));
        p.put("canArrange", worker && "APPROVED".equals(state));
        p.put("canAdjust", p.get("canArrange"));
        p.put("canSave", worker && canEdit(p));
        var a = arrangement(p);
        p.put("expired",
                "APPROVED".equals(p.get("status")) && a != null && ServiceSchedule.expired(a.plannedEnd(), now()));
        p.put("allAccepted", invitations.accepted(id, a));
        var history = worker ? invitations.history(id) : new ArrayList<Map<String, Object>>();
        for (var row : history)
            row.put("expertName", name.apply(row.get("user_id")));
        p.put("invitations", history);
        return p;
    }

    private Map<String, Object> customerDetail(String id, Map<String, Object> p) {
        var result = new LinkedHashMap<String, Object>();
        for (String key : List.of("preparation_id", "source_ref", "source_system", "status", "customerName",
                "businessOperatorName", "demandVersion", "demand", "demandHistory"))
            result.put(key, p.get(key));
        result.put("effectiveBudget", p.get("approved_budget"));
        result.put("canReviseBudget", p.get("order_id") == null
                && ("INTAKE".equals(p.get("status")) || RETURNABLE.contains(p.get("status"))));
        result.put("budgetEditRound", p.get("budget_round"));
        result.put("customerView", true);
        result.put("canResubmit", "REVISION".equals(p.get("status")));
        result.put("canSubmit", false);
        result.put("intakeHistory", db.queryForList("""
            select version,decision,note,reviewed_at as reviewedAt from expert_service_demand_intake
            where preparation_id=? and decision in ('RETURN','REJECT') order by version desc
            """, id));
        result.put("demandReturns", db.queryForList(
                "select version,returned_at,reason from expert_service_demand_return where preparation_id=? order by version desc",
                id));
        result.put("budgets",
                db.queryForList(
                        """
            select b.budget_round,b.amount,b.reason,b.submitted_at,b.decision,coalesce(f.kind,'INITIAL') as kind,f.previous_approved as previousApproved,
                case when b.decision='APPROVED' then coalesce(f.approved_amount,b.amount) end as approvedAmount,
                case when b.decision='RETURNED' then b.review_note end as review_note,
                exists(select 1 from expert_service_demand_return r where r.preparation_id=b.preparation_id and r.budget_round>=b.budget_round) as supersededDemand
            from expert_service_preparation_budget b left join expert_service_preparation_budget_fact f
            on f.preparation_id=b.preparation_id and f.budget_round=b.budget_round
            where b.preparation_id=? and b.applicant_id=? order by b.budget_round desc
            """,
                        id, me()));
        return result;
    }

    public boolean hasFinanceQueue() {
        return financeUser(me());
    }

    public Map<String, Object> options() {
        boolean worker = role(me(), "business_operator"), customer = role(me(), "service_customer");
        if (!worker && !customer) {
            return Map.of("create", false, "isExpert", isDispatchExpert(me()), "canViewPreparations",
                    hasFinanceQueue());
        }
        var options = new HashMap<String, Object>(Map.of("canViewPreparations", true, "create", customer, "isWorker", worker, "isExpert",
                isDispatchExpert(me()), "me", me(),
                "workers", customer ? users("business_operator") : List.of(), "finance",
                worker ? users("service_finance") : List.of(),
                "reports", worker ? users("service_report") : List.of(), "credits",
                worker ? users("service_credit") : List.of(),
                "experts", worker ? dispatchExperts() : List.of()));
        options.put("seniorFinance", worker ? users("service_finance_senior") : List.of());
        return options;
    }

    public List<Map<String, Object>> availableExperts(String serviceStart, String serviceEnd,
            String preparationId, boolean includeUnavailable)
    {
        require(role(me(), "business_operator"), "仅业务经办可查询可接单专家");
        return expertAvailability.candidatesForDates(operator.organizationId(), serviceStart,
                serviceEnd, preparationId, includeUnavailable);
    }

    private List<Map<String, Object>> users(String role) {
        return db.queryForList(
                "select distinct u.user_id,u.nick_name,u.user_name " + ROLE_USERS,
                operator.organizationId(), role);
    }

    private java.util.function.Function<Object, String> namesForRequest() {
        var names = new HashMap<Object, String>();
        return id -> names.computeIfAbsent(id, this::userName);
    }

    private String userName(Object userId) {
        if (userId == null)
            return "";
        return db.queryForList(
                "select coalesce(nullif(trim(nick_name),''),nullif(trim(user_name),''),concat('用户 ',user_id)) from sys_user where user_id=? and dept_id=?",
                String.class, userId, operator.organizationId()).stream().findFirst().orElse("历史用户");
    }

    public String nextNumber() {
        require(role(me(), "service_customer"), "仅需求方可提交服务申请");
        return numbers.preview(operator.organizationId());
    }

    private static void validAmount(BigDecimal amount) {
        require(amount != null && amount.signum() > 0 && amount.scale() <= 2
                && amount.compareTo(new BigDecimal("1000000000000")) < 0, "金额须为正数，最多保留两位小数");
    }

    private Demand submittedDemand(Demand d) {
        require(d != null && quotes.enabled("service_type", d.serviceType())
                && quotes.enabled("region", d.region()), "请填写服务类型和费用地区");
        require(text(d.serviceScope(), 1000), "请填写服务范围");
        ServiceSchedule.period(d.expectedStart(), d.expectedEnd(), true);
        var places = d.locations();
        if (places == null || places.isEmpty()) {
            require(text(d.serviceLocation(), 255), "请填写具体服务地址");
            places = List.of(new Location("ADDRESS", List.of(), d.serviceLocation().trim(), null, null, null));
        }
        DemandLocations.validate(places);
        var addresses = new StringJoiner("、");
        for (var place : places) {
            require("ADDRESS".equals(place.level()), "每处服务地点都需要具体地址");
            String area = place.areaPath() == null ? "" : String.join("", place.areaPath());
            addresses.add(area + place.address().trim());
        }
        var groups = d.workloads();
        if (groups == null || groups.isEmpty())
            groups = List.of(new Workload("GENERAL", "DAY", d.expertCount(), d.personDays()));
        quotes.validateWorkloads(groups);
        int people = 0, personDays = 0;
        for (var group : groups) {
            require(group.quantity() % group.people() == 0,
                    "预计工作量按天计算，每组每人须填写相同的整数天数");
            people += group.people();
            personDays += group.quantity();
        }
        require(d.budgetReason() == null || d.budgetReason().length() <= 1000, "预算依据不能超过 1000 字");
        if (d.requestedBudget() != null)
            validAmount(d.requestedBudget());
        String location = addresses.toString();
        return new Demand(d.serviceType(), d.serviceScope(), location.substring(0, Math.min(255, location.length())),
                d.region(), d.expectedStart(), d.expectedEnd(), people, personDays, "经复核通过的专家服务报告",
                d.requestedBudget(), d.budgetReason(), places, groups, Map.of());
    }

    private Estimate initial(Demand d) {
        if (d.workloads() != null && !d.workloads().isEmpty())
            return quotes.initial(d.serviceType(), d.region(), d.workloads());
        require(d.expertCount() != null && d.personDays() != null, "原需求缺少预计人数或合计工作天数，请退回需求方补充后再测算");
        return quotes.initial(d.serviceType(), d.region(), d.expertCount(), d.personDays());
    }

    private void recordDemand(String id, Demand demand, int version) {
        var labels = new LinkedHashMap<String, String>();
        labels.put("serviceType", quotes.label("service_type", demand.serviceType()));
        labels.put("region", quotes.label("region", demand.region()));
        if (demand.workloads() != null) {
            for (var w : demand.workloads()) {
                labels.put(w.grade(), quotes.label("grade", w.grade()));
                labels.put(w.unit(), quotes.label("unit", w.unit()));
            }
        }
        var snapshot = JSON.parseObject(JSON.toJSONString(demand));
        snapshot.put("labels", labels);
        db.update(
                "insert into expert_service_demand_version(preparation_id,version,demand,submitted_by,submitted_at) values(?,?,?,?,?)",
                id, version, snapshot.toJSONString(), me(), now());
        DemandLocations.save(db, id, version, demand);
    }

    private static List<CheckedUpload> checkedMaterials(List<MultipartFile> materials) {
        return materials == null ? List.of()
                : materials.stream().map(ServiceDocumentService::checkedUpload).toList();
    }

    private List<Attachment> attachments(String id, int version) {
        return db.query(
                "select file_id,file_name,content_hash,file_size,uploaded_version from expert_service_demand_attachment where preparation_id=? and version=? order by uploaded_version,file_name,file_id",
                (r, n) -> new Attachment(r.getString(1), r.getString(2), r.getString(3), r.getLong(4), r.getInt(5)),
                id, version);
    }

    private void linkMaterial(String id, int version, Attachment f) {
        db.update(
                "insert into expert_service_file_ref(preparation_id,demand_version,file_id,linked_by,linked_at) values(?,?,?,?,?)",
                id, version, f.fileId(), me(), now());
    }

    private void saveMaterials(String id, int version, List<CheckedUpload> uploads) {
        for (var upload : uploads) {
            String fileId = UUID.randomUUID().toString();
            var file = com.ruoyi.expert.domain.ServiceDocument.unattached(fileId, "DEMAND", upload.name(),
                    Integer.toString(version), upload.hash(), upload.bytes().length, me(), now());
            files.save(file, upload.bytes());
            linkMaterial(id, version,
                    new Attachment(fileId, upload.name(), upload.hash(), upload.bytes().length, version));
        }
    }

    public record Download(String name, byte[] bytes) {
    }

    public Download download(String id, int version, String fileId) {
        var p = load(id, false);
        require(assigned(p, "customer_id", "service_customer")
                || (business(p) && (p.get("order_id") == null || orderWorker((String) p.get("order_id")))),
                "仅需求方及指定受理经办可读取原始需求材料");
        var file = attachments(id, version).stream().filter(f -> f.fileId().equals(fileId)).findFirst()
                .orElseThrow(() -> new ServiceException("该需求版本没有此附件", 404));
        return new Download(file.fileName(), files.readBytes(file.fileId()));
    }

    private Map<String, Object> latestDemand(String id) {
        var rows = db.queryForList(
                "select version,demand from expert_service_demand_version where preparation_id=? order by version desc limit 1",
                id);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    @Transactional
    public String create(Source s) {
        return create(s, List.of());
    }

    @Transactional
    public String create(Source s, List<MultipartFile> materials) {
        require(s != null && role(me(), "service_customer")
                && (s.customerId() == null || Objects.equals(s.customerId(), me())), "仅需求方可提交本人申请");
        require((!filled(s.sourceSystem()) || "SERVICE_PORTAL".equals(s.sourceSystem())) && !filled(s.sourceRef())
                && !filled(s.auditFact()), "本地需求来源和受理依据由系统记录");
        require(text(s.previewRef(), 150) && text(s.requestId(), 64), "请先取得需求编号");
        require(role(s.businessOperatorId(), "business_operator") && !Objects.equals(s.businessOperatorId(), me()),
                "请选择本机构其他有效经办人员");
        var uploads = checkedMaterials(materials);
        String payload = uploads.isEmpty() ? JSON.toJSONString(s)
                : JSON.toJSONString(List.of(s,
                        uploads.stream().map(f -> List.of(f.name(), f.hash())).toList()));
        long current = numbers.lock(operator.organizationId());
        var saved = db.queryForList(
                "select preparation_id,payload from expert_service_preparation_submit where organization_id=? and user_id=? and request_id=?",
                operator.organizationId(), me(), s.requestId());
        if (!saved.isEmpty()) {
            require(payload.equals(saved.getFirst().get("payload")), "该提交已完成，请勿修改后重复提交");
            return saved.getFirst().get("preparation_id").toString();
        }
        var demand = submittedDemand(s.demand());
        String reference = numbers.check(current, s.previewRef()), id = UUID.randomUUID().toString();
        db.update(
                "insert into expert_service_preparation(preparation_id,organization_id,source_system,source_ref,audit_fact,business_operator_id,customer_id,status) values(?,?,'SERVICE_PORTAL',?,'',?,?,'INTAKE')",
                id, operator.organizationId(), reference, s.businessOperatorId(), me());
        recordDemand(id, demand, 1);
        saveMaterials(id, 1, uploads);
        numbers.advance(operator.organizationId(), current + 1);
        db.update(
                "insert into expert_service_preparation_submit(organization_id,user_id,request_id,preparation_id,payload) values(?,?,?,?,?)",
                operator.organizationId(), me(), s.requestId(), id, payload);
        return id;
    }

    private Map<String, Object> expectedDemand(String id, Map<String, Object> preparation, String state,
            Integer expectedVersion) {
        var v = latestDemand(id);
        if (!state.equals(preparation.get("status")) || expectedVersion == null
                || expectedVersion != (v == null ? 0 : ((Number) v.get("version")).intValue()))
            throw new ServiceException("申请版本或办理状态已变化，请刷新查看最新需求", 409);
        return v;
    }

    @Transactional
    public void resubmit(String id, Resubmission change) {
        resubmit(id, change, List.of());
    }

    @Transactional
    public void resubmit(String id, Resubmission change, List<MultipartFile> materials) {
        var p = load(id, true);
        require(assigned(p, "customer_id", "service_customer"), "仅需求方能修改本人申请");
        require(change != null, "请提供修订的需求申请");
        expectedDemand(id, p, "REVISION", change.version());
        var demand = submittedDemand(change.demand());
        var previous = attachments(id, change.version());
        var retained = change.retainedFileIds() == null ? previous.stream().map(Attachment::fileId).toList()
                : change.retainedFileIds();
        require(new HashSet<>(retained).size() == retained.size()
                && previous.stream().map(Attachment::fileId).toList().containsAll(retained),
                "只能沿用本需求上一版本的附件");
        var uploads = checkedMaterials(materials);
        int version = change.version() + 1;
        recordDemand(id, demand, version);
        for (Attachment f : previous)
            if (retained.contains(f.fileId()))
                linkMaterial(id, version, f);
        saveMaterials(id, version, uploads);
        db.update("update expert_service_preparation set status='INTAKE' where preparation_id=?", id);
    }

    @Transactional
    public void intake(String id, Intake input) {
        var p = load(id, true);
        require(business(p), "仅指定经办可受理需求");
        require(input != null, "请选择受理决定");
        var v = expectedDemand(id, p, "INTAKE", input.version());
        String state = switch (Objects.toString(input.decision(), "")) {
        case "APPROVE" -> "DRAFT";
        case "RETURN" -> "REVISION";
        case "REJECT" -> "REJECTED";
        default -> throw new ServiceException("请选择有效受理决定");
        };
        String note = Objects.toString(input.note(), "").trim();
        require(note.length() <= 1000 && ("DRAFT".equals(state) || filled(note)), "退回或拒绝须说明原因，意见最多 1000 字");
        db.update(
                "update expert_service_demand_version set decision=?,note=?,reviewer_id=?,reviewed_at=? where preparation_id=? and version=?",
                input.decision(), note, me(), now(), id, v.get("version"));
        db.update("update expert_service_preparation set status=?,audit_fact=? where preparation_id=?", state, note,
                id);
        var d = JSON.parseObject(v.get("demand").toString(), Demand.class);
        if ("DRAFT".equals(state) && d.requestedBudget() != null)
            registerBudget(id, p, new Budget(d.requestedBudget(), d.budgetReason()), (Long) p.get("customer_id"),
                    "CUSTOMER", d, null);
    }

    private static final Set<String> RETURNABLE = Set.of("DRAFT", "REVIEW", "RETURNED", "APPROVED");

    @Transactional
    public void returnDemand(String id, ReturnDemand request) {
        var p = load(id, true);
        require(business(p) && p.get("order_id") == null && RETURNABLE.contains(p.get("status")), "仅指定经办可在派单前退回需求");
        require(request != null && text(request.reason(), 1000), "请说明需要需求方修改的内容");
        var d = latestDemand(id);
        if (request.version() != (d == null ? 0 : ((Number) d.get("version")).intValue())
                || request.budgetRound() != ((Number) p.get("budget_round")).intValue()
                || request.revision() != revision(id))
            throw new ServiceException("需求或安排已更新，请刷新", 409);
        db.update(
                "update expert_service_demand_version set budget_round=?,previous_approved=?,returned_by=?,returned_at=?,reason=? where preparation_id=? and version=?",
                request.budgetRound(), p.get("approved_budget"), me(), now(), request.reason(), id, request.version());
        for (var invite : invitations.active(id))
            invitations.cancelRow(invite, me(), request.reason());
        db.update(
                "update expert_service_preparation_budget set decision='WITHDRAWN' where preparation_id=? and budget_round=? and decision is null",
                id, request.budgetRound());
        db.update(
                "update expert_service_preparation set status='REVISION',approved_budget=null,applicant_id=null,arrangement=null where preparation_id=?",
                id);
        db.update(
                "insert into expert_service_preparation_revision(preparation_id,revision,author_id) values(?,?,?)",
                id, request.revision() + 1, me());
        recordStaff(id, p, new Staff(staffVersion(p), null, null, null, null, request.reason()));
    }

    private static int staffVersion(Map<String, Object> p) {
        return ((Number) p.get("staff_version")).intValue();
    }

    private static Staff currentStaff(Map<String, Object> p) {
        return new Staff(staffVersion(p), (Long) p.get("first_finance_id"), (Long) p.get("second_finance_id"),
                (Long) p.get("report_id"), (Long) p.get("credit_id"), "");
    }

    private void validateFinance(Map<String, Object> p, Long user, Set<Long> experts) {
        require(financeUser(user) && !Objects.equals(user, p.get("customer_id"))
                && !Objects.equals(user, p.get("business_operator_id"))
                && !experts.contains(user), "财务办理人须为本机构独立财务人员，并回避需求方、经办和受益专家");
    }

    private void validateDispatchStaff(Map<String, Object> p, Staff s, Set<Long> experts) {
        validateFinance(p, s.firstFinanceId(), experts);
        require(role(s.firstFinanceId(), "service_finance"), "请选择具备初审岗位的财务");
        if (s.secondFinanceId() != null) {
            validateFinance(p, s.secondFinanceId(), experts);
            require(role(s.secondFinanceId(), "service_finance_senior"), "请选择具备复审岗位的高级财务");
        }
        require(!Objects.equals(s.firstFinanceId(), s.secondFinanceId()), "增补费用复核人员时请选择另一名财务");
        require(role(s.reportId(), "service_report") && !experts.contains(s.reportId()), "请选择独立于本单专家的有效报告复核人员");
        require(role(s.creditId(), "service_credit") && !experts.contains(s.creditId())
                && !Objects.equals(s.creditId(), s.reportId())
                && !Objects.equals(s.creditId(), p.get("business_operator_id"))
                && !Objects.equals(s.creditId(), p.get("customer_id")), "请选择独立于本单评价主体及专家的有效信用管理人员");
    }

    private void recordStaff(String id, Map<String, Object> p, Staff s) {
        int version = staffVersion(p) + 1;
        db.update(
                "insert into expert_service_preparation_staff_log(preparation_id,version,changed_by,changed_at,reason,first_finance_id,second_finance_id,report_id,credit_id) values(?,?,?,?,?,?,?,?,?)",
                id, version, me(), now(), s.reason(), s.firstFinanceId(), s.secondFinanceId(), s.reportId(),
                s.creditId());
    }

    @Transactional
    public String staffing(String id, Staff s) {
        var p = load(id, true);
        require(business(p) && (p.get("order_id") == null ? RETURNABLE.contains(p.get("status"))
                : orderWorker((String) p.get("order_id"))), "仅指定经办可办理当前人员指派");
        require(s != null && (s.reason() == null || s.reason().length() <= 1000), "人员变更说明最多 1000 字");
        if (!filled(s.reason()))
            s = new Staff(s.version(), s.firstFinanceId(), s.secondFinanceId(), s.reportId(), s.creditId(),
                    p.get("report_id") == null ? "指定本单办理人员" : "更新本单办理人员");
        if (s.version() != staffVersion(p))
            throw new ServiceException("办理人员已变更，请刷新后重试", 409);
        String order = (String) p.get("order_id");
        var experts = beneficiaries(p, quotes);
        if (order != null) {
            db.queryForObject("select order_id from expert_service_order where order_id=? for update", String.class,
                    order);
            experts.addAll(db.queryForList(
                    "select user_id from expert_service_member where order_id=? and responsibility in ('LEAD_EXPERT','COLLABORATOR')",
                    Long.class, order));
        }
        require(order != null || "APPROVED".equals(p.get("status")), "预算获批后才能指派费用审核人员");
        validateDispatchStaff(p, s, experts);
        recordStaff(id, p, s);
        if (order != null) {
            updateOrderStaff(order, "FINANCE_REVIEWER", s.secondFinanceId() == null ? List.of(s.firstFinanceId())
                    : List.of(s.firstFinanceId(), s.secondFinanceId()), s.version() + 1);
            updateOrderStaff(order, "REPORT_REVIEWER", List.of(s.reportId()), s.version() + 1);
            updateOrderStaff(order, "CREDIT_MANAGER", List.of(s.creditId()), s.version() + 1);
            db.update(
                    "insert into expert_service_timeline(order_id,stage_code,event_type,event_summary,operator_user_id,operator_name,event_time) values(?,'INTAKE','STAFF_ASSIGNED',?,?,?,?)",
                    order, s.reason(), me(), operator.username(), now());
        }
        return order;
    }

    private void updateOrderStaff(String order, String duty, List<Long> appointed, int version) {
        var current = db.queryForList(
                "select user_id from expert_service_member where order_id=? and responsibility=? and member_status='ACTIVE'",
                Long.class, order, duty);
        for (Long previous : current)
            if (!appointed.contains(previous))
                db.update(
                        "update expert_service_member set member_status='UNASSIGNED' where order_id=? and user_id=? and responsibility=? and member_status='ACTIVE'",
                        order, previous, duty);
        for (Long user : appointed)
            if (!current.contains(user))
                db.update(
                        "insert into expert_service_member(order_id,user_id,responsibility,member_status,division_version,joined_time) values(?,?,?,'ACTIVE',?,?)",
                        order, user, duty, "STAFF-" + version, now());
    }

    private Long effectiveReviewer(String id) {
        return db.queryForList(
                """
            select b.reviewer_id from expert_service_preparation_budget b where b.preparation_id=? and b.decision='APPROVED'
            and not exists(select 1 from expert_service_demand_return r where r.preparation_id=b.preparation_id and r.budget_round>=b.budget_round)
            order by b.budget_round desc limit 1
            """,
                Long.class, id).stream().filter(Objects::nonNull).findFirst().orElse(null);
    }

    @Transactional
    public void reviseBudget(String id, BudgetRevision change) {
        var p = load(id, true);
        require(assigned(p, "customer_id", "service_customer"), "仅需求方可修改本人的预算申请");
        require(change != null, "请填写修订后的预算总额");
        var v = latestDemand(id);
        int version = v == null ? 0 : ((Number) v.get("version")).intValue();
        String state = (String) p.get("status");
        if (p.get("order_id") != null || !("INTAKE".equals(state) || RETURNABLE.contains(state))
                || change.demandVersion() != version || !state.equals(change.state())
                || change.budgetRound() != ((Number) p.get("budget_round")).intValue())
            throw new ServiceException("办理状态或预算版本已变化，请刷新后核对", 409);
        validAmount(change.amount());
        require(change.reason() == null || change.reason().length() <= 1000, "预算依据不能超过 1000 字");
        boolean previouslyApproved = p.get("approved_budget") != null;
        if (previouslyApproved)
            require(filled(change.reason()), "请说明变更已批预算的原因");
        Demand d = v == null ? null : JSON.parseObject(v.get("demand").toString(), Demand.class);
        if ("INTAKE".equals(state)) {
            require(d != null, "原需求资料不完整，请由经办核实");
            var updated = new Demand(d.serviceType(), d.serviceScope(), d.serviceLocation(), d.region(),
                    d.expectedStart(),
                    d.expectedEnd(), d.expertCount(), d.personDays(), d.deliverables(), change.amount(),
                    change.reason(), d.locations(), d.workloads(), d.labels());
            recordDemand(id, updated, version + 1);
            for (var file : attachments(id, version))
                linkMaterial(id, version + 1, file);
            return;
        }
        if ("REVIEW".equals(state))
            db.update(
                    "update expert_service_preparation_budget set decision='REPLACED' where preparation_id=? and budget_round=? and decision is null",
                    id, change.budgetRound());
        var budget = new Budget(change.amount(), change.reason());
        if (previouslyApproved) {
            // 保留原批复。当前邀请和节点以旧安排为据，新一轮批复后须重新确认。
            for (var invite : invitations.active(id))
                invitations.cancelRow(invite, me(), "需求方修订整单预算，需重新确认安排");
            var a = arrangement(p);
            if (a != null) {
                var draft = new Arrangement(a.serviceType(), a.serviceScope(), a.serviceLocation(),
                        a.plannedStart(), a.plannedEnd(), a.experts(), List.of(), a.region());
                db.update("update expert_service_preparation set arrangement=? where preparation_id=?",
                        JSON.toJSONString(draft), id);
            }
            db.update(
                    "insert into expert_service_preparation_revision(preparation_id,revision,author_id) values(?,?,?)",
                    id, revision(id) + 1, me());
        }
        registerBudget(id, p, budget, me(), "CUSTOMER", d, null, previouslyApproved ? "REVISION" : "INITIAL");
    }

    @Transactional
    public void submit(String id, Budget b) {
        var p = load(id, true);
        require(b != null, "请填写预算申请");
        validAmount(b.amount());
        if ("APPROVED".equals(p.get("status"))) {
            require(business(p) && b.revision() != null && b.arrangement() != null, "仅指定经办可根据安排申请调整预算");
            var a = ServicePreparationInvitations.clean(b.arrangement());
            validInvitation(a, id);
            var quote = quote(a);
            require(quote.total().compareTo((BigDecimal) p.get("approved_budget")) > 0, "安排测算未超预算，无需申请增加额度");
            require(b.amount().compareTo(quote.total()) >= 0, "调整后的预算申请总额须覆盖当前安排测算");
            save(id, new Draft(b.revision(), a));
            registerBudget(id, p, b, me(), "BUSINESS", null, quote);
            return;
        }
        require(applicant(p) && Set.of("DRAFT", "RETURNED").contains(p.get("status")), "当前不可申报预算");
        if (p.get("approved_budget") != null)
            require(text(b.reason(), 1000), "请说明变更已批预算的原因");
        var v = latestDemand(id);
        registerBudget(id, p, b, me(), assigned(p, "customer_id", "service_customer") ? "CUSTOMER" : "BUSINESS",
                v == null ? null : JSON.parseObject(v.get("demand").toString(), Demand.class), null);
    }

    private void registerBudget(String id, Map<String, Object> p, Budget b, Long applicant, String source,
            Demand demand, Estimate adjustment) {
        registerBudget(id, p, b, applicant, source, demand, adjustment,
                adjustment == null ? "INITIAL" : "ADJUSTMENT");
    }

    private void registerBudget(String id, Map<String, Object> p, Budget b, Long applicant, String source,
            Demand demand, Estimate adjustment, String kind) {
        String reason = Objects.toString(b.reason(), "");
        require(reason.length() <= 1000, "预算依据不能超过 1000 字");
        require("CUSTOMER".equals(source) || filled(reason), "请填写预算依据");
        int round = ((Number) p.get("budget_round")).intValue() + 1;
        db.update(
                "insert into expert_service_budget(budget_id,preparation_id,budget_round,applicant,requested,reason,kind,source_role,previous_approved) values(?,?,?,?,?,?,?,?,?)",
                UUID.randomUUID().toString(), id, round, applicant, b.amount(), reason, kind, source, p.get("approved_budget"));
        Estimate estimate = demand != null ? initial(demand) : adjustment;
        if (estimate != null)
            quotes.save(id, round, "INITIAL", estimate);
        db.update(
                "update expert_service_preparation set budget_round=?,applicant_id=?,status='REVIEW' where preparation_id=?",
                round, applicant, id);
    }

    @Transactional
    public void review(String id, Review r) {
        var p = load(id, true);
        require(r != null && r.approved() != null && reviewer(p) && "REVIEW".equals(p.get("status"))
                && r.round() == ((Number) p.get("budget_round")).intValue(), "无权审核或该轮已结束");
        String note = Objects.toString(r.note(), "").trim();
        require(note.length() <= 1000, "预算审核意见最多 1000 字");
        var reference = quotes.saved(id, r.round(), "INITIAL");

        if (r.approved()) {
            validAmount(r.amount());
            var requested = db.queryForObject(
                    "select amount from expert_service_preparation_budget where preparation_id=? and budget_round=?",
                    BigDecimal.class, id, r.round());
            require(r.amount().compareTo(requested) == 0 || filled(note), "批复金额与申报金额不同时须说明调整原因");
            BigDecimal previous = (BigDecimal) p.get("approved_budget");
            if (previous != null && !db.queryForList(
                    "select kind from expert_service_preparation_budget_fact where preparation_id=? and budget_round=?",
                    String.class, id, r.round()).contains("REVISION"))
                require(r.amount().compareTo(previous) > 0, "增额批复总额须高于原批准额度");
            var v = latestDemand(id);
            if (reference == null && v != null)
                quotes.save(id, r.round(), "INITIAL",
                        initial(JSON.parseObject(v.get("demand").toString(), Demand.class)));
        } else
            require(filled(note), "请说明退回预算的原因");
        String decision = r.approved() ? "APPROVED" : "RETURNED";
        String state = !r.approved() && p.get("approved_budget") != null ? "APPROVED" : decision;
        db.update(
                "update expert_service_preparation_budget set reviewer_id=?,reviewed_at=?,decision=?,review_note=? where preparation_id=? and budget_round=?",
                me(), now(), decision, note, id, r.round());
        db.update(
                "update expert_service_preparation_budget set approved_amount=? where preparation_id=? and budget_round=?",
                r.approved() ? r.amount() : null, id, r.round());
        db.update("update expert_service_preparation set status=?,approved_budget=? where preparation_id=?", state,
                r.approved() ? r.amount() : p.get("approved_budget"), id);
    }

    private int revision(String id) {
        return db.queryForObject(
                "select coalesce(max(revision),0) from expert_service_preparation_revision where preparation_id=?",
                Integer.class, id);
    }

    private void approvedScope(String id, Arrangement a) {
        require(a != null, "请填写派单安排");
        var row = latestDemand(id);
        var d = row == null ? null : JSON.parseObject(row.get("demand").toString(), Demand.class);
        if (d == null)
            return;
        require(matchesDemand(d.serviceType(), a.serviceType()) && matchesDemand(d.serviceScope(), a.serviceScope())
                && matchesDemand(d.serviceLocation(), a.serviceLocation()) && matchesDemand(d.region(), a.region()),
                "派单应沿用已受理需求的服务类型、范围、地点和地区；如有变更请退回需求");
        LocalDate plannedStart = a.plannedStart() == null ? null : a.plannedStart().toLocalDate();
        LocalDate plannedEnd = a.plannedEnd() == null ? null : a.plannedEnd().toLocalDate();
        LocalDate demandStart = d.expectedStart() == null ? null : d.expectedStart().toLocalDate();
        LocalDate demandEnd = d.expectedEnd() == null ? null : d.expectedEnd().toLocalDate();
        require((plannedStart == null || demandStart == null || !plannedStart.isBefore(demandStart))
                && (plannedEnd == null || demandEnd == null || !plannedEnd.isAfter(demandEnd)),
                "派单工作日期须在已受理需求的时间范围内；如需超期请退回需求");
    }

    private static boolean matchesDemand(String approved, String planned) {
        return !filled(approved) || Objects.equals(approved, planned);
    }

    private static void validateLead(List<Expert> experts) {
        if (experts.size() <= 1)
            return;
        var leads = experts.stream().filter(Objects::nonNull).filter(e -> "LEAD_EXPERT".equals(e.responsibility()))
                .toList();
        require(leads.size() == 1, "多专家服务须指定一位牵头专家");
        if (leads.getFirst().userId() == null)
            require(experts.stream().filter(Objects::nonNull).filter(e -> e.userId() != null).count() <= 1,
                    "请从已选择的参与专家中指定一位牵头专家");
    }

    @Transactional
    public void save(String id, Draft draft) {
        var p = load(id, true);
        require(business(p) && canEdit(p), "请先完成首次预算审核");
        require(draft != null && draft.arrangement() != null, "请填写安排草稿");
        Arrangement a = ServicePreparationInvitations.clean(draft.arrangement());
        approvedScope(id, a);
        validateLead(a.experts());
        for (var expert : a.experts()) {
            if (expert != null)
                ServiceQuoteService.requireDailyUnit(expert.billingUnit());
        }
        var previous = ServicePreparationInvitations
                .clean(JSON.parseObject(Objects.toString(p.get("arrangement"), "null"), Arrangement.class));
        if (draft.revision() != revision(id)) {
            if (JSON.toJSONString(a).equals(JSON.toJSONString(previous)))
                return;
            throw new ServiceException("安排草稿已更新，请刷新后核对", 409);
        }
        require(a.nodes().isEmpty(), "执行节点由建单后的唯一专家或牵头专家设置");
        ServiceSchedule.period(a.plannedStart(), a.plannedEnd(), false);
        invitations.invalidate(id, a, me());
        db.update(
                "insert into expert_service_preparation_revision(preparation_id,revision,author_id) values(?,?,?)",
                id, draft.revision() + 1, me());
        try {
            db.update("update expert_service_preparation set arrangement=? where preparation_id=?",
                    JSON.toJSONString(a), id);
        } catch (com.alibaba.fastjson2.JSONException ex) {
            throw new ServiceException("安排草稿格式错误");
        }
    }

    private Estimate quote(Arrangement a) {
        require(a != null && a.experts() != null && !a.experts().isEmpty(), "请选择参与专家并填写工作天数");
        Map<Long, Integer> days = new LinkedHashMap<>();
        for (var e : a.experts()) {
            require(e != null && e.userId() != null && isDispatchExpert(e.userId()) && e.workDays() != null
                    && days.putIfAbsent(e.userId(), e.workDays()) == null, "请为每位有效专家填写工作天数，专家不能重复");
        }
        return quotes.arrangement(a.serviceType(), a.region(), a.experts());
    }

    public Map<String, Object> estimate(String id, Arrangement a) {
        var p = load(id, false);
        require(business(p) && canEdit(p), "仅经办可测算已批准预算的安排");
        approvedScope(id, a);
        var quote = quote(a);
        var approved = (BigDecimal) p.get("approved_budget");
        var difference = approved.subtract(quote.total());
        return Map.of("estimate", quote, "approvedBudget", approved, "difference", difference, "status",
                difference.signum() < 0 ? "OVER" : "WITHIN");
    }

    private Estimate dispatchEstimate(Map<String, Object> p, Arrangement a) {
        String id = p.get("preparation_id").toString();
        approvedScope(id, a);
        Long budgetReviewer = effectiveReviewer(id);
        require(budgetReviewer != null, "缺少生效预算审批人记录，请退回需求方补充需求并重新办理预算审批");
        require(a.experts().stream().noneMatch(e -> Objects.equals(e.userId(), budgetReviewer)),
                "当前生效预算的审批人不能作为本单受益专家，请更换专家");
        var estimate = quote(a);
        var approved = (BigDecimal) p.get("approved_budget");
        require(approved != null && estimate.total().compareTo(approved) <= 0, "当前安排测算超出批准预算，请调整安排或申请增加预算");
        return estimate;
    }

    private void validInvitation(Arrangement a, String preparationId) {
        if (a != null)
            ServiceSchedule.period(a.plannedStart(), a.plannedEnd(), true);
        require(a != null && quotes.enabled("service_type", a.serviceType())
                && text(a.serviceScope(), 1000)
                && (a.serviceLocation() == null || a.serviceLocation().length() <= 255) && a.plannedStart() != null
                && a.plannedEnd() != null && a.plannedEnd().isAfter(a.plannedStart()), "请填写服务内容和有效起止时间");
        require(a.experts() != null && !a.experts().isEmpty(), "请选择专家");
        validateLead(a.experts());
        var selected = new HashSet<Long>();
        var available = expertAvailability.availableForDates(operator.organizationId(),
                a.plannedStart().toLocalDate().toString(), a.plannedEnd().toLocalDate().toString(), preparationId)
                .stream().map(row -> ((Number) row.get("user_id")).longValue())
                .collect(java.util.stream.Collectors.toSet());
        for (var e : a.experts()) {
            require(e != null && e.userId() != null && selected.add(e.userId()) && isDispatchExpert(e.userId())
                    && available.contains(e.userId())
                    && Set.of("LEAD_EXPERT", "COLLABORATOR").contains(Objects.toString(e.responsibility(), "")),
                    "专家当前状态、时间或任务占用不允许安排，请重新选择");
        }
    }

    @Transactional
    public void invite(String id, Draft draft) {
        var p = load(id, true);
        require(business(p) && "APPROVED".equals(p.get("status")), "仅经办可在预算批准后发送邀请");
        require(draft != null, "请填写邀请内容");
        var a = ServicePreparationInvitations.clean(draft.arrangement());
        validInvitation(a, id);
        ServiceSchedule.period(a.plannedStart(), a.plannedEnd(), true);
        ServiceSchedule.active(a.plannedEnd(), now());
        dispatchEstimate(p, a);
        var existing = JSON.parseObject(Objects.toString(p.get("arrangement"), "null"), Arrangement.class);
        boolean same = JSON.toJSONString(a)
                .equals(JSON.toJSONString(ServicePreparationInvitations.clean(existing)));
        var active = invitations.active(id);
        boolean alreadySent = same && active.size() == a.experts().size()
                && a.experts().stream()
                        .allMatch(e -> active.stream().anyMatch(r -> Objects.equals(r.get("user_id"), e.userId())
                                && ServicePreparationInvitations.snapshot(a, e).equals(r.get("snapshot"))));
        if (alreadySent)
            return;
        if (draft.revision() != revision(id))
            throw new ServiceException("邀请依据已变化，请刷新安排后发送", 409);
        save(id, new Draft(draft.revision(), a));
        invitations.send(id, a, me());
    }

    public List<Map<String, Object>> myInvitations() {
        Long recipient = me();
        require(isDispatchExpert(recipient), "仅专家可查看本人邀请");
        var rows = db.queryForList("""
                select i.*, p.source_ref, p.order_id, p.status preparation_status,
                       coalesce(nullif(trim(u.nick_name), ''), nullif(trim(u.user_name), ''),
                                concat('用户 ', u.user_id), '历史用户') businessOperatorName
                from expert_service_preparation_invitation i
                join expert_service_preparation p on p.preparation_id=i.preparation_id
                left join sys_user u on u.user_id=i.invited_by
                where i.user_id=?
                order by i.invited_at desc, i.invitation_id
                """, recipient);
        LocalDateTime at = now();
        for (var row : rows) {
            var snapshot = JSON.parseObject(row.get("snapshot").toString());
            boolean expired = "APPROVED".equals(row.get("preparation_status"))
                    && ServiceSchedule.expired(snapshot.getLocalDateTime("plannedEnd"), at);
            boolean canReply = row.get("cancelled_at") == null && "PENDING".equals(row.get("reply_status"))
                    && "APPROVED".equals(row.get("preparation_status"));
            boolean available = canReply && !expired && expertAvailability.isAvailableForDates(
                    recipient, snapshot.getLocalDateTime("plannedStart").toLocalDate(),
                    snapshot.getLocalDateTime("plannedEnd").toLocalDate(),
                    row.get("preparation_id").toString());
            snapshot.remove("serviceScope");
            snapshot.remove("serviceLocation");
            row.put("service", snapshot);
            row.remove("snapshot");
            row.put("expired", expired);
            row.put("canReply", canReply);
            row.put("canAccept", available);
            row.put("availabilityReason", canReply && !available
                    ? "当前接单状态、服务时间或任务占用不允许接受" : null);
        }
        return rows;
    }

    @Transactional
    public void replyInvitation(String id, String invitationId, InvitationReply reply) {
        Long recipient = me();
        require(isDispatchExpert(recipient), "只能回复本人邀请");
        var statuses = db.queryForList("""
                select p.status from expert_service_preparation p
                where p.preparation_id=? and exists (
                    select 1 from expert_service_preparation_invitation i
                    where i.preparation_id=p.preparation_id and i.invitation_id=? and i.user_id=?
                ) for update
                """, String.class, id, invitationId, recipient);
        require(!statuses.isEmpty(), "只能回复本人邀请");
        boolean approved = "APPROVED".equals(statuses.getFirst());
        var row = invitations.get(id, invitationId);
        require(reply != null && reply.version() == ((Number) row.get("invitation_version")).intValue()
                && row.get("cancelled_at") == null, "邀请已变更或取消，请刷新");
        String decision = reply.accepted() ? "ACCEPTED" : "DECLINED",
                note = Objects.toString(reply.note(), "").trim();
        require(note.length() <= 1000 && (reply.accepted() || filled(note)), "拒绝邀请时请填写原因");
        if (reply.accepted() && approved) {
            JSONObject snapshot = JSON.parseObject(row.get("snapshot").toString());
            require(expertAvailability.isAvailableForDates(recipient,
                    snapshot.getLocalDateTime("plannedStart").toLocalDate(),
                    snapshot.getLocalDateTime("plannedEnd").toLocalDate(), id),
                    "专家当前状态、时间或任务占用不允许接受该邀请");
            consent.accept(ServiceInvitationConsent.Kind.INITIAL, invitationId);
        }
        if (!"PENDING".equals(row.get("reply_status"))) {
            require(decision.equals(row.get("reply_status"))
                    && note.equals(Objects.toString(row.get("reply_note"), "")), "邀请已回复，不能覆盖原决定");
            return;
        }
        require(approved, "该邀请已不能回复");
        if (reply.accepted())
            ServiceSchedule.active(JSON.parseObject(row.get("snapshot").toString()).getLocalDateTime("plannedEnd"),
                    now());
        db.update(
                "update expert_service_preparation_invitation set reply_status=?,reply_note=?,replied_at=? where invitation_id=?",
                decision, note, now(), invitationId);
    }

    @Transactional
    public void cancelInvitation(String id, String invitationId, InvitationCancel cancel) {
        var p = load(id, true);
        require(business(p) && "APPROVED".equals(p.get("status")), "当前不可取消邀请");
        var row = invitations.get(id, invitationId);
        require(cancel != null && cancel.version() == ((Number) row.get("invitation_version")).intValue()
                && text(cancel.note(), 1000), "请核对邀请版本并填写取消原因");
        if (row.get("cancelled_at") != null)
            return;
        invitations.cancelRow(row, me(), cancel.note());
        db.update(
                "insert into expert_service_preparation_revision(preparation_id,revision,author_id) values(?,?,?)",
                id, revision(id) + 1, me());
        // 清除尚未生效的节点草稿，避免以旧接受结果继续建单。
        var a = JSON.parseObject(Objects.toString(p.get("arrangement"), "null"), Arrangement.class);
        if (a != null)
            db.update("update expert_service_preparation set arrangement=? where preparation_id=?",
                    JSON.toJSONString(new Arrangement(a.serviceType(), a.serviceScope(), a.serviceLocation(),
                            a.plannedStart(), a.plannedEnd(), a.experts(), List.of(), a.region())),
                    id);
    }

    private static ServiceTaskRequests.Member member(Long user, String duty, String expert) {
        var m = new ServiceTaskRequests.Member();
        m.setUserId(user);
        m.setResponsibility(duty);
        m.setExpertId(expert);
        return m;
    }

    @Transactional
    public String confirm(String id, Draft expected) {
        var p = load(id, true);
        require(business(p), "仅授权经办可确认安排");
        if (p.get("order_id") != null)
            return p.get("order_id").toString();
        require("APPROVED".equals(p.get("status")), "请先完成预算审批");
        require(expected != null, "请填写当前派单安排");
        if (expected.revision() != revision(id))
            throw new ServiceException("派单安排已变化，请刷新后确认", 409);
        save(id, expected);
        Arrangement a = JSON.parseObject(load(id, false).get("arrangement").toString(), Arrangement.class);
        ServiceSchedule.period(a.plannedStart(), a.plannedEnd(), true);
        LocalDateTime at = now();
        ServiceSchedule.active(a.plannedEnd(), at);
        require(a != null && quotes.enabled("service_type", a.serviceType()),
                "请选择支持的服务类型");
        require(a.plannedStart() != null && a.plannedEnd() != null && a.plannedEnd().isAfter(a.plannedStart())
                && text(a.serviceType(), 40) && text(a.serviceScope(), 1000)
                && (a.serviceLocation() == null || a.serviceLocation().length() <= 255), "请填写服务内容和有效起止时间");
        require(a.experts() != null && !a.experts().isEmpty(), "请选择参与专家");
        require(invitations.accepted(id, a), "所有参与专家须本人接受当前邀请后才能建单");
        var availableUserIds = expertAvailability.availableForDates(operator.organizationId(),
                a.plannedStart().toLocalDate().toString(), a.plannedEnd().toLocalDate().toString(), id)
                .stream().map(row -> ((Number) row.get("user_id")).longValue())
                .collect(java.util.stream.Collectors.toSet());
        require(a.experts().stream().allMatch(e -> e != null && e.userId() != null
                && availableUserIds.contains(e.userId())),
                "受邀专家当前状态、时间或任务占用已变化，请重新安排");
        for (var invited : invitations.active(id)) {
            consent.verifyAccepted(ServiceInvitationConsent.Kind.INITIAL, invited.get("invitation_id").toString(), ((Number)invited.get("user_id")).longValue());
        }
        var members = new ArrayList<ServiceTaskRequests.Member>();
        var selected = new HashSet<Long>();
        var dispatchRows = dispatchExperts();
        for (var e : a.experts()) {
            require(e != null && e.userId() != null && selected.add(e.userId())
                    && Set.of("LEAD_EXPERT", "COLLABORATOR").contains(Objects.toString(e.responsibility(), "")),
                    "专家或职责无效");
            var match = dispatchRows.stream().filter(row -> Objects.equals(row.get("user_id"), e.userId())).findFirst()
                    .orElseThrow(() -> new ServiceException("专家已不可安排"));
            members.add(member(e.userId(), e.responsibility(), match.get("approved_id").toString()));
        }
        Long customer = ((Number) p.get("customer_id")).longValue();
        require(role(customer, "service_customer"), "需求方授权已变化，请核实需求来源");
        members.add(member(me(), "BUSINESS", null));
        members.add(member(customer, "CUSTOMER", null));
        Estimate estimate = dispatchEstimate(p, a);
        var staff = currentStaff(p);
        validateDispatchStaff(p, staff, selected);
        members.add(member(staff.firstFinanceId(), "FINANCE_REVIEWER", null));
        if (staff.secondFinanceId() != null)
            members.add(member(staff.secondFinanceId(), "FINANCE_REVIEWER", null));
        members.add(member(staff.reportId(), "REPORT_REVIEWER", null));
        members.add(member(staff.creditId(), "CREDIT_MANAGER", null));
        var input = new ServiceTaskRequests.ConfirmedAssignment();
        input.setEventId(id);
        input.setTaskId(id);
        input.setDispatchId(id);
        input.setScheduleId(id);
        input.setDivisionVersion("1");
        input.setOrganizationId(operator.organizationId());
        input.setApprovedBudget((BigDecimal) p.get("approved_budget"));
        input.setServiceType(a.serviceType());
        input.setServiceScope(a.serviceScope());
        input.setServiceLocation(a.serviceLocation());
        input.setPlannedStart(a.plannedStart());
        input.setPlannedEnd(a.plannedEnd());
        input.setMembers(members);
        input.setNodes(a.nodes());
        String order = tasks.receiveConfirmedAssignment(input).getOrderId();
        int approvedRound = db.queryForObject(
                "select coalesce(max(budget_round),0) from expert_service_preparation_budget where preparation_id=? and decision='APPROVED'",
                Integer.class, id);
        quotes.save(id, approvedRound, "DISPATCH", estimate);
        db.update("update expert_service_preparation set status='CREATED',order_id=? where preparation_id=?", order,
                id);
        return order;
    }
}
