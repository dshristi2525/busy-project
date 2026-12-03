package com.ticketing.dashboard;

import com.ticketing.common.AppClock;
import com.ticketing.ticket.SlaCalculator;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Aggregates for the landing page, computed with GROUP BY in SQL (plain JDBC, not JPA): we want
 * counts, not entities, and loading tickets just to count them would not scale.
 *
 * <p>Figures are team-wide for everyone. They are aggregates with no ticket content, and agents
 * benefit from seeing the whole queue's load. Weeks are ISO weeks (Monday start) in UTC.
 */
@Service
@Transactional(readOnly = true)
public class DashboardService {

    public record Headline(long open, long pending, long resolvedThisWeek, long breaching, long atRisk,
                           long unassigned) {}

    public record AgentLoad(Long userId, String name, long open, long pending, long resolved, long breaching) {}

    public record WeekCount(LocalDate weekStart, long resolved) {}

    public record Dashboard(Headline headline, Map<String, Long> byStatus, List<AgentLoad> byAgent,
                            List<WeekCount> resolvedPerWeek, Instant generatedAt) {}

    private static final int WEEKS = 8;

    private final NamedParameterJdbcTemplate jdbc;
    private final SlaCalculator sla;
    private final AppClock clock;

    public DashboardService(NamedParameterJdbcTemplate jdbc, SlaCalculator sla, AppClock clock) {
        this.jdbc = jdbc;
        this.sla = sla;
        this.clock = clock;
    }

    public Dashboard build() {
        Instant now = clock.now();
        LocalDate weekStart = now.atZone(ZoneOffset.UTC).toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        Instant thisWeek = weekStart.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant firstWeek = weekStart.minusWeeks(WEEKS - 1).atStartOfDay(ZoneOffset.UTC).toInstant();

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("now", Timestamp.from(now))
                .addValue("threshold", Timestamp.from(sla.alertThreshold(now)))
                .addValue("thisWeek", Timestamp.from(thisWeek))
                .addValue("firstWeek", Timestamp.from(firstWeek));

        Headline headline = jdbc.queryForObject("""
                select
                  count(*) filter (where status in ('NEW', 'OPEN'))                          as open,
                  count(*) filter (where status = 'PENDING')                                 as pending,
                  count(*) filter (where sla_due_at < :now)                                  as breaching,
                  count(*) filter (where sla_due_at >= :now and sla_due_at <= :threshold)    as at_risk,
                  count(*) filter (where assignee_id is null and status not in ('RESOLVED', 'CLOSED')) as unassigned,
                  (select count(distinct e.ticket_id) from ticket_events e
                     where e.type = 'STATUS_CHANGED' and e.new_value = 'RESOLVED'
                       and e.created_at >= :thisWeek)                                        as resolved_this_week
                from tickets
                where archived_at is null
                """, params, (rs, i) -> new Headline(
                rs.getLong("open"), rs.getLong("pending"), rs.getLong("resolved_this_week"),
                rs.getLong("breaching"), rs.getLong("at_risk"), rs.getLong("unassigned")));

        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (String s : List.of("NEW", "OPEN", "PENDING", "RESOLVED", "CLOSED")) {
            byStatus.put(s, 0L);
        }
        jdbc.query("select status, count(*) as n from tickets where archived_at is null group by status",
                params, rs -> {
                    byStatus.put(rs.getString("status"), rs.getLong("n"));
                });

        List<AgentLoad> byAgent = jdbc.query("""
                select u.id, u.full_name,
                  count(t.id) filter (where t.status in ('NEW', 'OPEN'))      as open,
                  count(t.id) filter (where t.status = 'PENDING')             as pending,
                  count(t.id) filter (where t.status in ('RESOLVED', 'CLOSED')) as resolved,
                  count(t.id) filter (where t.sla_due_at < :now)              as breaching
                from users u
                left join tickets t on t.assignee_id = u.id and t.archived_at is null
                where u.active
                group by u.id, u.full_name, u.role
                -- every agent, plus supervisors only if they actually hold tickets
                having u.role = 'AGENT' or count(t.id) > 0
                order by open desc, u.full_name
                """, params, (rs, i) -> new AgentLoad(rs.getLong("id"), rs.getString("full_name"),
                rs.getLong("open"), rs.getLong("pending"), rs.getLong("resolved"), rs.getLong("breaching")));

        // A ticket resolved, reopened and resolved again in the same week counts once that week.
        Map<LocalDate, Long> perWeek = new HashMap<>();
        jdbc.query("""
                select (date_trunc('week', e.created_at at time zone 'UTC'))::date as week_start,
                       count(distinct e.ticket_id) as n
                from ticket_events e
                where e.type = 'STATUS_CHANGED' and e.new_value = 'RESOLVED' and e.created_at >= :firstWeek
                group by 1
                """, params, rs -> {
                    perWeek.put(rs.getDate("week_start").toLocalDate(), rs.getLong("n"));
                });
        List<WeekCount> resolvedPerWeek = new ArrayList<>();
        for (int i = WEEKS - 1; i >= 0; i--) {
            LocalDate week = weekStart.minusWeeks(i);
            resolvedPerWeek.add(new WeekCount(week, perWeek.getOrDefault(week, 0L)));
        }

        return new Dashboard(headline, byStatus, byAgent, resolvedPerWeek, now);
    }
}
