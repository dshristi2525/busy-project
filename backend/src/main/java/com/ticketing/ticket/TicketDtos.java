package com.ticketing.ticket;

import com.ticketing.user.UserSummary;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

/** Request and response shapes for the ticket API. Entities never leave the service layer. */
public final class TicketDtos {

    private TicketDtos() {}

    // --- requests -----------------------------------------------------------------------------

    public record CreateTicketRequest(
            @NotBlank @Size(max = 200) String subject,
            @NotBlank @Size(max = 20000) String description,
            @NotBlank @Size(max = 120) String requesterName,
            @NotBlank @Email @Size(max = 254) String requesterEmail,
            @NotNull Priority priority,
            @NotNull Category category,
            /** Optional. Agents may only leave it empty or pick themselves. */
            Long assigneeId) {}

    /** Partial update: null fields are left unchanged. */
    public record UpdateTicketRequest(
            @Size(min = 1, max = 200) String subject,
            @Size(min = 1, max = 20000) String description,
            @Size(min = 1, max = 120) String requesterName,
            @Email @Size(min = 3, max = 254) String requesterEmail,
            Priority priority,
            Category category) {}

    public record StatusChangeRequest(@NotNull TicketStatus status) {}

    /** assigneeId null = unassign (supervisors only). */
    public record AssignRequest(Long assigneeId) {}

    public record CollaboratorRequest(@NotNull Long userId) {}

    public record ReplyRequest(
            @NotBlank @Size(max = 20000) String body,
            boolean internal,
            /** Defaults to AGENT. CUSTOMER = logging the customer's own reply into the ticket. */
            AuthorKind authorKind,
            /** Optional status to move to in the same action, e.g. reply and set Pending. */
            TicketStatus thenStatus) {}

    public record BulkReassignRequest(@NotEmpty @Size(max = 200) List<Long> ticketIds, @NotNull Long assigneeId) {}

    public record BulkCloseRequest(@NotEmpty @Size(max = 200) List<Long> ticketIds) {}

    // --- responses ----------------------------------------------------------------------------

    public enum ClockState { RUNNING, PAUSED, STOPPED }

    public record SlaView(
            ClockState state,
            int targetMinutes,
            Instant dueAt,
            long remainingSeconds,
            boolean breached,
            boolean atRisk,
            int cycle) {}

    public record TicketListItem(
            Long id,
            String subject,
            TicketStatus status,
            Priority priority,
            Category category,
            String requesterName,
            String requesterEmail,
            UserSummary assignee,
            Instant createdAt,
            Instant updatedAt,
            boolean archived,
            SlaView sla) {}

    public record ReplyView(Long id, String body, boolean internal, AuthorKind authorKind,
                            UserSummary recordedBy, Instant createdAt) {}

    public record TransitionOption(TicketStatus status, boolean allowed, String reason) {}

    public record TicketActions(
            boolean canEdit,
            boolean canReply,
            boolean canAssign,
            boolean canClaim,
            boolean canManageCollaborators,
            boolean canArchive,
            boolean canAcknowledgeAlert) {}

    public record TicketDetail(
            Long id,
            String subject,
            String description,
            String requesterName,
            String requesterEmail,
            TicketStatus status,
            Priority priority,
            Category category,
            UserSummary assignee,
            UserSummary createdBy,
            List<UserSummary> collaborators,
            Instant createdAt,
            Instant updatedAt,
            Instant resolvedAt,
            Instant closedAt,
            Instant archivedAt,
            SlaView sla,
            boolean alertActive,
            boolean alertAcknowledged,
            List<ReplyView> replies,
            List<TransitionOption> transitions,
            TicketActions actions,
            long version) {}

    public record TimelineEntry(
            Long id,
            EventType type,
            UserSummary actor,
            String oldValue,
            String newValue,
            Long replyId,
            Boolean replyInternal,
            Instant createdAt) {}

    public record BulkItemResult(Long ticketId, boolean success, String message) {}

    public record BulkResult(int requested, int succeeded, int refused, List<BulkItemResult> results) {}
}
