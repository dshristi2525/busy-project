package com.ticketing.ticket;

import com.ticketing.common.ApiException;
import com.ticketing.ticket.TicketDtos.AssignRequest;
import com.ticketing.ticket.TicketDtos.BulkItemResult;
import com.ticketing.ticket.TicketDtos.BulkResult;
import com.ticketing.user.User;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;

/**
 * Applies one action to many tickets and reports the outcome per ticket.
 *
 * <p>Deliberately <b>not</b> {@code @Transactional}: each ticket goes through the normal
 * {@link TicketService} method, which opens and commits its own transaction. One ineligible
 * ticket is refused with its own reason; it never rolls back the others. The same permission and
 * lifecycle checks run as for single-ticket actions, so bulk is not a way around any rule.
 */
@Service
public class BulkTicketService {

    private static final Logger log = LoggerFactory.getLogger(BulkTicketService.class);

    private final TicketService tickets;

    public BulkTicketService(TicketService tickets) {
        this.tickets = tickets;
    }

    public BulkResult reassign(List<Long> ticketIds, Long assigneeId, User actor) {
        return forEach(ticketIds, id -> tickets.assign(id, new AssignRequest(assigneeId), actor), "Reassigned");
    }

    public BulkResult close(List<Long> ticketIds, User actor) {
        return forEach(ticketIds, id -> tickets.changeStatus(id, TicketStatus.CLOSED, actor), "Closed");
    }

    private BulkResult forEach(List<Long> ticketIds, Consumer<Long> action, String successMessage) {
        List<BulkItemResult> results = new ArrayList<>();
        for (Long id : new LinkedHashSet<>(ticketIds)) { // ignore accidental duplicate ids
            try {
                action.accept(id);
                results.add(new BulkItemResult(id, true, successMessage));
            } catch (ApiException e) {
                results.add(new BulkItemResult(id, false, e.getMessage()));
            } catch (ObjectOptimisticLockingFailureException e) {
                results.add(new BulkItemResult(id, false, "Someone else changed this ticket at the same time. Try again."));
            } catch (RuntimeException e) {
                log.error("Bulk action failed unexpectedly for ticket {}", id, e);
                results.add(new BulkItemResult(id, false, "Unexpected error; this ticket was not changed."));
            }
        }
        int ok = (int) results.stream().filter(BulkItemResult::success).count();
        return new BulkResult(results.size(), ok, results.size() - ok, results);
    }
}
