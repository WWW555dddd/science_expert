package com.ruoyi.expert.mapper;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.ruoyi.expert.domain.ServiceCoordination.*;

public interface ServiceCoordinationMapper {
    Long lockOrder(String orderId);

    List<CaseRecord> cases(String orderId);

    CaseRecord findCase(@Param("orderId") String orderId, @Param("id") String id);

    void insertCase(@Param("id") String id, @Param("orderId") String orderId,
            @Param("user") Long user, @Param("worker") Long worker, @Param("e") Evidence evidence,
            @Param("created") java.time.LocalDateTime created);

    void saveRequest(@Param("id") String id, @Param("payload") String payload);

    String requestPayload(String id);

    void delivery(@Param("id") String id, @Param("note") String note, @Param("p") Proposal proposal);

    void closeCase(@Param("id") String id, @Param("status") String status,
            @Param("decision") String decision, @Param("end") LocalDateTime end);

    void closeRelated(@Param("orderId") String orderId, @Param("user") Long user,
            @Param("id") String id, @Param("decision") String decision);

    int retire(@Param("orderId") String orderId, @Param("member") Long member);

    int transfer(@Param("orderId") String orderId, @Param("oldUser") Long oldUser, @Param("newUser") Long newUser);

    void acceptDivision(@Param("orderId") String orderId, @Param("c") CaseRecord c);

    List<ReportRecord> reports(String orderId);
}
