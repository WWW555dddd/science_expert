package com.ruoyi.expert.service;

import java.time.LocalDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import com.alibaba.fastjson2.JSON;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.ServicePreparation.*;

/** Mutations require the parent preparation row to be locked by the caller. */
final class ServicePreparationInvitations {
    private final JdbcTemplate db;

    ServicePreparationInvitations(JdbcTemplate db) {
        this.db = db;
    }

    static Arrangement clean(Arrangement a) {
        if (a == null)
            return null;
        return new Arrangement(a.serviceType(), a.serviceScope(), a.serviceLocation(), a.plannedStart(),
                a.plannedEnd(),
                a.experts() == null ? List.of()
                        : a.experts().stream()
                                .map(e -> e == null ? null
                                        : new Expert(e.userId(), e.responsibility(), null, null, null,
                                                e.workDays(), e.billingUnit()))
                                .toList(),
                a.nodes() == null ? List.of() : a.nodes(), a.region());
    }

    static String snapshot(Arrangement a, Expert e) {
        var value = new LinkedHashMap<String, Object>();
        value.put("serviceType", a.serviceType());
        value.put("serviceScope", a.serviceScope());
        value.put("serviceLocation", a.serviceLocation());
        value.put("plannedStart", a.plannedStart());
        value.put("plannedEnd", a.plannedEnd());
        value.put("responsibility", e.responsibility());
        value.put("region", a.region());
        value.put("workDays", e.workDays());
        value.put("billingUnit", e.billingUnit());
        return JSON.toJSONString(value);
    }

    List<Map<String, Object>> history(String id) {
        return db.queryForList(
                "select * from expert_service_preparation_invitation where preparation_id=? order by invited_at,invitation_id",
                id);
    }

    List<Map<String, Object>> active(String id) {
        return db.queryForList(
                "select * from expert_service_preparation_invitation where preparation_id=? and cancelled_at is null",
                id);
    }

    boolean accepted(String id, Arrangement a) {
        if (a == null || a.experts() == null || a.experts().isEmpty())
            return false;
        var rows = active(id);
        var users = new HashSet<Long>();
        for (var e : a.experts()) {
            if (e == null || e.userId() == null || !users.add(e.userId())
                    || rows.stream()
                            .noneMatch(r -> Objects.equals(r.get("user_id"), e.userId())
                                    && "ACCEPTED".equals(r.get("reply_status"))
                                    && snapshot(a, e).equals(r.get("snapshot"))))
                return false;
        }
        return rows.size() == users.size();
    }

    void invalidate(String id, Arrangement a, long actor) {
        for (var row : active(id)) {
            var match = a.experts().stream().filter(Objects::nonNull)
                    .filter(e -> Objects.equals(e.userId(), row.get("user_id"))).findFirst();
            if (match.isEmpty() || !snapshot(a, match.get()).equals(row.get("snapshot")))
                cancelRow(row, actor, match.isEmpty() ? "经办调整了参与人员" : "服务条件或本人职责已变更，需重新邀请");
        }
    }

    void send(String id, Arrangement a, long actor) {
        var rows = active(id);
        for (var e : a.experts()) {
            if (rows.stream().anyMatch(r -> Objects.equals(r.get("user_id"), e.userId())))
                continue;
            int version = db.queryForObject(
                    "select coalesce(max(invitation_version),0)+1 from expert_service_preparation_invitation where preparation_id=? and user_id=?",
                    Integer.class, id, e.userId());
            db.update(
                    "insert into expert_service_preparation_invitation(invitation_id,preparation_id,user_id,responsibility,invitation_version,snapshot,invited_by,invited_at,reply_status) values(?,?,?,?,?,?,?,?,'PENDING')",
                    UUID.randomUUID().toString(), id, e.userId(), e.responsibility(), version, snapshot(a, e),
                    actor, LocalDateTime.now());
        }
    }

    Map<String, Object> get(String prep, String invitation) {
        var rows = db.queryForList(
                "select * from expert_service_preparation_invitation where preparation_id=? and invitation_id=?",
                prep, invitation);
        if (rows.isEmpty())
            throw new ServiceException("邀请不存在或无权访问");
        return rows.getFirst();
    }

    void cancelRow(Map<String, Object> row, long actor, String note) {
        db.update(
                "update expert_service_preparation_invitation set cancelled_at=?,cancelled_by=?,cancel_note=? where invitation_id=? and cancelled_at is null",
                LocalDateTime.now(), actor, note, row.get("invitation_id"));
    }
}
