package com.ticketing.ticket;

public enum TicketStatus {
    NEW, OPEN, PENDING, RESOLVED, CLOSED;

    /** The SLA clock runs only while the ticket is waiting on us, not on the customer. */
    public boolean clockRuns() {
        return this == NEW || this == OPEN;
    }
}
