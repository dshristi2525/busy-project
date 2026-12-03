package com.ticketing.ticket;

import com.ticketing.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.Immutable;

/**
 * One line of a ticket's timeline. Append-only, same guarantees as {@link Reply}.
 * old/new values are display snapshots (e.g. the assignee's name at the time), so history keeps
 * reading correctly even if a user is later renamed.
 */
@Entity
@Immutable
@Table(name = "ticket_events")
public class TicketEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ticket_id", nullable = false)
    private Ticket ticket;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "actor_id", nullable = false)
    private User actor;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EventType type;

    @Column(name = "old_value")
    private String oldValue;

    @Column(name = "new_value")
    private String newValue;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reply_id")
    private Reply reply;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected TicketEvent() {}

    public TicketEvent(Ticket ticket, User actor, EventType type, String oldValue, String newValue,
                       Reply reply, Instant createdAt) {
        this.ticket = ticket;
        this.actor = actor;
        this.type = type;
        this.oldValue = truncate(oldValue);
        this.newValue = truncate(newValue);
        this.reply = reply;
        this.createdAt = createdAt;
    }

    private static String truncate(String value) {
        return value == null || value.length() <= 500 ? value : value.substring(0, 497) + "...";
    }

    public Long getId() { return id; }
    public Ticket getTicket() { return ticket; }
    public User getActor() { return actor; }
    public EventType getType() { return type; }
    public String getOldValue() { return oldValue; }
    public String getNewValue() { return newValue; }
    public Reply getReply() { return reply; }
    public Instant getCreatedAt() { return createdAt; }
}
