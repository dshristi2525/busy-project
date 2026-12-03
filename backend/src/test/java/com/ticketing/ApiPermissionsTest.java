package com.ticketing;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketing.ticket.Priority;
import com.ticketing.ticket.Ticket;
import com.ticketing.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Role rules checked through the real HTTP layer, the way a hand-crafted request would hit them. */
class ApiPermissionsTest extends IntegrationTest {

    @Autowired MockMvc mvc;

    private static RequestPostProcessor as(User user) {
        return jwt().jwt(j -> j.subject(user.getId().toString()));
    }

    @Test
    void unauthenticatedRequestsAreRejected() throws Exception {
        mvc.perform(get("/api/tickets")).andExpect(status().isUnauthorized());
    }

    @Test
    void agentCannotReassignTheirOwnTicketAway() throws Exception {
        Ticket t = ticket(Priority.HIGH, alice, alice);
        mvc.perform(put("/api/tickets/{id}/assignee", t.getId()).with(as(alice))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\": " + bob.getId() + "}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message", containsString("Only a supervisor can reassign")));
    }

    @Test
    void supervisorCanReassignAnyTicket() throws Exception {
        Ticket t = ticket(Priority.HIGH, alice, alice);
        mvc.perform(put("/api/tickets/{id}/assignee", t.getId()).with(as(supervisor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\": " + bob.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignee.fullName").value("Bob Agent"));
    }

    @Test
    void agentCannotActOnSomeoneElsesTicket() throws Exception {
        Ticket t = ticket(Priority.HIGH, supervisor, bob);
        mvc.perform(get("/api/tickets/{id}", t.getId()).with(as(alice))).andExpect(status().isForbidden());
        mvc.perform(post("/api/tickets/{id}/status", t.getId()).with(as(alice))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"OPEN\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void collaboratorCanReplyButNotReassign() throws Exception {
        Ticket t = ticket(Priority.HIGH, supervisor, bob);
        ticketService.addCollaborator(t.getId(), alice.getId(), supervisor);

        mvc.perform(post("/api/tickets/{id}/replies", t.getId()).with(as(alice))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"Looking into the logs\",\"internal\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.replies", hasSize(1)))
                .andExpect(jsonPath("$.replies[0].internal").value(true));

        mvc.perform(put("/api/tickets/{id}/assignee", t.getId()).with(as(alice))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\": " + alice.getId() + "}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void agentCanClaimAnUnassignedTicket() throws Exception {
        Ticket t = ticket(Priority.MEDIUM, supervisor, null);
        mvc.perform(post("/api/tickets/{id}/claim", t.getId()).with(as(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignee.fullName").value("Alice Agent"));
        // ...and once it is Alice's, Bob cannot take it.
        mvc.perform(post("/api/tickets/{id}/claim", t.getId()).with(as(bob)))
                .andExpect(status().isForbidden());
    }

    @Test
    void agentQueueOnlyContainsTheirTicketsAndUnassignedOnes() throws Exception {
        ticket(Priority.HIGH, alice, alice);
        ticket(Priority.HIGH, supervisor, bob);
        Ticket shared = ticket(Priority.HIGH, supervisor, bob);
        ticketService.addCollaborator(shared.getId(), alice.getId(), supervisor);
        ticket(Priority.HIGH, supervisor, null);

        mvc.perform(get("/api/tickets").with(as(alice)))
                .andExpect(jsonPath("$.total").value(3));
        mvc.perform(get("/api/tickets").param("scope", "mine").with(as(alice)))
                .andExpect(jsonPath("$.total").value(2));
        mvc.perform(get("/api/tickets").with(as(supervisor)))
                .andExpect(jsonPath("$.total").value(4));
    }

    @Test
    void historyHasNoEditOrDeleteEndpoints() throws Exception {
        Ticket t = ticket(Priority.HIGH, alice, alice);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/tickets/{id}/timeline", t.getId()).with(as(supervisor)))
                .andExpect(status().is4xxClientError());
    }
}
