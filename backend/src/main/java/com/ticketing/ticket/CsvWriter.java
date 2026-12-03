package com.ticketing.ticket;

import java.io.IOException;
import java.io.Writer;
import java.time.Instant;
import java.util.List;

/** Minimal RFC 4180 CSV output for the queue export. */
final class CsvWriter {

    private static final List<String> HEADER = List.of(
            "id", "subject", "status", "priority", "category", "requester_name", "requester_email",
            "assignee", "created_at", "updated_at", "sla_due_at", "sla_breached", "archived");

    private CsvWriter() {}

    static void write(Writer out, List<Ticket> tickets, Instant now) throws IOException {
        writeRow(out, HEADER);
        for (Ticket t : tickets) {
            writeRow(out, List.of(
                    String.valueOf(t.getId()),
                    t.getSubject(),
                    t.getStatus().name(),
                    t.getPriority().name(),
                    t.getCategory().name(),
                    t.getRequesterName(),
                    t.getRequesterEmail(),
                    t.getAssignee() == null ? "" : t.getAssignee().getFullName(),
                    t.getCreatedAt().toString(),
                    t.getUpdatedAt().toString(),
                    t.getSlaDueAt() == null ? "" : t.getSlaDueAt().toString(),
                    String.valueOf(t.slaRemainingSeconds(now) < 0),
                    String.valueOf(t.isArchived())));
        }
    }

    private static void writeRow(Writer out, List<String> cells) throws IOException {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                out.write(',');
            }
            out.write(escape(cells.get(i)));
        }
        out.write("\r\n");
    }

    static String escape(String value) {
        if (value == null) {
            return "";
        }
        // Subjects come from customers. A leading =, +, - or @ would run as a formula when
        // the file is opened in Excel, so prefix it with an apostrophe to keep it as text.
        if (!value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0) {
            value = "'" + value;
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
