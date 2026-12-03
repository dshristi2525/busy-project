package com.ticketing.alert;

import com.ticketing.user.CurrentUser;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/alerts")
public class AlertController {

    private final AlertService alerts;
    private final CurrentUser currentUser;

    public AlertController(AlertService alerts, CurrentUser currentUser) {
        this.alerts = alerts;
        this.currentUser = currentUser;
    }

    @GetMapping
    public List<AlertService.AlertItem> list() {
        return alerts.list(currentUser.require());
    }

    /** Polled by the navigation badge, so it only counts and never builds ticket views. */
    @GetMapping("/count")
    public Map<String, Long> count() {
        return Map.of("count", alerts.count(currentUser.require()));
    }

    @PostMapping("/{ticketId}/acknowledge")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void acknowledge(@PathVariable Long ticketId) {
        alerts.acknowledge(ticketId, currentUser.require());
    }
}
