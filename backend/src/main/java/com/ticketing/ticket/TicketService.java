package com.ticketing.ticket;

import com.ticketing.common.ApiException;
import com.ticketing.common.AppClock;
import com.ticketing.ticket.TicketDtos.AssignRequest;
import com.ticketing.ticket.TicketDtos.CreateTicketRequest;
import com.ticketing.ticket.TicketDtos.ReplyRequest;
import com.ticketing.ticket.TicketDtos.UpdateTicketRequest;
import com.ticketing.user.User;
import com.ticketing.user.UserRepository;
import java.time.Instant;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * All writes to tickets. Every public method:
 * <ol>
 *   <li>loads the ticket and checks the actor's permission ({@link TicketPermissions}),</li>
 *   <li>checks the business rule ({@link TicketLifecycle} for status moves),</li>
 *   <li>applies the change and appends to the timeline in the same transaction.</li>
 * </ol>
 * Because the timeline write shares the transaction, a change cannot be saved without its
 * history entry, and vice versa.
 */
@Service
@Transactional
public class TicketService {

    private final TicketRepository tickets;
    private final ReplyRepository replies;
    private final TicketEventRepository events;
    private final UserRepository users;
    private final TicketPermissions permissions;
    private final TicketLifecycle lifecycle;
    private final SlaCalculator sla;
    private final AppClock clock;

    public TicketService(TicketRepository tickets, ReplyRepository replies, TicketEventRepository events,
                         UserRepository users, TicketPermissions permissions, TicketLifecycle lifecycle,
                         SlaCalculator sla, AppClock clock) {
        this.tickets = tickets;
        this.replies = replies;
        this.events = events;
        this.users = users;
        this.permissions = permissions;
        this.lifecycle = lifecycle;
        this.sla = sla;
        this.clock = clock;
    }

    // --- create / edit ----------------------------------------------------------------------------

    public Ticket create(CreateTicketRequest req, User actor) {
        Instant now = clock.now();
        User assignee = req.assigneeId() == null ? null : activeUser(req.assigneeId());
        if (assignee != null && !actor.isSupervisor() && !assignee.getId().equals(actor.getId())) {
            throw ApiException.forbidden("Agents can create tickets unassigned or assigned to themselves only.");
        }
        Ticket ticket = new Ticket(req.subject().trim(), req.description().trim(), req.requesterName().trim(),
                req.requesterEmail().trim(), req.priority(), req.category(), actor,
                sla.targetMinutesFor(req.priority()), now);
        ticket.setAssignee(assignee);
        tickets.save(ticket);
        log(ticket, actor, EventType.CREATED, null, TicketStatus.NEW.name(), now);
        if (assignee != null) {
            log(ticket, actor, EventType.REASSIGNED, null, assignee.getFullName(), now);
        }
        return ticket;
    }

    public Ticket update(Long id, UpdateTicketRequest req, User actor) {
        Ticket ticket = load(id);
        permissions.requireWork(actor, ticket);
        requireNotArchived(ticket);
        Instant now = clock.now();
        boolean changed = false;

        if (req.subject() != null && !req.subject().trim().equals(ticket.getSubject())) {
            logEdit(ticket, actor, "subject", ticket.getSubject(), req.subject().trim(), now);
            ticket.setSubject(req.subject().trim());
            changed = true;
        }
        if (req.description() != null && !req.description().trim().equals(ticket.getDescription())) {
            logEdit(ticket, actor, "description", preview(ticket.getDescription()), preview(req.description().trim()), now);
            ticket.setDescription(req.description().trim());
            changed = true;
        }
        if (req.requesterName() != null && !req.requesterName().trim().equals(ticket.getRequesterName())) {
            logEdit(ticket, actor, "requester", ticket.getRequesterName(), req.requesterName().trim(), now);
            ticket.setRequesterName(req.requesterName().trim());
            changed = true;
        }
        if (req.requesterEmail() != null && !req.requesterEmail().trim().equalsIgnoreCase(ticket.getRequesterEmail())) {
            logEdit(ticket, actor, "requester email", ticket.getRequesterEmail(), req.requesterEmail().trim(), now);
            ticket.setRequesterEmail(req.requesterEmail().trim());
            changed = true;
        }
        if (req.category() != null && req.category() != ticket.getCategory()) {
            logEdit(ticket, actor, "category", ticket.getCategory().name(), req.category().name(), now);
            ticket.setCategory(req.category());
            changed = true;
        }
        if (req.priority() != null && req.priority() != ticket.getPriority()) {
            logEdit(ticket, actor, "priority", ticket.getPriority().name(), req.priority().name(), now);
            ticket.setPriority(req.priority());
            // The target follows the priority. Time already spent waiting still counts against it.
            ticket.changeSlaTarget(sla.targetMinutesFor(req.priority()));
            changed = true;
        }
        if (changed) {
            ticket.touch(now);
        }
        return ticket;
    }

    // --- lifecycle ----------------------------------------------------------------------------------

    public Ticket changeStatus(Long id, TicketStatus target, User actor) {
        Ticket ticket = load(id);
        permissions.requireWork(actor, ticket);
        transition(ticket, target, actor, clock.now());
        return ticket;
    }

    private void transition(Ticket ticket, TicketStatus target, User actor, Instant now) {
        lifecycle.require(ticket, target, actor, now);
        TicketStatus from = ticket.getStatus();

        switch (target) {
            case OPEN -> {
                if (from == TicketStatus.RESOLVED || from == TicketStatus.CLOSED) {
                    ticket.restartClockForNewCycle(now);
                    ticket.setResolvedAt(null);
                    ticket.setClosedAt(null);
                } else {
                    ticket.startClock(now); // NEW→OPEN keeps running; PENDING→OPEN resumes
                }
            }
            case PENDING -> ticket.pauseClock(now);
            case RESOLVED -> {
                ticket.pauseClock(now);
                ticket.setResolvedAt(now);
            }
            case CLOSED -> ticket.setClosedAt(now);
            case NEW -> throw new IllegalStateException("unreachable: lifecycle never allows a move to NEW");
        }
        ticket.setStatus(target);
        ticket.touch(now);
        log(ticket, actor, EventType.STATUS_CHANGED, from.name(), target.name(), now);
    }

    // --- assignment & collaborators --------------------------------------------------------------

    public Ticket assign(Long id, AssignRequest req, User actor) {
        Ticket ticket = load(id);
        requireNotArchived(ticket);
        User newAssignee = req.assigneeId() == null ? null : activeUser(req.assigneeId());
        permissions.requireAssign(actor, ticket, newAssignee);
        reassign(ticket, newAssignee, actor, clock.now());
        return ticket;
    }

    private void reassign(Ticket ticket, User newAssignee, User actor, Instant now) {
        User old = ticket.getAssignee();
        if (Objects.equals(old == null ? null : old.getId(), newAssignee == null ? null : newAssignee.getId())) {
            throw ApiException.conflict("Ticket #" + ticket.getId() + " is already "
                    + (newAssignee == null ? "unassigned." : "assigned to " + newAssignee.getFullName() + "."));
        }
        // A person is either the primary assignee or a collaborator, never both.
        if (newAssignee != null && ticket.hasCollaborator(newAssignee)) {
            ticket.getCollaborators().removeIf(c -> c.getUser().getId().equals(newAssignee.getId()));
            log(ticket, actor, EventType.COLLABORATOR_REMOVED, newAssignee.getFullName(), null, now);
        }
        ticket.setAssignee(newAssignee);
        ticket.touch(now);
        log(ticket, actor, EventType.REASSIGNED,
                old == null ? null : old.getFullName(),
                newAssignee == null ? null : newAssignee.getFullName(), now);
    }

    public Ticket addCollaborator(Long id, Long userId, User actor) {
        Ticket ticket = load(id);
        permissions.requireManageCollaborators(actor, ticket);
        requireNotArchived(ticket);
        User collaborator = activeUser(userId);
        if (ticket.isAssignedTo(collaborator)) {
            throw ApiException.conflict(collaborator.getFullName() + " is already the primary assignee.");
        }
        if (ticket.hasCollaborator(collaborator)) {
            throw ApiException.conflict(collaborator.getFullName() + " is already a collaborator.");
        }
        Instant now = clock.now();
        ticket.getCollaborators().add(new TicketCollaborator(ticket, collaborator, actor, now));
        ticket.touch(now);
        log(ticket, actor, EventType.COLLABORATOR_ADDED, null, collaborator.getFullName(), now);
        return ticket;
    }

    public Ticket removeCollaborator(Long id, Long userId, User actor) {
        Ticket ticket = load(id);
        permissions.requireManageCollaborators(actor, ticket);
        requireNotArchived(ticket);
        User collaborator = users.findById(userId)
                .orElseThrow(() -> ApiException.notFound("User #" + userId + " does not exist."));
        if (!ticket.getCollaborators().removeIf(c -> c.getUser().getId().equals(userId))) {
            throw ApiException.conflict(collaborator.getFullName() + " is not a collaborator on this ticket.");
        }
        Instant now = clock.now();
        ticket.touch(now);
        log(ticket, actor, EventType.COLLABORATOR_REMOVED, collaborator.getFullName(), null, now);
        return ticket;
    }

    // --- replies ----------------------------------------------------------------------------------

    public Reply addReply(Long id, ReplyRequest req, User actor) {
        Ticket ticket = load(id);
        permissions.requireWork(actor, ticket);
        requireNotArchived(ticket);
        AuthorKind kind = req.authorKind() == null ? AuthorKind.AGENT : req.authorKind();
        if (kind == AuthorKind.CUSTOMER && req.internal()) {
            throw ApiException.badRequest("A customer reply cannot be an internal note.");
        }
        if (kind == AuthorKind.CUSTOMER && req.thenStatus() != null) {
            throw ApiException.badRequest("A customer reply sets the status automatically; do not pass thenStatus.");
        }
        Instant now = clock.now();

        // Decide the automatic status change *before* saving anything, so a refused reopen
        // (closed too long ago) rejects the whole reply instead of half-applying it.
        TicketStatus autoTarget = kind == AuthorKind.CUSTOMER ? customerReplyTarget(ticket) : null;
        if (autoTarget != null) {
            lifecycle.require(ticket, autoTarget, actor, now);
        }
        if (req.thenStatus() != null) {
            lifecycle.require(ticket, req.thenStatus(), actor, now);
        }

        Reply reply = replies.save(new Reply(ticket, actor, kind, req.internal(), req.body().trim(), now));
        String label = kind == AuthorKind.CUSTOMER ? "customer reply"
                : req.internal() ? "internal note" : "reply to customer";
        events.save(new TicketEvent(ticket, actor, EventType.REPLY_ADDED, null, label, reply, now));
        ticket.touch(now);

        if (autoTarget != null) {
            transition(ticket, autoTarget, actor, now);
        } else if (req.thenStatus() != null) {
            transition(ticket, req.thenStatus(), actor, now);
        }
        return reply;
    }

    /**
     * The customer writing back means the ball is in our court again: Pending resumes the clock,
     * and a Resolved or Closed ticket reopens (closed ones only inside the reopen window).
     */
    private static TicketStatus customerReplyTarget(Ticket ticket) {
        return switch (ticket.getStatus()) {
            case PENDING, RESOLVED, CLOSED -> TicketStatus.OPEN;
            case NEW, OPEN -> null;
        };
    }

    // --- archive ----------------------------------------------------------------------------------

    public Ticket archive(Long id, User actor) {
        Ticket ticket = load(id);
        permissions.requireWork(actor, ticket);
        if (ticket.isArchived()) {
            throw ApiException.conflict("Ticket #" + id + " is already archived.");
        }
        Instant now = clock.now();
        ticket.setArchivedAt(now);
        ticket.touch(now);
        log(ticket, actor, EventType.ARCHIVED, null, null, now);
        return ticket;
    }

    public Ticket restore(Long id, User actor) {
        Ticket ticket = load(id);
        permissions.requireWork(actor, ticket);
        if (!ticket.isArchived()) {
            throw ApiException.conflict("Ticket #" + id + " is not archived.");
        }
        Instant now = clock.now();
        ticket.setArchivedAt(null);
        ticket.touch(now);
        log(ticket, actor, EventType.RESTORED, null, null, now);
        return ticket;
    }

    // --- helpers ----------------------------------------------------------------------------------

    Ticket load(Long id) {
        return tickets.findDetailed(id)
                .orElseThrow(() -> ApiException.notFound("Ticket #" + id + " does not exist."));
    }

    private User activeUser(Long userId) {
        return users.findById(userId)
                .filter(User::isActive)
                .orElseThrow(() -> ApiException.badRequest("User #" + userId + " does not exist or is inactive."));
    }

    private static void requireNotArchived(Ticket ticket) {
        if (ticket.isArchived()) {
            throw ApiException.conflict("Ticket #" + ticket.getId() + " is archived. Restore it first.");
        }
    }

    private void log(Ticket ticket, User actor, EventType type, String oldValue, String newValue, Instant now) {
        events.save(new TicketEvent(ticket, actor, type, oldValue, newValue, null, now));
    }

    private void logEdit(Ticket ticket, User actor, String field, String oldValue, String newValue, Instant now) {
        log(ticket, actor, EventType.EDITED, field + ": " + oldValue, field + ": " + newValue, now);
    }

    private static String preview(String text) {
        return text.length() <= 120 ? text : text.substring(0, 117) + "...";
    }
}
