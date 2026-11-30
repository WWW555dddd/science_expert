package com.ruoyi.expert.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.jdbc.core.JdbcTemplate;
import com.alibaba.fastjson2.JSON;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.ServicePreparation.Demand;
import com.ruoyi.expert.domain.ServicePreparation.Location;

final class DemandLocations {
    private static final Map<String, Integer> DEPTH = Map.of("COUNTRY", 0, "PROVINCE", 1, "CITY", 2,
            "COUNTY", 3, "TOWN", 4, "VILLAGE", 5, "ADDRESS", 0);

    private DemandLocations() {
    }

    static void validate(List<Location> locations) {
        if (locations == null || locations.isEmpty())
            return;
        if (locations.size() > 30)
            throw new ServiceException("每版需求最多登记 30 个地点");
        for (var place : locations) {
            if (place == null || place.level() == null || !DEPTH.containsKey(place.level()))
                throw new ServiceException("请选择服务地点层级");
            var path = place.areaPath() == null ? List.<String>of() : place.areaPath();
            boolean address = "ADDRESS".equals(place.level());
            if (path.size() > 5 || (!address && path.size() != DEPTH.get(place.level()))
                    || path.stream().anyMatch(s -> s == null || s.isBlank() || s.length() > 64))
                throw new ServiceException("请按省、市、县、乡镇、村的顺序填写区划");
            String detail = Objects.toString(place.address(), "");
            if (detail.length() > 255 || (address && detail.isBlank()))
                throw new ServiceException("请填写不超过 255 字的详细地址");
            boolean point = place.longitude() != null || place.latitude() != null;
            if (point && (!address || place.longitude() == null || place.latitude() == null
                    || place.longitude().abs().compareTo(BigDecimal.valueOf(180)) > 0
                    || place.latitude().abs().compareTo(BigDecimal.valueOf(90)) > 0
                    || !"GCJ02".equals(place.coordinateSystem())))
                throw new ServiceException("请核对地图坐标及坐标系");
        }
    }

    static void save(JdbcTemplate db, String id, int version, Demand demand) {
        var locations = demand.locations();
        if (locations == null || locations.isEmpty())
            return;
        validate(locations);
        int line = 0;
        for (var p : locations) {
            db.update(
                    """
                    insert into expert_service_demand_location
                    (preparation_id,version,line_no,level_code,area_path,address,longitude,latitude,coordinate_system)
                    values(?,?,?,?,?,?,?,?,?)
                    """,
                    id, version, ++line, p.level(),
                    JSON.toJSONString(p.areaPath() == null ? List.of() : p.areaPath()),
                    Objects.toString(p.address(), ""), p.longitude(), p.latitude(), p.coordinateSystem());
        }
    }
}
