package com.ticketing.ticket;

import com.ticketing.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/** Join row of the tickets ⇄ users many-to-many for collaborators. */
@Entity
@Table(name = "ticket_collaborators")
public class TicketCollaborator {

    @Embeddable
    public static class Key implements Serializable {
        @Column(name = "ticket_id")
        private Long ticketId;

        @Column(name = "user_id")
        private Long userId;

        protected Key() {}

        Key(Long ticketId, Long userId) {
            this.ticketId = ticketId;
            this.userId = userId;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(ticketId, k.ticketId) && Objects.equals(userId, k.userId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(ticketId, userId);
        }
    }

    @EmbeddedId
    private Key id;

    @MapsId("ticketId")
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ticket_id")
    private Ticket ticket;

    @MapsId("userId")
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "added_by_id", nullable = false)
    private User addedBy;

    @Column(name = "added_at", nullable = false)
    private Instant addedAt;

    protected TicketCollaborator() {}

    TicketCollaborator(Ticket ticket, User user, User addedBy, Instant addedAt) {
        this.id = new Key(ticket.getId(), user.getId());
        this.ticket = ticket;
        this.user = user;
        this.addedBy = addedBy;
        this.addedAt = addedAt;
    }

    public Ticket getTicket() { return ticket; }
    public User getUser() { return user; }
    public User getAddedBy() { return addedBy; }
    public Instant getAddedAt() { return addedAt; }
}
