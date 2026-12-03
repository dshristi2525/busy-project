package com.ticketing.user;

public enum Role {
    /** Sees the whole queue, reassigns anything, closes tickets. */
    SUPERVISOR,
    /** Acts only on tickets they are assigned to or collaborate on; can claim unassigned ones. */
    AGENT
}
