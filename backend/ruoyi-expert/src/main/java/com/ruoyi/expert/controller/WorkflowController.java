package com.ruoyi.expert.controller;

import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.expert.domain.ServiceWorkflow.*;
import com.ruoyi.expert.service.*;

@RestController
@RequestMapping("/expert/service")
@PreAuthorize("@ss.hasPermi('expert:service:view')")
public class WorkflowController {
    private final WorkflowIssueService issues;
    private final WorkflowProjectionService views;
    private final WorkflowArrangementService arrangements;
    private final ServiceCoordinationService coordination;

    public WorkflowController(WorkflowIssueService issues, WorkflowProjectionService views,
            WorkflowArrangementService arrangements, ServiceCoordinationService coordination) {
        this.issues = issues;
        this.views = views;
        this.arrangements = arrangements;
        this.coordination = coordination;
    }

    @GetMapping("/replacement-invitations")
    public AjaxResult invitations() {
        return AjaxResult.success(coordination.invitations());
    }

    @PostMapping("/{order}/replacement-invitations/{invitation}/reply")
    public AjaxResult replyInvitation(@PathVariable String order, @PathVariable String invitation,
            @RequestBody com.ruoyi.expert.domain.ServiceCoordination.InvitationDecision input) {
        coordination.replyInvitation(order, invitation, input);
        return AjaxResult.success();
    }

    @GetMapping("/tasks/{order}/workflow")
    public AjaxResult workflow(@PathVariable String order) {
        return AjaxResult.success(views.workflow(order));
    }

    @GetMapping("/todos")
    public AjaxResult todos(@RequestParam(defaultValue = "todo") String category,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "10") int size) {
        return AjaxResult.success(views.todos(category, page, size));
    }

    @GetMapping("/todos/counts")
    public AjaxResult todoCounts() {
        return AjaxResult.success(views.todoCounts());
    }

    @PostMapping("/todos/{id}/read")
    public AjaxResult read(@PathVariable String id) {
        return AjaxResult.success(views.readState(id));
    }

    @PostMapping("/{order}/nodes/{node}/deadline")
    public AjaxResult deadline(@PathVariable String order, @PathVariable String node,
            @RequestBody NodeDeadline in) {
        var issue = issues.changeDeadline(order, node, in);
        arrangements.dispatch(order, issue);
        return AjaxResult.success((Object) issue);
    }

    @PostMapping("/{order}/coordination/issues")
    public AjaxResult apply(@PathVariable String order, @RequestBody Application in) {
        return AjaxResult.success((Object) issues.apply(order, in));
    }

    @PostMapping("/{order}/coordination/issues/{id}/reply")
    public AjaxResult reply(@PathVariable String order, @PathVariable String id, @RequestBody Reply in) {
        issues.reply(order, id, in.note());
        return AjaxResult.success();
    }

    @PostMapping("/{order}/coordination/issues/{id}/handover")
    public AjaxResult handover(@PathVariable String order, @PathVariable String id, @RequestBody Reply in) {
        issues.handover(order, id, in.note());
        return AjaxResult.success();
    }

    @PostMapping("/{order}/coordination/issues/{id}/withdraw")
    public AjaxResult withdraw(@PathVariable String order, @PathVariable String id) {
        issues.withdraw(order, id);
        return AjaxResult.success();
    }

    @PostMapping("/{order}/coordination/issues/{id}/contacts")
    public AjaxResult contact(@PathVariable String order, @PathVariable String id, @RequestBody Contact in) {
        issues.contact(order, id, in);
        return AjaxResult.success();
    }

    @PostMapping("/{order}/coordination/issues/{id}/decision")
    public AjaxResult decide(@PathVariable String order, @PathVariable String id, @RequestBody Decision in) {
        issues.decide(order, id, in);
        if ("REPLACE".equals(in.action()))
            issues.dispatchReplacement(order, id);
        if ("ADJUST".equals(in.action()) || "RESUME".equals(in.action()))
            arrangements.dispatch(order, id);
        return AjaxResult.success();
    }
}
