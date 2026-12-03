package com.ticketing.ticket;

import com.ticketing.user.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Server-side search over the queue: text, filters, visibility, sorting and paging all become
 * one SQL query (plus one COUNT for the total). Nothing is filtered in memory.
 *
 * <p>Written with the Criteria API rather than Spring Data method names because the filters are
 * all optional and combine freely, and "sort by priority" needs a CASE expression, not the
 * alphabetical order of the stored text.
 */
@Component
public class TicketSearch {

    public enum Scope {
        /** Everything the user may see: supervisors see all; agents see theirs plus unassigned. */
        ALL,
        /** Tickets where the user is the primary assignee or a collaborator. */
        MINE,
        UNASSIGNED
    }

    public enum SortField { CREATED, UPDATED, PRIORITY }

    /** "Unassigned" is a real filter value, so it is modelled explicitly rather than as id = null. */
    public record Filter(
            String text,
            Set<TicketStatus> statuses,
            Set<Priority> priorities,
            Set<Category> categories,
            Long assigneeId,
            boolean unassignedOnly,
            Scope scope,
            boolean archived,
            boolean alertingOnly,
            Instant alertThreshold,
            SortField sort,
            boolean ascending) {}

    public record Result(List<Ticket> tickets, long total) {}

    private final EntityManager em;

    public TicketSearch(EntityManager em) {
        this.em = em;
    }

    public Result search(Filter filter, User viewer, int page, int size) {
        CriteriaBuilder cb = em.getCriteriaBuilder();

        CriteriaQuery<Long> countQuery = cb.createQuery(Long.class);
        Root<Ticket> countRoot = countQuery.from(Ticket.class);
        countQuery.select(cb.count(countRoot)).where(predicates(cb, countQuery, countRoot, filter, viewer));
        long total = em.createQuery(countQuery).getSingleResult();
        if (total == 0) {
            return new Result(List.of(), 0);
        }

        CriteriaQuery<Ticket> query = cb.createQuery(Ticket.class);
        Root<Ticket> root = query.from(Ticket.class);
        root.fetch("assignee", JoinType.LEFT);
        query.select(root)
                .where(predicates(cb, query, root, filter, viewer))
                .orderBy(order(cb, root, filter));
        List<Ticket> tickets = em.createQuery(query)
                .setFirstResult(page * size)
                .setMaxResults(size)
                .getResultList();
        return new Result(tickets, total);
    }

    /** Same filter, no paging. Used for CSV export, with a hard cap to protect the server. */
    public List<Ticket> searchAll(Filter filter, User viewer, int limit) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Ticket> query = cb.createQuery(Ticket.class);
        Root<Ticket> root = query.from(Ticket.class);
        root.fetch("assignee", JoinType.LEFT);
        query.select(root)
                .where(predicates(cb, query, root, filter, viewer))
                .orderBy(order(cb, root, filter));
        return em.createQuery(query).setMaxResults(limit).getResultList();
    }

    private Predicate[] predicates(CriteriaBuilder cb, CriteriaQuery<?> query, Root<Ticket> t,
                                   Filter f, User viewer) {
        List<Predicate> where = new ArrayList<>();

        where.add(f.archived() ? cb.isNotNull(t.get("archivedAt")) : cb.isNull(t.get("archivedAt")));

        // Visibility is part of the query, not a post-filter: an agent's count and pages only
        // ever include tickets they are allowed to see.
        Predicate mine = cb.or(
                cb.equal(t.get("assignee").get("id"), viewer.getId()),
                cb.exists(collaboratorSubquery(cb, query, t, viewer.getId())));
        Predicate unassigned = cb.isNull(t.get("assignee"));
        if (!viewer.isSupervisor()) {
            where.add(cb.or(mine, unassigned));
        }
        switch (f.scope()) {
            case MINE -> where.add(mine);
            case UNASSIGNED -> where.add(unassigned);
            case ALL -> { }
        }

        if (f.text() != null && !f.text().isBlank()) {
            String pattern = "%" + escapeLike(f.text().trim().toLowerCase(Locale.ROOT)) + "%";
            where.add(cb.or(
                    cb.like(cb.lower(t.get("subject")), pattern, '\\'),
                    cb.like(cb.lower(t.get("description")), pattern, '\\')));
        }
        if (f.statuses() != null && !f.statuses().isEmpty()) {
            where.add(t.get("status").in(f.statuses()));
        }
        if (f.priorities() != null && !f.priorities().isEmpty()) {
            where.add(t.get("priority").in(f.priorities()));
        }
        if (f.categories() != null && !f.categories().isEmpty()) {
            where.add(t.get("category").in(f.categories()));
        }
        if (f.unassignedOnly()) {
            where.add(unassigned);
        } else if (f.assigneeId() != null) {
            where.add(cb.equal(t.get("assignee").get("id"), f.assigneeId()));
        }
        if (f.alertingOnly()) {
            where.add(cb.isNotNull(t.get("slaDueAt")));
            where.add(cb.lessThanOrEqualTo(t.get("slaDueAt"), f.alertThreshold()));
        }
        return where.toArray(Predicate[]::new);
    }

    private static Subquery<Integer> collaboratorSubquery(CriteriaBuilder cb, CriteriaQuery<?> query,
                                                          Root<Ticket> t, Long userId) {
        Subquery<Integer> sub = query.subquery(Integer.class);
        Root<TicketCollaborator> c = sub.from(TicketCollaborator.class);
        sub.select(cb.literal(1)).where(
                cb.equal(c.get("ticket"), t),
                cb.equal(c.get("user").get("id"), userId));
        return sub;
    }

    private static List<Order> order(CriteriaBuilder cb, Root<Ticket> t, Filter f) {
        Expression<?> key = switch (f.sort()) {
            case CREATED -> t.get("createdAt");
            case UPDATED -> t.get("updatedAt");
            case PRIORITY -> cb.selectCase(t.get("priority"))
                    .when(Priority.URGENT, Priority.URGENT.rank())
                    .when(Priority.HIGH, Priority.HIGH.rank())
                    .when(Priority.MEDIUM, Priority.MEDIUM.rank())
                    .otherwise(Priority.LOW.rank());
        };
        // Tie-break on id so paging is stable when many rows share a sort value.
        return List.of(
                f.ascending() ? cb.asc(key) : cb.desc(key),
                f.ascending() ? cb.asc(t.get("id")) : cb.desc(t.get("id")));
    }

    private static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
