package com.ticketing.ticket;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SlaAcknowledgementRepository extends JpaRepository<SlaAcknowledgement, SlaAcknowledgement.Key> {

    default boolean isAcknowledged(Ticket ticket) {
        return existsById(new SlaAcknowledgement.Key(ticket.getId(), ticket.getSlaCycle()));
    }
}
