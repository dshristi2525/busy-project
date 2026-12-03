package com.ticketing.alert;

import com.ticketing.common.ApiException;
import com.ticketing.common.AppClock;
import com.ticketing.ticket.EventType;
import com.ticketing.ticket.SlaAcknowledgement;
import com.ticketing.ticket.SlaAcknowledgementRepository;
import com.ticketing.ticket.SlaCalculator;
import com.ticketing.ticket.Ticket;
import com.ticketing.ticket.TicketDtos.TicketListItem;
import com.ticketing.ticket.TicketEvent;
import com.ticketing.ticket.TicketEventRepository;
import com.ticketing.ticket.TicketPermissions;
import com.ticketing.ticket.TicketQueryService;
import com.ticketing.ticket.TicketRepository;
import com.ticketing.user.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * SLA alerts are not stored rows. They are computed: a ticket is alerting while its clock is
 * running and its due time is past, or within the warning window, <em>and</em> nobody has
 * acknowledged it in the current SLA cycle. Nothing has to "fire" or be cleaned up, and the
 * list cannot drift out of sync with the tickets.
 */
@Service
@Transactional(readOnly = true)
public class AlertService {

    public record AlertItem(TicketListItem ticket, boolean canAcknowledge) {}

    private static final String ALERTING_WHERE = """
            where t.archivedAt is null
              and t.slaDueAt is not null
              and t.slaDueAt <= :threshold
              and not exists (
                  select 1 from SlaAcknowledgement a
                  where a.id.ticketId = t.id and a.id.slaCycle = t.slaCycle)
              and (:supervisor = true
                   or t.assignee is null
                   or t.assignee.id = :userId
                   or exists (select 1 from TicketCollaborator c where c.ticket = t and c.user.id = :userId))
            """;

    private final EntityManager em;
    private final TicketRepository tickets;
    private final TicketEventRepository events;
    private final SlaAcknowledgementRepository acknowledgements;
    private final TicketPermissions permissions;
    private final TicketQueryService queries;
    private final SlaCalculator sla;
    private final AppClock clock;

    public AlertService(EntityManager em, TicketRepository tickets, TicketEventRepository events,
                        SlaAcknowledgementRepository acknowledgements, TicketPermissions permissions,
                        TicketQueryService queries, SlaCalculator sla, AppClock clock) {
        this.em = em;
        this.tickets = tickets;
        this.events = events;
        this.acknowledgements = acknowledgements;
        this.permissions = permissions;
        this.queries = queries;
        this.sla = sla;
        this.clock = clock;
    }

    public List<AlertItem> list(User user) {
        Instant now = clock.now();
        TypedQuery<Ticket> query = em.createQuery(
                "select t from Ticket t left join fetch t.assignee " + ALERTING_WHERE + " order by t.slaDueAt asc",
                Ticket.class);
        bind(query, user, now);
        return query.setMaxResults(500).getResultList().stream()
                .map(t -> new AlertItem(queries.listItem(t, now), permissions.canAcknowledgeAlert(user, t)))
                .toList();
    }

    public long count(User user) {
        TypedQuery<Long> query = em.createQuery("select count(t) from Ticket t " + ALERTING_WHERE, Long.class);
        bind(query, user, clock.now());
        return query.getSingleResult();
    }

    @Transactional
    public void acknowledge(Long ticketId, User user) {
        Ticket ticket = tickets.findDetailed(ticketId)
                .orElseThrow(() -> ApiException.notFound("Ticket #" + ticketId + " does not exist."));
        permissions.requireAcknowledgeAlert(user, ticket);
        Instant now = clock.now();
        if (!sla.isAlerting(ticket, now)) {
            throw ApiException.conflict("Ticket #" + ticketId
                    + " has no active SLA alert: its clock is paused or stopped, or it is not close to its target.");
        }
        if (acknowledgements.isAcknowledged(ticket)) {
            throw ApiException.conflict("The alert for ticket #" + ticketId + " is already acknowledged.");
        }
        acknowledgements.save(new SlaAcknowledgement(ticket, user, now));
        events.save(new TicketEvent(ticket, user, EventType.SLA_ACKNOWLEDGED, null,
                "cycle " + ticket.getSlaCycle(), null, now));
    }

    private void bind(TypedQuery<?> query, User user, Instant now) {
        query.setParameter("threshold", sla.alertThreshold(now));
        query.setParameter("supervisor", user.isSupervisor());
        query.setParameter("userId", user.getId());
    }
}
