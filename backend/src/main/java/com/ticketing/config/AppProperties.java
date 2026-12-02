package com.ticketing.config;

import com.ticketing.ticket.Priority;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app")
public record AppProperties(Jwt jwt, Cors cors, Sla sla, Lifecycle lifecycle, Seed seed) {

    public record Jwt(String secret, int ttlHours) {}

    public record Cors(List<String> allowedOrigins) {}

    public record Sla(Map<Priority, Integer> targetMinutes, int warningMinutes) {

        public int targetMinutesFor(Priority priority) {
            Integer minutes = targetMinutes.get(priority);
            if (minutes == null) {
                throw new IllegalStateException("No SLA target configured for priority " + priority);
            }
            return minutes;
        }

        public Duration warningWindow() {
            return Duration.ofMinutes(warningMinutes);
        }
    }

    public record Lifecycle(int reopenWindowDays) {

        public Duration reopenWindow() {
            return Duration.ofDays(reopenWindowDays);
        }
    }

    public record Seed(boolean enabled) {}
}
