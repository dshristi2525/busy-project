package com.ticketing;

import com.ticketing.common.AppClock;
import com.ticketing.ticket.Category;
import com.ticketing.ticket.Priority;
import com.ticketing.ticket.Ticket;
import com.ticketing.ticket.TicketDtos.CreateTicketRequest;
import com.ticketing.ticket.TicketService;
import com.ticketing.user.Role;
import com.ticketing.user.User;
import com.ticketing.user.UserRepository;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base class: a real Postgres (embedded binary, no Docker) shared by all tests, wiped and
 * re-migrated before each test. Replies and events are append-only, even for TRUNCATE, so the
 * only clean slate is Flyway's clean (drop schema) plus migrate.
 */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class IntegrationTest {

    private static final EmbeddedPostgres POSTGRES;

    static {
        try {
            POSTGRES = EmbeddedPostgres.builder().start();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.flyway.clean-disabled", () -> "false");
        registry.add("app.seed.enabled", () -> "false");
    }

    /** A fixed "now" so SLA assertions are exact. Tests move it with {@link #advance}. */
    protected static final Instant T0 = Instant.parse("2026-03-02T09:00:00Z");

    @Autowired protected Flyway flyway;
    @Autowired protected AppClock clock;
    @Autowired protected UserRepository users;
    @Autowired protected PasswordEncoder passwordEncoder;
    @Autowired protected TicketService ticketService;

    protected User supervisor;
    protected User alice;
    protected User bob;

    @BeforeEach
    void resetDatabase() {
        flyway.clean();
        flyway.migrate();
        clock.pinTo(T0);
        supervisor = user("sam@test.dev", "Sam Supervisor", Role.SUPERVISOR);
        alice = user("alice@test.dev", "Alice Agent", Role.AGENT);
        bob = user("bob@test.dev", "Bob Agent", Role.AGENT);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    protected User user(String email, String name, Role role) {
        return users.save(new User(email, passwordEncoder.encode("password"), name, role, T0));
    }

    protected Ticket ticket(Priority priority, User creator, User assignee) {
        return ticketService.create(new CreateTicketRequest("Cannot log in", "Login page spins forever",
                "Pat Customer", "pat@customer.example", priority, Category.BUG,
                assignee == null ? null : assignee.getId()), creator);
    }

    protected void advance(long amount, ChronoUnit unit) {
        clock.pinTo(clock.now().plus(amount, unit));
    }
}
