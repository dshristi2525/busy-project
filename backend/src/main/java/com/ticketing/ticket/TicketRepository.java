package com.ticketing.ticket;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TicketRepository extends JpaRepository<Ticket, Long> {

    @Query("""
            select t from Ticket t
            left join fetch t.assignee
            left join fetch t.collaborators c
            left join fetch c.user
            where t.id = ?1""")
    Optional<Ticket> findDetailed(Long id);

    @Query("select t from Ticket t left join fetch t.assignee where t.id in ?1")
    List<Ticket> findAllWithAssignee(Collection<Long> ids);
}
