package com.ticketing.seed;

import com.ticketing.common.AppClock;
import com.ticketing.config.AppProperties;
import com.ticketing.ticket.AuthorKind;
import com.ticketing.ticket.Category;
import com.ticketing.ticket.Priority;
import com.ticketing.ticket.Ticket;
import com.ticketing.ticket.TicketDtos.CreateTicketRequest;
import com.ticketing.ticket.TicketDtos.ReplyRequest;
import com.ticketing.ticket.TicketService;
import com.ticketing.ticket.TicketStatus;
import com.ticketing.user.Role;
import com.ticketing.user.User;
import com.ticketing.user.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Random;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Fills an empty database with demo users and ~8 weeks of ticket history.
 *
 * <p>History is not inserted as raw rows. The seeder winds {@link AppClock} back and replays each
 * ticket's life through the real {@link TicketService}, so every seeded ticket, SLA clock and
 * timeline entry obeys the same rules as live data, and a rule change cannot leave impossible
 * demo data behind. It runs only when the users table is empty.
 */
@Component
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    public static final String DEMO_PASSWORD = "Demo1234!";

    private record Template(Category category, String subject, String description) {}

    private static final List<Template> TEMPLATES = List.of(
            new Template(Category.BUG, "Export to PDF produces a blank page",
                    "When I export the monthly report to PDF the file downloads but every page is blank. Chrome on Windows."),
            new Template(Category.BUG, "Dashboard graphs not loading since this morning",
                    "The charts on our dashboard show a spinner forever. Other pages work. Cleared cache already."),
            new Template(Category.BUG, "Duplicate notifications for every comment",
                    "Each comment on a task now sends me two identical emails."),
            new Template(Category.BUG, "Mobile app crashes when uploading a photo",
                    "iOS app closes immediately after choosing a photo from the library. Version 4.2.1."),
            new Template(Category.BUG, "Search returns no results for exact project name",
                    "Searching for 'Northwind Q3' returns nothing even though the project exists."),
            new Template(Category.BUG, "Time zone wrong on scheduled reports",
                    "Reports scheduled for 9am arrive at 2pm. Our account is set to Europe/London."),
            new Template(Category.BILLING, "Charged twice for March subscription",
                    "Our card statement shows two charges for the same invoice number. Please refund one."),
            new Template(Category.BILLING, "Need a VAT number added to invoices",
                    "Finance needs our VAT number on all past and future invoices."),
            new Template(Category.BILLING, "Downgrade plan from Business to Team",
                    "We would like to move to the Team plan at the next renewal date."),
            new Template(Category.BILLING, "Invoice shows wrong company address",
                    "Our address changed in January; invoices still show the old one."),
            new Template(Category.HOW_TO, "How do I bulk import contacts from CSV?",
                    "We have 4,000 contacts in a spreadsheet. What format does the importer expect?"),
            new Template(Category.HOW_TO, "How to restrict a project to certain team members",
                    "We want a private project only visible to the leadership group."),
            new Template(Category.HOW_TO, "Setting up SSO with Okta",
                    "Is there a guide for configuring SAML SSO with Okta? Which attributes are required?"),
            new Template(Category.HOW_TO, "Can I recover a deleted workspace?",
                    "A colleague deleted a workspace yesterday by accident. Is there a way to restore it?"),
            new Template(Category.ACCOUNT, "Locked out after too many login attempts",
                    "I mistyped my password and now get 'account locked'. Please unlock."),
            new Template(Category.ACCOUNT, "Transfer account ownership to a new admin",
                    "Our admin is leaving the company; ownership should move to the new IT lead."),
            new Template(Category.ACCOUNT, "Two-factor codes not arriving by SMS",
                    "Since last week I don't get the SMS code. Phone number is correct."),
            new Template(Category.FEATURE_REQUEST, "Dark mode for the web app",
                    "Several of our team work late and would love a dark theme."),
            new Template(Category.FEATURE_REQUEST, "Webhook when a task is completed",
                    "We want to notify our internal system whenever a task is marked done."),
            new Template(Category.OTHER, "Question about data residency in the EU",
                    "Our legal team asks where customer data is stored and whether EU-only hosting is possible."),
            new Template(Category.OTHER, "Request for security questionnaire",
                    "Procurement needs a completed security questionnaire before renewal."));

    private static final String[][] REQUESTERS = {
            {"Hannah Weber", "hannah.weber@northwind.example"},
            {"Diego Alvarez", "diego@alvarez-design.example"},
            {"Aisha Bello", "aisha.bello@brightpath.example"},
            {"Marcus Lee", "m.lee@harborfreight.example"},
            {"Sofia Rossi", "sofia.rossi@studiorossi.example"},
            {"Kenji Tanaka", "kenji@tanaka-labs.example"},
            {"Olivia Brown", "olivia.brown@greenleaf.example"},
            {"Rahul Mehta", "rahul.mehta@finbridge.example"},
            {"Emma Novak", "emma@novak-consulting.example"},
            {"Lucas Martin", "lucas.martin@bluewave.example"},
            {"Grace Kim", "grace.kim@summitedu.example"},
            {"Noah Fischer", "noah@fischer-logistics.example"},
    };

    private static final List<String> AGENT_REPLIES = List.of(
            "Thanks for reaching out. I'm looking into this now and will update you shortly.",
            "Could you send a screenshot and the approximate time this happened?",
            "I've reproduced the issue on our side and passed it to engineering.",
            "This should now be fixed. Could you confirm on your end?",
            "I've applied the change to your account. Let me know if anything looks off.");

    private static final List<String> CUSTOMER_REPLIES = List.of(
            "Screenshot attached. It happened around 10am today.",
            "Yes, still happening for me unfortunately.",
            "Thanks, that worked!",
            "Any update on this? It's blocking our team.");

    private static final List<String> INTERNAL_NOTES = List.of(
            "Looks related to last week's deploy. Checking logs.",
            "Customer is on the Business plan, so prioritise.",
            "Asked billing team to double-check the payment provider records.",
            "Pulled in a collaborator who knows the export service.");

    private final AppProperties props;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TicketService tickets;
    private final AppClock clock;
    private final Random random = new Random(42); // deterministic demo data

    private Instant realNow;

    public DemoDataSeeder(AppProperties props, UserRepository users, PasswordEncoder passwordEncoder,
                          TicketService tickets, AppClock clock) {
        this.props = props;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tickets = tickets;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!props.seed().enabled() || users.count() > 0) {
            return;
        }
        log.info("Empty database: seeding demo data");
        realNow = Instant.now();
        try {
            seed();
        } finally {
            clock.reset();
        }
        log.info("Demo data seeded");
    }

    private void seed() {
        Instant start = realNow.minus(Duration.ofDays(60));
        User sam = user("supervisor@demo.test", "Sam Rivera", Role.SUPERVISOR, start);
        user("lead@demo.test", "Jordan Blake", Role.SUPERVISOR, start);
        List<User> agents = List.of(
                user("maya@demo.test", "Maya Chen", Role.AGENT, start),
                user("leo@demo.test", "Leo Okafor", Role.AGENT, start),
                user("priya@demo.test", "Priya Nair", Role.AGENT, start),
                user("tom@demo.test", "Tom Becker", Role.AGENT, start));

        int count = 96;
        for (int i = 0; i < count; i++) {
            // Spread creation over 56 days, denser in the recent past like a growing queue.
            double r = Math.pow(random.nextDouble(), 1.4);
            Instant created = realNow.minus(Duration.ofMinutes((long) (r * 56 * 24 * 60)));
            simulateTicket(created, sam, agents);
        }
    }

    private void simulateTicket(Instant created, User supervisor, List<User> agents) {
        Template tpl = TEMPLATES.get(random.nextInt(TEMPLATES.size()));
        String[] requester = REQUESTERS[random.nextInt(REQUESTERS.length)];
        Priority priority = pick(new Priority[] {Priority.LOW, Priority.MEDIUM, Priority.MEDIUM, Priority.HIGH,
                Priority.HIGH, Priority.URGENT});
        long ageHours = Duration.between(created, realNow).toHours();
        TicketStatus goal = finalStatus(ageHours);

        boolean leaveUnassigned = goal == TicketStatus.NEW && random.nextInt(3) == 0;
        User assignee = leaveUnassigned ? null : agents.get(random.nextInt(agents.size()));

        Step at = new Step(created);
        clock.pinTo(at.time);
        Ticket ticket = tickets.create(new CreateTicketRequest(tpl.subject(), tpl.description(),
                requester[0], requester[1], priority, tpl.category(),
                assignee == null ? null : assignee.getId()), supervisor);
        Long id = ticket.getId();
        if (goal == TicketStatus.NEW || assignee == null) {
            return;
        }

        // Pick up the ticket. Some are picked up late, which is where breaches come from.
        if (!at.advance(minutes(5, priority == Priority.URGENT ? 90 : 360))) return;
        tickets.changeStatus(id, TicketStatus.OPEN, assignee);
        tickets.addReply(id, agentReply(false), assignee);

        if (random.nextInt(5) == 0) {
            User helper = agents.get(random.nextInt(agents.size()));
            if (!helper.equals(assignee) && at.advance(minutes(5, 60))) {
                tickets.addCollaborator(id, helper.getId(), supervisor);
                tickets.addReply(id, new ReplyRequest(INTERNAL_NOTES.get(random.nextInt(INTERNAL_NOTES.size())),
                        true, AuthorKind.AGENT, null), helper);
            }
        }
        if (goal == TicketStatus.OPEN) {
            return;
        }

        // Ask the customer something: Pending, clock paused.
        if (!at.advance(minutes(20, 240))) return;
        tickets.addReply(id, new ReplyRequest(AGENT_REPLIES.get(1), false, AuthorKind.AGENT, TicketStatus.PENDING),
                assignee);
        if (goal == TicketStatus.PENDING) {
            return;
        }

        // Customer answers (possibly days later): back to Open, clock resumes.
        if (!at.advance(minutes(60, 60 * 48))) return;
        tickets.addReply(id, new ReplyRequest(CUSTOMER_REPLIES.get(random.nextInt(2)), false,
                AuthorKind.CUSTOMER, null), assignee);

        if (!at.advance(minutes(30, 600))) return;
        tickets.addReply(id, new ReplyRequest(AGENT_REPLIES.get(3), false, AuthorKind.AGENT, TicketStatus.RESOLVED),
                assignee);

        // A few customers come back after resolution, which reopens the ticket in a new SLA cycle.
        if (random.nextInt(10) == 0 && at.advance(minutes(120, 60 * 24))) {
            tickets.addReply(id, new ReplyRequest(CUSTOMER_REPLIES.get(1), false, AuthorKind.CUSTOMER, null), assignee);
            if (!at.advance(minutes(30, 300))) return;
            tickets.addReply(id, new ReplyRequest(AGENT_REPLIES.get(4), false, AuthorKind.AGENT,
                    TicketStatus.RESOLVED), assignee);
        }
        if (goal == TicketStatus.RESOLVED) {
            return;
        }

        if (!at.advance(minutes(60 * 12, 60 * 72))) return;
        tickets.changeStatus(id, TicketStatus.CLOSED, supervisor);
        if (ageHours > 24 * 40 && random.nextInt(8) == 0 && at.advance(minutes(60, 600))) {
            tickets.archive(id, supervisor);
        }
    }

    private TicketStatus finalStatus(long ageHours) {
        int roll = random.nextInt(100);
        if (ageHours < 6) {
            return roll < 55 ? TicketStatus.NEW : roll < 90 ? TicketStatus.OPEN : TicketStatus.PENDING;
        }
        if (ageHours < 48) {
            return roll < 15 ? TicketStatus.NEW : roll < 50 ? TicketStatus.OPEN
                    : roll < 75 ? TicketStatus.PENDING : TicketStatus.RESOLVED;
        }
        if (ageHours < 24 * 10) {
            return roll < 15 ? TicketStatus.OPEN : roll < 35 ? TicketStatus.PENDING
                    : roll < 75 ? TicketStatus.RESOLVED : TicketStatus.CLOSED;
        }
        return roll < 3 ? TicketStatus.OPEN : roll < 6 ? TicketStatus.PENDING
                : roll < 25 ? TicketStatus.RESOLVED : TicketStatus.CLOSED;
    }

    /** Moves simulated time forward; returns false (stop here) if that would pass the real present. */
    private final class Step {
        private Instant time;

        Step(Instant time) {
            this.time = time;
        }

        boolean advance(Duration by) {
            Instant next = time.plus(by);
            if (next.isAfter(realNow.minusSeconds(60))) {
                return false;
            }
            time = next;
            clock.pinTo(time);
            return true;
        }
    }

    private ReplyRequest agentReply(boolean internal) {
        return new ReplyRequest(AGENT_REPLIES.get(0), internal, AuthorKind.AGENT, null);
    }

    private Duration minutes(int min, int max) {
        return Duration.ofMinutes(min + random.nextInt(Math.max(1, max - min)));
    }

    private <T> T pick(T[] options) {
        return options[random.nextInt(options.length)];
    }

    private User user(String email, String name, Role role, Instant createdAt) {
        return users.save(new User(email, passwordEncoder.encode(DEMO_PASSWORD), name, role, createdAt));
    }
}
