package com.ticketing;

import static com.ticketing.ticket.TicketStatus.CLOSED;
import static com.ticketing.ticket.TicketStatus.OPEN;
import static com.ticketing.ticket.TicketStatus.PENDING;
import static com.ticketing.ticket.TicketStatus.RESOLVED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ticketing.common.ApiException;
import com.ticketing.ticket.AuthorKind;
import com.ticketing.ticket.Priority;
import com.ticketing.ticket.Ticket;
import com.ticketing.ticket.TicketDtos.ReplyRequest;
import com.ticketing.ticket.TicketDtos.UpdateTicketRequest;
import com.ticketing.ticket.TicketRepository;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

class LifecycleAndSlaTest extends IntegrationTest {

    @Autowired TicketRepository tickets;

    private Ticket reload(Ticket t) {
        return tickets.findById(t.getId()).orElseThrow();
    }

    @Test
    void happyPathThroughEveryStatus() {
        Ticket t = ticket(Priority.HIGH, alice, alice);
        ticketService.changeStatus(t.getId(), OPEN, alice);
        ticketService.changeStatus(t.getId(), PENDING, alice);
        ticketService.changeStatus(t.getId(), OPEN, alice);
        ticketService.changeStatus(t.getId(), RESOLVED, alice);
        ticketService.changeStatus(t.getId(), CLOSED, supervisor);
        assertThat(reload(t).getStatus()).isEqualTo(CLOSED);
    }

    @Test
    void illegalMoveIsRejectedWithAReason() {
        Ticket t = ticket(Priority.HIGH, alice, alice);
        assertThatThrownBy(() -> ticketService.changeStatus(t.getId(), RESOLVED, alice))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getMessage()).contains("has to be opened").contains("Allowed next: Open");
                });
        ticketService.changeStatus(t.getId(), OPEN, alice);
        assertThatThrownBy(() -> ticketService.changeStatus(t.getId(), CLOSED, supervisor))
                .hasMessageContaining("Only resolved tickets can be closed");
    }

    @Test
    void onlySupervisorsCanClose() {
        Ticket t = ticket(Priority.LOW, alice, alice);
        ticketService.changeStatus(t.getId(), OPEN, alice);
        ticketService.changeStatus(t.getId(), RESOLVED, alice);
        assertThatThrownBy(() -> ticketService.changeStatus(t.getId(), CLOSED, alice))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.status()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void closedTicketCanOnlyBeReopenedInsideTheWindow() {
        Ticket t = ticket(Priority.LOW, alice, alice);
        ticketService.changeStatus(t.getId(), OPEN, alice);
        ticketService.changeStatus(t.getId(), RESOLVED, alice);
        ticketService.changeStatus(t.getId(), CLOSED, supervisor);

        advance(6, ChronoUnit.DAYS);
        ticketService.changeStatus(t.getId(), OPEN, alice); // inside 7-day window: fine
        ticketService.changeStatus(t.getId(), RESOLVED, alice);
        ticketService.changeStatus(t.getId(), CLOSED, supervisor);

        advance(8, ChronoUnit.DAYS);
        assertThatThrownBy(() -> ticketService.changeStatus(t.getId(), OPEN, alice))
                .hasMessageContaining("can only be reopened within 7 days");
        assertThat(reload(t).getStatus()).isEqualTo(CLOSED);
    }

    @Test
    void pendingPausesTheClockAndOpenResumesIt() {
        Ticket t = ticket(Priority.HIGH, alice, alice); // 4h target
        ticketService.changeStatus(t.getId(), OPEN, alice);
        advance(1, ChronoUnit.HOURS);
        ticketService.changeStatus(t.getId(), PENDING, alice);

        advance(3, ChronoUnit.DAYS); // customer takes three days; must not count against us
        Ticket paused = reload(t);
        assertThat(paused.isClockRunning()).isFalse();
        assertThat(paused.getSlaDueAt()).isNull();
        assertThat(paused.slaRemainingSeconds(clock.now())).isEqualTo(3 * 3600);

        // Customer writes back: ticket returns to Open automatically and the clock resumes.
        ticketService.addReply(t.getId(), new ReplyRequest("Still broken", false, AuthorKind.CUSTOMER, null), alice);
        Ticket resumed = reload(t);
        assertThat(resumed.getStatus()).isEqualTo(OPEN);
        assertThat(resumed.getSlaDueAt()).isEqualTo(clock.now().plus(3, ChronoUnit.HOURS));
    }

    @Test
    void customerReplyOnAClosedTicketOutsideTheWindowIsRefusedAndNothingIsSaved() {
        Ticket t = ticket(Priority.LOW, alice, alice);
        ticketService.changeStatus(t.getId(), OPEN, alice);
        ticketService.changeStatus(t.getId(), RESOLVED, alice);
        ticketService.changeStatus(t.getId(), CLOSED, supervisor);
        advance(10, ChronoUnit.DAYS);
        assertThatThrownBy(() -> ticketService.addReply(t.getId(),
                new ReplyRequest("Hello?", false, AuthorKind.CUSTOMER, null), alice))
                .hasMessageContaining("Create a new ticket");
        assertThat(reload(t).getStatus()).isEqualTo(CLOSED);
    }

    @Test
    void reopeningStartsANewSlaCycleWithAFreshTarget() {
        Ticket t = ticket(Priority.URGENT, alice, alice); // 1h target
        ticketService.changeStatus(t.getId(), OPEN, alice);
        advance(2, ChronoUnit.HOURS); // breached
        ticketService.changeStatus(t.getId(), RESOLVED, alice);
        advance(1, ChronoUnit.DAYS);
        ticketService.changeStatus(t.getId(), OPEN, alice);

        Ticket reopened = reload(t);
        assertThat(reopened.getSlaCycle()).isEqualTo(2);
        assertThat(reopened.getSlaDueAt()).isEqualTo(clock.now().plus(1, ChronoUnit.HOURS));
    }

    @Test
    void raisingPriorityTightensTheTargetButKeepsTimeAlreadySpent() {
        Ticket t = ticket(Priority.LOW, alice, alice); // 24h
        advance(30, ChronoUnit.MINUTES);
        ticketService.update(t.getId(), new UpdateTicketRequest(null, null, null, null, Priority.URGENT, null), alice);
        // 60 min target, 30 already used -> due 30 min from now
        assertThat(reload(t).getSlaDueAt()).isEqualTo(clock.now().plus(30, ChronoUnit.MINUTES));
    }
}
