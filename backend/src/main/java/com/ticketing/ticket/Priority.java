package com.ticketing.ticket;

/** Declared lowest to highest; {@link #rank()} is used for "sort by priority". */
public enum Priority {
    LOW, MEDIUM, HIGH, URGENT;

    public int rank() {
        return ordinal();
    }
}
