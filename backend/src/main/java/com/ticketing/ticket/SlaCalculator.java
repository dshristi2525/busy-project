package com.ticketing.ticket;

import com.ticketing.config.AppProperties;
import com.ticketing.ticket.TicketDtos.ClockState;
import com.ticketing.ticket.TicketDtos.SlaView;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** Turns a ticket's stored clock fields into what the UI and alerts need to know. */
@Component
public class SlaCalculator {

    private final AppProperties.Sla sla;

    public SlaCalculator(AppProperties props) {
        this.sla = props.sla();
    }

    public int targetMinutesFor(Priority priority) {
        return sla.targetMinutesFor(priority);
    }

    public SlaView view(Ticket ticket, Instant now) {
        long remaining = ticket.slaRemainingSeconds(now);
        ClockState state = ticket.isClockRunning() ? ClockState.RUNNING
                : ticket.getStatus() == TicketStatus.PENDING ? ClockState.PAUSED
                : ClockState.STOPPED;
        boolean breached = remaining < 0;
        // "At risk" only makes sense for a clock that is still ticking towards its target.
        boolean atRisk = state == ClockState.RUNNING && !breached
                && remaining <= sla.warningWindow().getSeconds();
        return new SlaView(state, ticket.getSlaTargetMinutes(), ticket.getSlaDueAt(), remaining,
                breached, atRisk, ticket.getSlaCycle());
    }

    /** Whether the ticket belongs in the alerts area (before considering acknowledgements). */
    public boolean isAlerting(Ticket ticket, Instant now) {
        return !ticket.isArchived() && ticket.isClockRunning()
                && !ticket.getSlaDueAt().isAfter(alertThreshold(now));
    }

    /** Any running ticket due at or before this instant is breaching or about to. */
    public Instant alertThreshold(Instant now) {
        return now.plus(sla.warningWindow());
    }
}
