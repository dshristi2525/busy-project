package com.ticketing.ticket;

import com.ticketing.common.ApiException;
import com.ticketing.user.User;
import org.springframework.stereotype.Component;

/**
 * Who may do what to a ticket. Every write path in {@link TicketService} goes through here,
 * so the rules are enforced on the server no matter what the UI shows or hides.
 *
 * <ul>
 *   <li>Supervisors: everything.</li>
 *   <li>Agents: work (edit, reply, change status, archive) only on tickets where they are the
 *       primary assignee or a collaborator.</li>
 *   <li>Agents may <em>see</em> unassigned tickets and claim one for themselves. That is how work
 *       gets picked up without a supervisor handing out every ticket. They can never move a
 *       ticket from one person to another, including away from themselves.</li>
 * </ul>
 */
@Component
public class TicketPermissions {

    public boolean canView(User user, Ticket ticket) {
        return canWork(user, ticket) || ticket.getAssignee() == null;
    }

    public boolean canWork(User user, Ticket ticket) {
        return user.isSupervisor() || ticket.isAssignedTo(user) || ticket.hasCollaborator(user);
    }

    public boolean canClaim(User user, Ticket ticket) {
        return !user.isSupervisor() && ticket.getAssignee() == null && !ticket.isArchived();
    }

    public boolean canManageCollaborators(User user, Ticket ticket) {
        return user.isSupervisor() || ticket.isAssignedTo(user);
    }

    public boolean canAcknowledgeAlert(User user, Ticket ticket) {
        return user.isSupervisor() || ticket.isAssignedTo(user);
    }

    public void requireView(User user, Ticket ticket) {
        if (!canView(user, ticket)) {
            throw ApiException.forbidden(
                    "You can only open tickets you are assigned to, collaborate on, or that are unassigned.");
        }
    }

    public void requireWork(User user, Ticket ticket) {
        if (!canWork(user, ticket)) {
            throw ApiException.forbidden("You are not the assignee or a collaborator on ticket #"
                    + ticket.getId() + ", so you cannot change it.");
        }
    }

    /**
     * Supervisors may assign anyone (or unassign). Agents may only claim an unassigned ticket
     * for themselves.
     */
    public void requireAssign(User actor, Ticket ticket, User newAssignee) {
        if (actor.isSupervisor()) {
            return;
        }
        boolean claimingForSelf = newAssignee != null && newAssignee.getId().equals(actor.getId());
        if (ticket.getAssignee() == null && claimingForSelf) {
            return;
        }
        if (ticket.getAssignee() == null) {
            throw ApiException.forbidden("Agents can only claim an unassigned ticket for themselves. "
                    + "Ask a supervisor to assign it to someone else.");
        }
        throw ApiException.forbidden("Ticket #" + ticket.getId() + " is assigned to "
                + ticket.getAssignee().getFullName() + ". Only a supervisor can reassign it.");
    }

    public void requireManageCollaborators(User user, Ticket ticket) {
        if (!canManageCollaborators(user, ticket)) {
            throw ApiException.forbidden(
                    "Only the primary assignee or a supervisor can change collaborators on this ticket.");
        }
    }

    public void requireAcknowledgeAlert(User user, Ticket ticket) {
        if (!canAcknowledgeAlert(user, ticket)) {
            throw ApiException.forbidden(
                    "Only the primary assignee or a supervisor can acknowledge the alert for ticket #"
                            + ticket.getId() + ".");
        }
    }
}
