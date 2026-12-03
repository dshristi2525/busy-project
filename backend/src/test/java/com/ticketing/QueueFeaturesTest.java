package com.ticketing;

import static com.ticketing.ticket.TicketStatus.OPEN;
import static com.ticketing.ticket.TicketStatus.RESOLVED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ticketing.alert.AlertService;
import com.ticketing.common.PageResponse;
import com.ticketing.ticket.BulkTicketService;
import com.ticketing.ticket.Category;
import com.ticketing.ticket.EventType;
import com.ticketing.ticket.Priority;
import com.ticketing.ticket.Ticket;
import com.ticketing.ticket.TicketDtos.BulkResult;
import com.ticketing.ticket.TicketDtos.CreateTicketRequest;
import com.ticketing.ticket.TicketDtos.TicketListItem;
import com.ticketing.ticket.TicketDtos.TimelineEntry;
import com.ticketing.ticket.TicketQueryService;
import com.ticketing.ticket.TicketSearch;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class QueueFeaturesTest extends IntegrationTest {

    @Autowired BulkTicketService bulk;
    @Autowired AlertService alerts;
    @Autowired TicketQueryService queries;
    @Autowired JdbcTemplate jdbc;

    // --- bulk ---------------------------------------------------------------------------------

    @Test
    void bulkCloseReportsEachTicketSeparately() {
        Ticket resolved = ticket(Priority.LOW, alice, alice);
        ticketService.changeStatus(resolved.getId(), OPEN, alice);
        ticketService.changeStatus(resolved.getId(), RESOLVED, alice);
        Ticket stillOpen = ticket(Priority.LOW, alice, alice);
        ticketService.changeStatus(stillOpen.getId(), OPEN, alice);

        BulkResult result = bulk.close(List.of(resolved.getId(), stillOpen.getId(), 999_999L), supervisor);

        assertThat(result.succeeded()).isEqualTo(1);
        assertThat(result.refused()).isEqualTo(2);
        assertThat(result.results().get(0).success()).isTrue();
        assertThat(result.results().get(1).message()).contains("Only resolved tickets can be closed");
        assertThat(result.results().get(2).message()).contains("does not exist");
    }

    @Test
    void bulkReassignByAnAgentIsRefusedPerTicket() {
        Ticket mine = ticket(Priority.LOW, alice, alice);
        Ticket unassigned = ticket(Priority.LOW, supervisor, null);
        BulkResult result = bulk.reassign(List.of(mine.getId(), unassigned.getId()), bob.getId(), alice);
        assertThat(result.succeeded()).isZero();
        assertThat(result.results()).allSatisfy(r -> assertThat(r.success()).isFalse());
    }

    // --- search -----------------------------------------------------------------------------

    @Test
    void searchFiltersSortsAndPagesOnTheServer() {
        for (int i = 0; i < 7; i++) {
            ticketService.create(new CreateTicketRequest("Invoice question " + i, "billing detail",
                    "C", "c@example.com", i % 2 == 0 ? Priority.URGENT : Priority.LOW, Category.BILLING, null),
                    supervisor);
        }
        ticketService.create(new CreateTicketRequest("Crash on save", "stack trace mentions INVOICE module",
                "C", "c@example.com", Priority.MEDIUM, Category.BUG, null), supervisor);

        TicketSearch.Filter filter = new TicketSearch.Filter("invoice", Set.of(), Set.of(), Set.of(),
                null, false, TicketSearch.Scope.ALL, false, false, clock.now(),
                TicketSearch.SortField.PRIORITY, false);
        PageResponse<TicketListItem> page = queries.list(filter, supervisor, 0, 5);
        assertThat(page.total()).isEqualTo(8); // matches subject or description, case-insensitive
        assertThat(page.items()).hasSize(5);
        assertThat(page.totalPages()).isEqualTo(2);
        assertThat(page.items().get(0).priority()).isEqualTo(Priority.URGENT);

        TicketSearch.Filter bugsOnly = new TicketSearch.Filter("invoice", Set.of(), Set.of(), Set.of(Category.BUG),
                null, false, TicketSearch.Scope.ALL, false, false, clock.now(),
                TicketSearch.SortField.CREATED, true);
        assertThat(queries.list(bugsOnly, supervisor, 0, 25).total()).isEqualTo(1);
    }

    @Test
    void archivedTicketsLeaveTheDefaultQueueButKeepHistory() {
        Ticket t = ticket(Priority.LOW, alice, alice);
        ticketService.archive(t.getId(), alice);
        TicketSearch.Filter active = new TicketSearch.Filter(null, Set.of(), Set.of(), Set.of(), null, false,
                TicketSearch.Scope.ALL, false, false, clock.now(), TicketSearch.SortField.CREATED, false);
        assertThat(queries.list(active, supervisor, 0, 25).total()).isZero();
        ticketService.restore(t.getId(), alice);
        assertThat(queries.list(active, supervisor, 0, 25).total()).isEqualTo(1);
        assertThat(queries.timeline(t.getId(), alice)).extracting(TimelineEntry::type)
                .contains(EventType.CREATED, EventType.ARCHIVED, EventType.RESTORED);
    }

    // --- alerts -----------------------------------------------------------------------------

    @Test
    void alertAppearsCanBeAcknowledgedAndReturnsAfterReopenAndNewBreach() {
        Ticket t = ticket(Priority.URGENT, alice, alice); // 1h target, 30 min warning
        assertThat(alerts.count(alice)).isZero();

        advance(35, ChronoUnit.MINUTES); // inside warning window
        assertThat(alerts.count(alice)).isEqualTo(1);
        advance(30, ChronoUnit.MINUTES); // breached
        assertThat(alerts.list(alice).get(0).ticket().sla().breached()).isTrue();

        assertThatThrownBy(() -> alerts.acknowledge(t.getId(), bob)).hasMessageContaining("Only the primary assignee");
        alerts.acknowledge(t.getId(), alice);
        assertThat(alerts.count(alice)).isZero();

        ticketService.changeStatus(t.getId(), OPEN, alice);
        ticketService.changeStatus(t.getId(), RESOLVED, alice);
        ticketService.changeStatus(t.getId(), OPEN, alice); // reopened: new cycle
        assertThat(alerts.count(alice)).isZero();           // fresh target, not breached yet
        advance(2, ChronoUnit.HOURS);
        assertThat(alerts.count(alice)).isEqualTo(1);       // breached again -> alert is back
    }

    @Test
    void pendingTicketsDoNotAlert() {
        Ticket t = ticket(Priority.URGENT, alice, alice);
        ticketService.changeStatus(t.getId(), OPEN, alice);
        ticketService.changeStatus(t.getId(), com.ticketing.ticket.TicketStatus.PENDING, alice);
        advance(5, ChronoUnit.HOURS);
        assertThat(alerts.count(supervisor)).isZero();
    }

    // --- history ----------------------------------------------------------------------------

    @Test
    void timelineRecordsStatusChangesReassignmentsAndReplies() {
        Ticket t = ticket(Priority.LOW, supervisor, alice);
        ticketService.changeStatus(t.getId(), OPEN, alice);
        ticketService.addReply(t.getId(), new com.ticketing.ticket.TicketDtos.ReplyRequest(
                "internal", true, null, null), alice);
        ticketService.assign(t.getId(), new com.ticketing.ticket.TicketDtos.AssignRequest(bob.getId()), supervisor);

        List<TimelineEntry> timeline = queries.timeline(t.getId(), supervisor);
        assertThat(timeline).extracting(TimelineEntry::type).containsExactly(
                EventType.CREATED, EventType.REASSIGNED, EventType.STATUS_CHANGED,
                EventType.REPLY_ADDED, EventType.REASSIGNED);
        TimelineEntry statusChange = timeline.get(2);
        assertThat(statusChange.oldValue()).isEqualTo("NEW");
        assertThat(statusChange.newValue()).isEqualTo("OPEN");
        assertThat(statusChange.actor().fullName()).isEqualTo("Alice Agent");
        assertThat(timeline.get(4).oldValue()).isEqualTo("Alice Agent");
        assertThat(timeline.get(4).newValue()).isEqualTo("Bob Agent");
    }

    @Test
    void databaseRefusesToRewriteHistoryEvenWithDirectSql() {
        Ticket t = ticket(Priority.LOW, alice, alice);
        ticketService.addReply(t.getId(), new com.ticketing.ticket.TicketDtos.ReplyRequest(
                "hello", false, null, null), alice);

        assertThatThrownBy(() -> jdbc.update("update ticket_events set new_value = 'tampered'"))
                .rootCause().hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("delete from ticket_events"))
                .rootCause().hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("update replies set body = 'tampered'"))
                .rootCause().hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.execute("truncate replies cascade"))
                .rootCause().hasMessageContaining("append-only");
    }

    @Test
    void closingRequiresResolvedEvenInBulk() {
        Ticket t = ticket(Priority.LOW, alice, alice);
        BulkResult r = bulk.close(List.of(t.getId()), supervisor);
        assertThat(r.results().get(0).success()).isFalse();
        assertThat(r.results().get(0).message()).contains("has to be opened");
    }
}
