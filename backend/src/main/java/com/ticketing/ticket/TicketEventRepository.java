package com.ticketing.ticket;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TicketEventRepository extends JpaRepository<TicketEvent, Long> {

    @Query("""
            select e from TicketEvent e
            join fetch e.actor
            left join fetch e.reply
            where e.ticket.id = ?1
            order by e.createdAt asc, e.id asc""")
    List<TicketEvent> findTimeline(Long ticketId);
}
