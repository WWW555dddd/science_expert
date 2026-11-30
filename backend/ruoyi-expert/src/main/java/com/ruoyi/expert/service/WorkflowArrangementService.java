package com.ruoyi.expert.service;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.integration.ServiceArrangementChangePort;
import com.ruoyi.expert.integration.ServiceArrangementChangePort.*;
import com.ruoyi.expert.mapper.ServiceTaskMapper;

@Service
public class WorkflowArrangementService {
    private final WorkflowStore store;
    private final ServiceTaskMapper tasks;
    private final Optional<ServiceArrangementChangePort> port;

    public WorkflowArrangementService(WorkflowStore store, ServiceTaskMapper tasks,
            Optional<ServiceArrangementChangePort> port) {
        this.store = store;
        this.tasks = tasks;
        this.port = port;
    }

    @Transactional
    public void dispatch(String order, String issue) {
        tasks.lockOrder(order);

        var requests = store.db.query("""
            select request_id,organization_id,task_id,base_version,node_code,requested_end
            from expert_service_change_request where issue_id=? and order_id=? and state='PENDING'
            """,
                (r, k) -> new Request(r.getString("request_id"), order, r.getLong("organization_id"),
                        r.getString("task_id"),
                        r.getString("base_version"), r.getString("node_code"),
                        WorkflowIssueService.time(r, "requested_end")),
                issue, order);
        if (requests.isEmpty() || store.exists(
                "select count(*) from expert_service_coordination where order_id=? and case_status='CONFIRMING'",
                order))
            return;

        var req = requests.getFirst();
        if (!Objects.equals(tasks.selectById(order).getDivisionVersion(), req.divisionVersion())) {
            store.db.update("update expert_service_change_request set state='STALE' where request_id=?",
                    req.requestId());
            store.db.update(
                    "update expert_service_issue set issue_status=case when issue_status='RESUME_PENDING' then 'PAUSED' else 'CONTACTED' end where issue_id=?",
                    issue);
            store.notifyBusiness(order, issue, "安排版本已变化", "请基于当前分工重新批准调整");
            return;
        }

        Receipt result;
        try {
            result = port.orElseGet(() -> new LocalServiceArrangement(store)).request(req);
        } catch (RuntimeException unavailable) {
            return;
        }

        if (result != null && Objects.equals(req.requestId(), result.requestId())
                && Objects.equals(order, result.orderId())
                && Objects.equals(req.divisionVersion(), result.baseVersion())
                && Objects.equals(req.nodeCode(), result.nodeCode())) {
            receive(req.organizationId(), result);
        }
    }

    /** The inbound adapter authenticates the external organization before calling this entry point. */
    @Transactional
    public void receive(long organization, Receipt receipt) {
        if (receipt == null || receipt.eventId() == null || receipt.eventId().isBlank()
                || receipt.eventId().length() > 100 || organization != receipt.organizationId())
            throw new ServiceException("回执身份无效", 403);

        String order = receipt.orderId();
        tasks.lockOrder(order);
        var task = tasks.selectById(order);
        if (task == null || !Objects.equals(organization, task.getOrganizationId()))
            throw new ServiceException("回执工单组织不一致", 403);

        var hash = ServiceTaskService.fingerprint(receipt);
        var previous = store.db.queryForList(
                "select payload_hash from expert_service_exchange where source_kind='ARRANGEMENT' and event_id=?", String.class,
                receipt.eventId());
        if (!previous.isEmpty()) {
            if (!hash.equals(previous.getFirst()))
                throw new ServiceException("相同回执标识的内容不一致");
            return;
        }

        var ids = store.db.queryForList(
                "select issue_id from expert_service_change_request where request_id=? and order_id=? and base_version=? and node_code=? and state='PENDING'",
                String.class, receipt.requestId(), order, receipt.baseVersion(), receipt.nodeCode());
        if (ids.size() != 1)
            throw new ServiceException("调整回执与待生效请求不一致");

        String issue = ids.getFirst();
        if (!Set.of("WAIT_CONFIRM", "IN_PROGRESS").contains(task.getExecutionStatus())
                || !Objects.equals(receipt.baseVersion(), task.getDivisionVersion())
                || !store.exists(
                        "select count(*) from expert_service_issue where issue_id=? and order_id=? and node_code=? and issue_status in ('AWAITING_ADJUSTMENT','RESUME_PENDING')",
                        issue, order, receipt.nodeCode()))
            throw new ServiceException("正式安排回执与当前工单或待办请求不匹配");

        if ("REJECTED".equals(receipt.status())) {
            WorkflowIssueService.required(receipt.reason(), "变更被拒原因");
            store.db.update("insert into expert_service_exchange(source_kind,event_id,order_id,issue_id,payload_hash) values('ARRANGEMENT',?,?,?,?)", receipt.eventId(),
                    order, issue, hash);
            store.db.update("update expert_service_change_request set state='REJECTED' where request_id=?",
                    receipt.requestId());
            store.db.update(
                    "update expert_service_issue set issue_status=case when issue_status='RESUME_PENDING' then 'PAUSED' else 'CONTACTED' end where issue_id=?",
                    issue);
            store.db.update(
                    "insert into expert_service_issue_event(issue_id,event_type,note,operator_name,event_time) values(?,'ARRANGEMENT_REJECTED',?,'安排服务',?)",
                    issue, receipt.reason(), store.now());
            tasks.insertTimeline(order, "EXECUTION", "ARRANGEMENT_REJECTED", receipt.reason(), 0L, "安排服务");
            return;
        }

        if ((receipt.status() != null && !"APPROVED".equals(receipt.status())) || receipt.divisionVersion() == null
                || receipt.divisionVersion().isBlank()
                || receipt.divisionVersion().length() > 64
                || receipt.divisionVersion().equals(receipt.baseVersion()) || receipt.approvedEnd() == null
                || receipt.approvedEnd().isBefore(task.getPlannedStart()) || (receipt.approvedScope() != null
                        && (receipt.approvedScope().isBlank() || receipt.approvedScope().length() > 1000)))
            throw new ServiceException("正式安排回执中的版本或服务条件无效");
        if (store.exists(
                "select count(*) from expert_service_coordination where order_id=? and case_status='CONFIRMING'",
                order))
            throw new ServiceException("接续确认在途，请按原回执编号稍后重试");

        store.guardNode(order, receipt.nodeCode(), true);
        if (store.db.update(
                "update expert_service_node set planned_end=?,version=version+1 where order_id=? and node_code=? and node_status not in ('COMPLETED','CANCELLED')",
                receipt.approvedEnd(), order, receipt.nodeCode()) != 1)
            throw new ServiceException("节点已结束");
        store.db.update(
                "update expert_service_order set planned_end=greatest(planned_end,?),service_scope=coalesce(?,service_scope), division_version=?,version=version+1, update_time=? where order_id=?",
                receipt.approvedEnd(), receipt.approvedScope(), receipt.divisionVersion(), store.now(), order);
        store.db.update("insert into expert_service_exchange(source_kind,event_id,order_id,issue_id,payload_hash) values('ARRANGEMENT',?,?,?,?)", receipt.eventId(), order,
                issue, hash);
        if (store.exists(
                "select count(*) from expert_service_issue where issue_id=? and issue_status='RESUME_PENDING'",
                issue)) {
            store.db.update(
                    "insert into expert_service_issue_event(issue_id,event_type,note,operator_name,event_time) values(?,'RESUMED','新期限已生效，恢复节点执行','安排服务',?)",
                    issue, store.now());
        }
        store.db.update("update expert_service_issue set issue_status='RESOLVED'  where issue_id=?", issue);

        String actor = port.isEmpty() ? "本地安排服务" : "课题二安排服务";
        store.db.update(
                "insert into expert_service_issue_event(issue_id,event_type,note,operator_name,event_time) values(?,'ARRANGEMENT_EFFECTIVE',?,?,?)",
                issue,
                "回执 " + receipt.eventId() + "，分工 " + receipt.divisionVersion() + "，正式期限 " + receipt.approvedEnd(),
                actor, store.now());
        tasks.insertTimeline(order, "EXECUTION", "ARRANGEMENT_EFFECTIVE",
                "节点 " + receipt.nodeCode() + " 的正式期限已调为 " + receipt.approvedEnd(), 0L, actor);
        store.db.update("update expert_service_change_request set state='EFFECTIVE' where request_id=?",
                receipt.requestId());
        store.finishIssue(issue);
    }
}
