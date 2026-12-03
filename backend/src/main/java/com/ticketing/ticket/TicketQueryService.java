package com.ticketing.ticket;

import com.ticketing.common.AppClock;
import com.ticketing.common.PageResponse;
import com.ticketing.ticket.TicketDtos.ReplyView;
import com.ticketing.ticket.TicketDtos.SlaView;
import com.ticketing.ticket.TicketDtos.TicketActions;
import com.ticketing.ticket.TicketDtos.TicketDetail;
import com.ticketing.ticket.TicketDtos.TicketListItem;
import com.ticketing.ticket.TicketDtos.TimelineEntry;
import com.ticketing.ticket.TicketDtos.TransitionOption;
import com.ticketing.user.User;
import com.ticketing.user.UserSummary;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read side of tickets: turns entities into the views the API returns. */
@Service
@Transactional(readOnly = true)
public class TicketQueryService {

    private final TicketService ticketService;
    private final TicketSearch search;
    private final ReplyRepository replies;
    private final TicketEventRepository events;
    private final SlaAcknowledgementRepository acknowledgements;
    private final TicketPermissions permissions;
    private final TicketLifecycle lifecycle;
    private final SlaCalculator sla;
    private final AppClock clock;

    public TicketQueryService(TicketService ticketService, TicketSearch search, ReplyRepository replies,
                              TicketEventRepository events, SlaAcknowledgementRepository acknowledgements,
                              TicketPermissions permissions, TicketLifecycle lifecycle, SlaCalculator sla,
                              AppClock clock) {
        this.ticketService = ticketService;
        this.search = search;
        this.replies = replies;
        this.events = events;
        this.acknowledgements = acknowledgements;
        this.permissions = permissions;
        this.lifecycle = lifecycle;
        this.sla = sla;
        this.clock = clock;
    }

    public PageResponse<TicketListItem> list(TicketSearch.Filter filter, User viewer, int page, int size) {
        TicketSearch.Result result = search.search(filter, viewer, page, size);
        Instant now = clock.now();
        List<TicketListItem> items = result.tickets().stream().map(t -> listItem(t, now)).toList();
        return PageResponse.of(items, result.total(), page, size);
    }

    public TicketDetail detail(Long id, User viewer) {
        Ticket ticket = ticketService.load(id);
        permissions.requireView(viewer, ticket);
        return detail(ticket, viewer);
    }

    private TicketDetail detail(Ticket ticket, User viewer) {
        Instant now = clock.now();
        boolean canWork = permissions.canWork(viewer, ticket);

        List<TransitionOption> transitions = lifecycle.nextStatuses(ticket.getStatus()).stream()
                .sorted(Comparator.comparing(Enum::ordinal))
                .map(target -> {
                    String reason = !canWork ? "You are not working on this ticket."
                            : lifecycle.check(ticket, target, viewer, now)
                                    .map(TicketLifecycle.Refusal::reason).orElse(null);
                    return new TransitionOption(target, reason == null, reason);
                })
                .toList();

        TicketActions actions = new TicketActions(
                canWork && !ticket.isArchived(),
                canWork && !ticket.isArchived(),
                viewer.isSupervisor() && !ticket.isArchived(),
                permissions.canClaim(viewer, ticket),
                permissions.canManageCollaborators(viewer, ticket) && !ticket.isArchived(),
                canWork,
                permissions.canAcknowledgeAlert(viewer, ticket));

        List<UserSummary> collaborators = ticket.getCollaborators().stream()
                .map(TicketCollaborator::getUser)
                .sorted(Comparator.comparing(User::getFullName))
                .map(UserSummary::of)
                .toList();

        List<ReplyView> replyViews = replies.findForTicket(ticket.getId()).stream()
                .map(r -> new ReplyView(r.getId(), r.getBody(), r.isInternal(), r.getAuthorKind(),
                        UserSummary.of(r.getAuthor()), r.getCreatedAt()))
                .toList();

        boolean alerting = sla.isAlerting(ticket, now);
        return new TicketDetail(
                ticket.getId(), ticket.getSubject(), ticket.getDescription(),
                ticket.getRequesterName(), ticket.getRequesterEmail(),
                ticket.getStatus(), ticket.getPriority(), ticket.getCategory(),
                UserSummary.of(ticket.getAssignee()), UserSummary.of(ticket.getCreatedBy()), collaborators,
                ticket.getCreatedAt(), ticket.getUpdatedAt(), ticket.getResolvedAt(), ticket.getClosedAt(),
                ticket.getArchivedAt(), sla.view(ticket, now),
                alerting, alerting && acknowledgements.isAcknowledged(ticket),
                replyViews, transitions, actions, ticket.getVersion());
    }

    public List<TimelineEntry> timeline(Long id, User viewer) {
        Ticket ticket = ticketService.load(id);
        permissions.requireView(viewer, ticket);
        return events.findTimeline(id).stream()
                .map(e -> new TimelineEntry(e.getId(), e.getType(), UserSummary.of(e.getActor()),
                        e.getOldValue(), e.getNewValue(),
                        e.getReply() == null ? null : e.getReply().getId(),
                        e.getReply() == null ? null : e.getReply().isInternal(),
                        e.getCreatedAt()))
                .toList();
    }

    public List<Ticket> exportRows(TicketSearch.Filter filter, User viewer, int limit) {
        return search.searchAll(filter, viewer, limit);
    }

    public TicketListItem listItem(Ticket t, Instant now) {
        SlaView slaView = sla.view(t, now);
        return new TicketListItem(t.getId(), t.getSubject(), t.getStatus(), t.getPriority(), t.getCategory(),
                t.getRequesterName(), t.getRequesterEmail(), UserSummary.of(t.getAssignee()),
                t.getCreatedAt(), t.getUpdatedAt(), t.isArchived(), slaView);
    }
}
