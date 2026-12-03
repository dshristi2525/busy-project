package com.ticketing.ticket;

import com.ticketing.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/**
 * "I've seen this alert" for one ticket in one SLA cycle. Reopening a ticket starts a new cycle,
 * and the old acknowledgement no longer matches, so the alert comes back if it breaches again.
 */
@Entity
@Table(name = "sla_acknowledgements")
public class SlaAcknowledgement {

    @Embeddable
    public static class Key implements Serializable {
        @Column(name = "ticket_id")
        private Long ticketId;

        @Column(name = "sla_cycle")
        private int slaCycle;

        protected Key() {}

        public Key(Long ticketId, int slaCycle) {
            this.ticketId = ticketId;
            this.slaCycle = slaCycle;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(ticketId, k.ticketId) && slaCycle == k.slaCycle;
        }

        @Override
        public int hashCode() {
            return Objects.hash(ticketId, slaCycle);
        }
    }

    @EmbeddedId
    private Key id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "acknowledged_by_id", nullable = false)
    private User acknowledgedBy;

    @Column(name = "acknowledged_at", nullable = false)
    private Instant acknowledgedAt;

    protected SlaAcknowledgement() {}

    public SlaAcknowledgement(Ticket ticket, User acknowledgedBy, Instant acknowledgedAt) {
        this.id = new Key(ticket.getId(), ticket.getSlaCycle());
        this.acknowledgedBy = acknowledgedBy;
        this.acknowledgedAt = acknowledgedAt;
    }

    public User getAcknowledgedBy() { return acknowledgedBy; }
    public Instant getAcknowledgedAt() { return acknowledgedAt; }
}
