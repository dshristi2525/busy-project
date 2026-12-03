package com.ticketing.ticket;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ReplyRepository extends JpaRepository<Reply, Long> {

    @Query("select r from Reply r join fetch r.author where r.ticket.id = ?1 order by r.createdAt asc, r.id asc")
    List<Reply> findForTicket(Long ticketId);
}
