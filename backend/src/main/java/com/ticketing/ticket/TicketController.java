package com.ticketing.ticket;

import com.ticketing.common.ApiException;
import com.ticketing.common.AppClock;
import com.ticketing.common.PageResponse;
import com.ticketing.ticket.TicketDtos.AssignRequest;
import com.ticketing.ticket.TicketDtos.BulkCloseRequest;
import com.ticketing.ticket.TicketDtos.BulkReassignRequest;
import com.ticketing.ticket.TicketDtos.BulkResult;
import com.ticketing.ticket.TicketDtos.CollaboratorRequest;
import com.ticketing.ticket.TicketDtos.CreateTicketRequest;
import com.ticketing.ticket.TicketDtos.ReplyRequest;
import com.ticketing.ticket.TicketDtos.StatusChangeRequest;
import com.ticketing.ticket.TicketDtos.TicketDetail;
import com.ticketing.ticket.TicketDtos.TicketListItem;
import com.ticketing.ticket.TicketDtos.TimelineEntry;
import com.ticketing.ticket.TicketDtos.UpdateTicketRequest;
import com.ticketing.user.CurrentUser;
import com.ticketing.user.User;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/tickets")
public class TicketController {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_EXPORT_ROWS = 10_000;

    private final TicketService tickets;
    private final TicketQueryService queries;
    private final BulkTicketService bulk;
    private final SlaCalculator sla;
    private final CurrentUser currentUser;
    private final AppClock clock;

    public TicketController(TicketService tickets, TicketQueryService queries, BulkTicketService bulk,
                            SlaCalculator sla, CurrentUser currentUser, AppClock clock) {
        this.tickets = tickets;
        this.queries = queries;
        this.bulk = bulk;
        this.sla = sla;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    // --- queue --------------------------------------------------------------------------------------

    @GetMapping
    public PageResponse<TicketListItem> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) List<TicketStatus> status,
            @RequestParam(required = false) List<Priority> priority,
            @RequestParam(required = false) List<Category> category,
            @RequestParam(required = false) String assignee,
            @RequestParam(defaultValue = "all") String scope,
            @RequestParam(defaultValue = "false") boolean archived,
            @RequestParam(defaultValue = "false") boolean alerting,
            @RequestParam(defaultValue = "created") String sort,
            @RequestParam(defaultValue = "desc") String dir,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        User user = currentUser.require();
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw ApiException.badRequest("page must be >= 0 and size between 1 and " + MAX_PAGE_SIZE + ".");
        }
        TicketSearch.Filter filter = filter(user, q, status, priority, category, assignee, scope,
                archived, alerting, sort, dir);
        return queries.list(filter, user, page, size);
    }

    /** Exports exactly what the queue is showing (same filters and sort), without paging. */
    @GetMapping("/export")
    public void export(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) List<TicketStatus> status,
            @RequestParam(required = false) List<Priority> priority,
            @RequestParam(required = false) List<Category> category,
            @RequestParam(required = false) String assignee,
            @RequestParam(defaultValue = "all") String scope,
            @RequestParam(defaultValue = "false") boolean archived,
            @RequestParam(defaultValue = "false") boolean alerting,
            @RequestParam(defaultValue = "created") String sort,
            @RequestParam(defaultValue = "desc") String dir,
            HttpServletResponse response) throws IOException {
        User user = currentUser.require();
        TicketSearch.Filter filter = filter(user, q, status, priority, category, assignee, scope,
                archived, alerting, sort, dir);
        List<Ticket> rows = queries.exportRows(filter, user, MAX_EXPORT_ROWS);
        Instant now = clock.now();
        String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm").withZone(ZoneOffset.UTC).format(now);
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=\"tickets-" + stamp + ".csv\"");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        Writer writer = response.getWriter();
        CsvWriter.write(writer, rows, now);
        writer.flush();
    }

    // --- single ticket ------------------------------------------------------------------------------

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TicketDetail create(@Valid @RequestBody CreateTicketRequest request) {
        User user = currentUser.require();
        Ticket ticket = tickets.create(request, user);
        return queries.detail(ticket.getId(), user);
    }

    @GetMapping("/{id}")
    public TicketDetail get(@PathVariable Long id) {
        return queries.detail(id, currentUser.require());
    }

    @PatchMapping("/{id}")
    public TicketDetail update(@PathVariable Long id, @Valid @RequestBody UpdateTicketRequest request) {
        User user = currentUser.require();
        tickets.update(id, request, user);
        return queries.detail(id, user);
    }

    @PostMapping("/{id}/status")
    public TicketDetail changeStatus(@PathVariable Long id, @Valid @RequestBody StatusChangeRequest request) {
        User user = currentUser.require();
        tickets.changeStatus(id, request.status(), user);
        return queries.detail(id, user);
    }

    @PutMapping("/{id}/assignee")
    public TicketDetail assign(@PathVariable Long id, @RequestBody AssignRequest request) {
        User user = currentUser.require();
        tickets.assign(id, request, user);
        return queries.detail(id, user);
    }

    @PostMapping("/{id}/claim")
    public TicketDetail claim(@PathVariable Long id) {
        User user = currentUser.require();
        tickets.assign(id, new AssignRequest(user.getId()), user);
        return queries.detail(id, user);
    }

    @PostMapping("/{id}/collaborators")
    public TicketDetail addCollaborator(@PathVariable Long id, @Valid @RequestBody CollaboratorRequest request) {
        User user = currentUser.require();
        tickets.addCollaborator(id, request.userId(), user);
        return queries.detail(id, user);
    }

    @DeleteMapping("/{id}/collaborators/{userId}")
    public TicketDetail removeCollaborator(@PathVariable Long id, @PathVariable Long userId) {
        User user = currentUser.require();
        tickets.removeCollaborator(id, userId, user);
        return queries.detail(id, user);
    }

    @PostMapping("/{id}/replies")
    @ResponseStatus(HttpStatus.CREATED)
    public TicketDetail reply(@PathVariable Long id, @Valid @RequestBody ReplyRequest request) {
        User user = currentUser.require();
        tickets.addReply(id, request, user);
        return queries.detail(id, user);
    }

    @PostMapping("/{id}/archive")
    public TicketDetail archive(@PathVariable Long id) {
        User user = currentUser.require();
        tickets.archive(id, user);
        return queries.detail(id, user);
    }

    @PostMapping("/{id}/restore")
    public TicketDetail restore(@PathVariable Long id) {
        User user = currentUser.require();
        tickets.restore(id, user);
        return queries.detail(id, user);
    }

    @GetMapping("/{id}/timeline")
    public List<TimelineEntry> timeline(@PathVariable Long id) {
        return queries.timeline(id, currentUser.require());
    }

    // --- bulk ---------------------------------------------------------------------------------------

    @PostMapping("/bulk/reassign")
    public BulkResult bulkReassign(@Valid @RequestBody BulkReassignRequest request) {
        return bulk.reassign(request.ticketIds(), request.assigneeId(), currentUser.require());
    }

    @PostMapping("/bulk/close")
    public BulkResult bulkClose(@Valid @RequestBody BulkCloseRequest request) {
        return bulk.close(request.ticketIds(), currentUser.require());
    }

    // --- helpers ------------------------------------------------------------------------------------

    private TicketSearch.Filter filter(User user, String q, List<TicketStatus> status, List<Priority> priority,
                                       List<Category> category, String assignee, String scope,
                                       boolean archived, boolean alerting, String sort, String dir) {
        Long assigneeId = null;
        boolean unassignedOnly = false;
        if (assignee != null && !assignee.isBlank()) {
            switch (assignee.toLowerCase(Locale.ROOT)) {
                case "unassigned" -> unassignedOnly = true;
                case "me" -> assigneeId = user.getId();
                default -> {
                    try {
                        assigneeId = Long.parseLong(assignee);
                    } catch (NumberFormatException e) {
                        throw ApiException.badRequest("assignee must be a user id, 'me' or 'unassigned'.");
                    }
                }
            }
        }
        return new TicketSearch.Filter(
                q,
                toSet(status, TicketStatus.class),
                toSet(priority, Priority.class),
                toSet(category, Category.class),
                assigneeId,
                unassignedOnly,
                parseEnum(TicketSearch.Scope.class, scope, "scope"),
                archived,
                alerting,
                sla.alertThreshold(clock.now()),
                parseEnum(TicketSearch.SortField.class, sort, "sort"),
                "asc".equalsIgnoreCase(dir));
    }

    private static <E extends Enum<E>> Set<E> toSet(List<E> values, Class<E> type) {
        return values == null || values.isEmpty() ? Set.of() : EnumSet.copyOf(values);
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String name) {
        try {
            return Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Unknown " + name + " '" + value + "'. Use one of: "
                    + String.join(", ", EnumSet.allOf(type).stream().map(v -> v.name().toLowerCase(Locale.ROOT)).toList())
                    + ".");
        }
    }
}
