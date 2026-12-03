package com.ticketing.ticket;

public enum AuthorKind {
    /** Written by one of our agents or supervisors. */
    AGENT,
    /** The customer's words, logged into the ticket by an agent (no inbound email integration yet). */
    CUSTOMER
}
