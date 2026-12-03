package com.ticketing.ticket;

import com.ticketing.user.User;
import jakarta.persistence.CascadeType;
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
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

@Entity
@Table(name = "tickets")
public class Ticket {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String subject;

    @Column(nullable = false, columnDefinition = "text")
    private String description;

    @Column(name = "requester_name", nullable = false)
    private String requesterName;

    @Column(name = "requester_email", nullable = false)
    private String requesterEmail;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Priority priority;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Category category;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TicketStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assignee_id")
    private User assignee;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by_id", nullable = false)
    private User createdBy;

    @OneToMany(mappedBy = "ticket", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<TicketCollaborator> collaborators = new LinkedHashSet<>();

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "archived_at")
    private Instant archivedAt;

    // --- SLA clock -------------------------------------------------------------------------
    // Accumulated "time spent waiting on us" is slaElapsedSeconds plus, if the clock is running,
    // (now - slaRunningSince). slaDueAt is derived from those and only set while running.

    @Column(name = "sla_cycle", nullable = false)
    private int slaCycle = 1;

    @Column(name = "sla_target_minutes", nullable = false)
    private int slaTargetMinutes;

    @Column(name = "sla_elapsed_seconds", nullable = false)
    private long slaElapsedSeconds;

    @Column(name = "sla_running_since")
    private Instant slaRunningSince;

    @Column(name = "sla_due_at")
    private Instant slaDueAt;

    @Version
    private long version;

    protected Ticket() {}

    public Ticket(String subject, String description, String requesterName, String requesterEmail,
                  Priority priority, Category category, User createdBy, int slaTargetMinutes, Instant now) {
        this.subject = subject;
        this.description = description;
        this.requesterName = requesterName;
        this.requesterEmail = requesterEmail;
        this.priority = priority;
        this.category = category;
        this.createdBy = createdBy;
        this.status = TicketStatus.NEW;
        this.slaTargetMinutes = slaTargetMinutes;
        this.createdAt = now;
        this.updatedAt = now;
        startClock(now);
    }

    // --- SLA clock operations ---------------------------------------------------------------

    void startClock(Instant now) {
        if (slaRunningSince != null) {
            return;
        }
        slaRunningSince = now;
        slaDueAt = now.plusSeconds(targetSeconds() - slaElapsedSeconds);
    }

    void pauseClock(Instant now) {
        if (slaRunningSince == null) {
            return;
        }
        slaElapsedSeconds += Math.max(0, Duration.between(slaRunningSince, now).getSeconds());
        slaRunningSince = null;
        slaDueAt = null;
    }

    /** A reopened ticket gets a fresh response target and a new alert cycle. */
    void restartClockForNewCycle(Instant now) {
        pauseClock(now);
        slaCycle++;
        slaElapsedSeconds = 0;
        startClock(now);
    }

    void changeSlaTarget(int targetMinutes) {
        this.slaTargetMinutes = targetMinutes;
        if (slaRunningSince != null) {
            slaDueAt = slaRunningSince.plusSeconds(targetSeconds() - slaElapsedSeconds);
        }
    }

    public boolean isClockRunning() {
        return slaRunningSince != null;
    }

    /** Seconds left before the target is missed. Negative once breached. Frozen while paused. */
    public long slaRemainingSeconds(Instant now) {
        if (slaRunningSince != null) {
            return Duration.between(now, slaDueAt).getSeconds();
        }
        return targetSeconds() - slaElapsedSeconds;
    }

    private long targetSeconds() {
        return slaTargetMinutes * 60L;
    }

    // --- state changes used by TicketService ------------------------------------------------

    void setStatus(TicketStatus status) { this.status = status; }
    void setAssignee(User assignee) { this.assignee = assignee; }
    void setSubject(String subject) { this.subject = subject; }
    void setDescription(String description) { this.description = description; }
    void setRequesterName(String requesterName) { this.requesterName = requesterName; }
    void setRequesterEmail(String requesterEmail) { this.requesterEmail = requesterEmail; }
    void setPriority(Priority priority) { this.priority = priority; }
    void setCategory(Category category) { this.category = category; }
    void setResolvedAt(Instant resolvedAt) { this.resolvedAt = resolvedAt; }
    void setClosedAt(Instant closedAt) { this.closedAt = closedAt; }
    void setArchivedAt(Instant archivedAt) { this.archivedAt = archivedAt; }
    void touch(Instant now) { this.updatedAt = now; }

    public boolean isArchived() {
        return archivedAt != null;
    }

    public boolean isAssignedTo(User user) {
        return assignee != null && Objects.equals(assignee.getId(), user.getId());
    }

    public boolean hasCollaborator(User user) {
        return collaborators.stream().anyMatch(c -> Objects.equals(c.getUser().getId(), user.getId()));
    }

    // --- getters ------------------------------------------------------------------------------

    public Long getId() { return id; }
    public String getSubject() { return subject; }
    public String getDescription() { return description; }
    public String getRequesterName() { return requesterName; }
    public String getRequesterEmail() { return requesterEmail; }
    public Priority getPriority() { return priority; }
    public Category getCategory() { return category; }
    public TicketStatus getStatus() { return status; }
    public User getAssignee() { return assignee; }
    public User getCreatedBy() { return createdBy; }
    public Set<TicketCollaborator> getCollaborators() { return collaborators; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getResolvedAt() { return resolvedAt; }
    public Instant getClosedAt() { return closedAt; }
    public Instant getArchivedAt() { return archivedAt; }
    public int getSlaCycle() { return slaCycle; }
    public int getSlaTargetMinutes() { return slaTargetMinutes; }
    public Instant getSlaDueAt() { return slaDueAt; }
    public long getVersion() { return version; }
}
