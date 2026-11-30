package com.ruoyi.expert.integration;

import com.ruoyi.expert.domain.ServiceCoordination.ArrangementEvent;

/** An inbound transport supplies its authenticated organization and the original request ID. */
public interface ServiceArrangementEventReceiver {
    void receiveArrangement(String orderId,long sourceOrganization,ArrangementEvent event);
}
