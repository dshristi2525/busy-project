package com.ticketing.ticket;

import static com.ticketing.ticket.TicketStatus.CLOSED;
import static com.ticketing.ticket.TicketStatus.NEW;
import static com.ticketing.ticket.TicketStatus.OPEN;
import static com.ticketing.ticket.TicketStatus.PENDING;
import static com.ticketing.ticket.TicketStatus.RESOLVED;

import com.ticketing.common.ApiException;
import com.ticketing.config.AppProperties;
import com.ticketing.user.User;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * The status machine: New → Open → Pending → Resolved → Closed, plus the loops back to Open.
 *
 * <pre>
 *   NEW      → OPEN                 (someone has picked it up)
 *   OPEN     → PENDING | RESOLVED   (Pending = waiting on the customer; clock pauses)
 *   PENDING  → OPEN | RESOLVED      (customer replied, or confirmed it's fixed)
 *   RESOLVED → OPEN | CLOSED        (reopen = new SLA cycle; closing is supervisor-only)
 *   CLOSED   → OPEN                 (only within the reopen window after closing)
 * </pre>
 *
 * Every refusal comes back with a sentence that says why, which the UI shows as-is and the
 * bulk endpoints report per ticket.
 */
@Component
public class TicketLifecycle {

    private static final Map<TicketStatus, Set<TicketStatus>> ALLOWED = Map.of(
            NEW, EnumSet.of(OPEN),
            OPEN, EnumSet.of(PENDING, RESOLVED),
            PENDING, EnumSet.of(OPEN, RESOLVED),
            RESOLVED, EnumSet.of(OPEN, CLOSED),
            CLOSED, EnumSet.of(OPEN));

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm 'UTC'")
            .withZone(ZoneOffset.UTC);

    /** Why a transition was refused, and which HTTP status describes it best. */
    public record Refusal(HttpStatus status, String reason) {
        public ApiException toException() {
            return new ApiException(status, reason);
        }
    }

    private final Duration reopenWindow;

    public TicketLifecycle(AppProperties props) {
        this.reopenWindow = props.lifecycle().reopenWindow();
    }

    /** Empty if the move is allowed, otherwise the reason it is not. */
    public Optional<Refusal> check(Ticket ticket, TicketStatus target, User actor, Instant now) {
        TicketStatus from = ticket.getStatus();
        if (ticket.isArchived()) {
            return conflict("Ticket #%d is archived. Restore it before changing its status.", ticket.getId());
        }
        if (from == target) {
            return conflict("Ticket #%d is already %s.", ticket.getId(), label(target));
        }
        if (!ALLOWED.get(from).contains(target)) {
            return conflict("%s Allowed next: %s.", explainIllegal(from, target), allowedList(from));
        }
        if (target == CLOSED && !actor.isSupervisor()) {
            return Optional.of(new Refusal(HttpStatus.FORBIDDEN, "Only supervisors can close tickets."));
        }
        if (from == CLOSED) {
            Instant deadline = ticket.getClosedAt().plus(reopenWindow);
            if (now.isAfter(deadline)) {
                return conflict("Ticket #%d was closed on %s. Closed tickets can only be reopened within %d days "
                                + "of closing, and that window ended on %s. Create a new ticket instead.",
                        ticket.getId(), DATE.format(ticket.getClosedAt()), reopenWindow.toDays(),
                        DATE.format(deadline));
            }
        }
        return Optional.empty();
    }

    public void require(Ticket ticket, TicketStatus target, User actor, Instant now) {
        check(ticket, target, actor, now).ifPresent(r -> {
            throw r.toException();
        });
    }

    /** Statuses reachable from the ticket's current status by the state machine alone. */
    public Set<TicketStatus> nextStatuses(TicketStatus from) {
        return ALLOWED.get(from);
    }

    private static String explainIllegal(TicketStatus from, TicketStatus to) {
        if (from == NEW) {
            return "A new ticket has to be opened (picked up) before it can become " + label(to) + ".";
        }
        if (to == CLOSED) {
            return "Only resolved tickets can be closed, and this ticket is " + label(from) + ". Resolve it first.";
        }
        if (to == NEW) {
            return "A ticket cannot go back to New once work has started.";
        }
        if (to == PENDING) {
            return "Only open tickets can be put on Pending (waiting on the customer); this one is "
                    + label(from) + ".";
        }
        return "A " + label(from) + " ticket cannot move to " + label(to) + ".";
    }

    private static String allowedList(TicketStatus from) {
        return ALLOWED.get(from).stream().map(TicketLifecycle::label).collect(Collectors.joining(", "));
    }

    static String label(TicketStatus status) {
        String name = status.name();
        return name.charAt(0) + name.substring(1).toLowerCase();
    }

    private static Optional<Refusal> conflict(String format, Object... args) {
        return Optional.of(new Refusal(HttpStatus.CONFLICT, String.format(format, args)));
    }
}
