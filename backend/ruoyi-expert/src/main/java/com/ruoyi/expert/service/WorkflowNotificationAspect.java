package com.ruoyi.expert.service;

import java.util.*;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import com.ruoyi.expert.domain.ServiceTask;

/** Wraps state changes and reminder projection in one database transaction. */
@Aspect
@Component
@Order(10)
public class WorkflowNotificationAspect {
    private final TransactionTemplate transactions;
    private final WorkflowNotificationService notices;
    private final WorkflowStore store;
    private final ThreadLocal<Set<String>> subjects = new ThreadLocal<>();

    public WorkflowNotificationAspect(PlatformTransactionManager manager, WorkflowNotificationService notices,
            WorkflowStore store) {
        this.transactions = new TransactionTemplate(manager);
        this.notices = notices;
        this.store = store;
    }

    @Around("(execution(public * com.ruoyi.expert.service.Service*.*(..)) || execution(public * com.ruoyi.expert.service.Workflow*.*(..))) && @annotation(tx) && !within(com.ruoyi.expert.service.WorkflowNotification*)")
    public Object mutate(ProceedingJoinPoint call, Transactional tx) throws Throwable {
        if (tx.readOnly())
            return call.proceed();
        boolean outer = subjects.get() == null;
        if (outer)
            subjects.set(new LinkedHashSet<>());
        try {
            return transactions.execute(status -> {
                try {
                    for (Object arg : call.getArgs())
                        if (arg instanceof String id && id.length() <= 100)
                            subjects.get().add(id);
                        else if (arg instanceof com.ruoyi.expert.domain.ServiceFinance.ReceiptInput receipt)
                            subjects.get().add(receipt.orderId());
                    Object value = call.proceed();
                    if (value instanceof ServiceTask task)
                        subjects.get().add(task.getOrderId());
                    if (value instanceof String id && id.length() <= 100)
                        subjects.get().add(id);
                    if (outer)
                        for (String id : subjects.get()) {
                            if (store.exists("select count(*) from expert_service_order where order_id=?", id))
                                notices.syncOrder(id);
                            notices.syncPreparation(id);
                        }
                    return value;
                } catch (Throwable e) {
                    status.setRollbackOnly();
                    throw new MutationFailure(e);
                }
            });
        } catch (MutationFailure e) {
            throw e.getCause();
        } finally {
            if (outer)
                subjects.remove();
        }
    }

    private static class MutationFailure extends RuntimeException {
        MutationFailure(Throwable cause) {
            super(cause);
        }
    }
}
