package com.ruoyi.expert.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;
import com.ruoyi.expert.domain.ServiceTask;
import com.ruoyi.expert.domain.ServiceMaterialReference;
import com.ruoyi.expert.domain.ServiceTaskMember;
import com.ruoyi.expert.domain.ServiceTaskNode;

public interface ServiceTaskMapper
{
    @org.apache.ibatis.annotations.Select("select count(*) from expert_service_evaluation where order_id = #{orderId}")
    int countRatings(String orderId);

    Long selectOrganizationId(Long userId);

    List<ServiceTask> selectVisible(@Param("userId") Long userId, @Param("org") Long org,
            @Param("filter") com.ruoyi.expert.domain.ServiceSearch filter);

    String lockOrder(String orderId);

    int confirmMember(@Param("orderId") String orderId, @Param("userId") Long userId);

    int confirmed(@Param("orderId") String orderId, @Param("userId") Long userId);

    ServiceTask selectById(String orderId);

    ServiceTask selectBySourceEventId(String sourceEventId);

    int insertOrder(ServiceTask task);

    int insertMember(ServiceTaskMember member);

    List<ServiceTaskMember> selectMembers(String orderId);

    List<ServiceTaskMember> selectMemberNames(@Param("userIds") List<Long> userIds);

    List<ServiceTaskNode> selectNodes(String orderId);

    ServiceTaskNode selectNode(@Param("orderId") String orderId,
            @Param("nodeCode") String nodeCode);

    int updateNodeProgress(@Param("orderId") String orderId,
            @Param("nodeCode") String nodeCode,
            @Param("progressPercent") Integer progressPercent,
            @Param("nodeStatus") String nodeStatus,
            @Param("latestSummary") String latestSummary,
            @Param("version") Integer version);

    int countIncompleteNodes(String orderId);

    int countOpenCases(String orderId);

    int countPendingBudgets(String orderId);

    String latestResultDecision(String orderId);

    int insertMaterial(ServiceMaterialReference material);

    List<ServiceMaterialReference> selectMaterials(String orderId);

    int updateExecutionStatus(@Param("orderId") String orderId,
            @Param("executionStatus") String executionStatus);

    int insertTimeline(@Param("orderId") String orderId,
            @Param("stageCode") String stageCode,
            @Param("eventType") String eventType,
            @Param("eventSummary") String eventSummary,
            @Param("operatorUserId") Long operatorUserId,
            @Param("operatorName") String operatorName);

    List<Map<String, Object>> selectTimeline(String orderId);
}
