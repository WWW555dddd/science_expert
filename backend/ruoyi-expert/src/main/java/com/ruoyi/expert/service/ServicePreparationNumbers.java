package com.ruoyi.expert.service;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import com.ruoyi.common.exception.ServiceException;

/** Number allocation runs inside the preparation creation transaction. Preview never allocates. */
public final class ServicePreparationNumbers {
    private final JdbcTemplate db;

    ServicePreparationNumbers(JdbcTemplate db) {
        this.db = db;
    }

    private long historical(long org) {
        long highest = 0;
        for (String ref : db.queryForList(
                "select source_ref from expert_service_preparation where organization_id=?", String.class, org)) {
            if (ref != null && ref.matches("XQ[0-9]+")) {
                try {
                    highest = Math.max(highest, Long.parseLong(ref.substring(2)));
                } catch (NumberFormatException ex) {
                    throw new ServiceException("历史需求编号超出可用范围，请核对编号");
                }
            }
        }
        return highest;
    }

    private String format(long value) {
        return "XQ" + String.format(Locale.ROOT, "%04d", value);
    }

    String preview(long org) {
        var counters = db.queryForList(
                "select last_number from expert_service_preparation_number where organization_id=?", Long.class,
                org);
        return next(Math.max(historical(org), counters.isEmpty() ? 0 : counters.getFirst()));
    }

    private String next(long value) {
        if (value == Long.MAX_VALUE)
            throw new ServiceException("需求编号已达到上限");
        return format(value + 1);
    }

    long lock(long org) {
        db.update(
                "insert into expert_service_preparation_number(organization_id,last_number) values(?,0) on duplicate key update last_number=last_number",
                org);
        return Math.max(historical(org), db.queryForObject(
                "select last_number from expert_service_preparation_number where organization_id=? for update",
                Long.class, org));
    }

    String check(long current, String expected) {
        String actual = next(current);
        if (!actual.equals(expected))
            throw new NumberChanged(actual);
        return actual;
    }

    void advance(long org, long value) {
        db.update("update expert_service_preparation_number set last_number=? where organization_id=?", value, org);
    }

    public static final class NumberChanged extends RuntimeException {
        private final String nextNumber;

        NumberChanged(String nextNumber) {
            super("需求编号已更新，请核对后再次保存");
            this.nextNumber = nextNumber;
        }

        public String getNextNumber() {
            return nextNumber;
        }
    }
}
