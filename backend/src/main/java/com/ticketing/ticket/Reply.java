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
 * A message on a ticket. Append-only: no setters, {@code @Immutable} so Hibernate never issues
 * an UPDATE, and a database trigger rejects UPDATE/DELETE from anywhere else.
 */
@Entity
@Immutable
@Table(name = "replies")
public class Reply {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ticket_id", nullable = false)
    private Ticket ticket;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "author_id", nullable = false)
    private User author;

    @Enumerated(EnumType.STRING)
    @Column(name = "author_kind", nullable = false)
    private AuthorKind authorKind;

    @Column(nullable = false)
    private boolean internal;

    @Column(nullable = false, columnDefinition = "text")
    private String body;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Reply() {}

    public Reply(Ticket ticket, User author, AuthorKind authorKind, boolean internal, String body, Instant createdAt) {
        this.ticket = ticket;
        this.author = author;
        this.authorKind = authorKind;
        this.internal = internal;
        this.body = body;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public Ticket getTicket() { return ticket; }
    public User getAuthor() { return author; }
    public AuthorKind getAuthorKind() { return authorKind; }
    public boolean isInternal() { return internal; }
    public String getBody() { return body; }
    public Instant getCreatedAt() { return createdAt; }
}
