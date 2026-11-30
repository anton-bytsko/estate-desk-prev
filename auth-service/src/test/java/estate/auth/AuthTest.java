package estate.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.test.web.client.match.MockRestRequestMatchers;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.hamcrest.Matchers.containsString;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.core.simple.JdbcClient;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@RecordApplicationEvents
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthTest {
    @Autowired ApplicationEvents events;
    @Autowired JdbcClient db;
    @MockitoBean EmailDelivery delivery;
    @Autowired MockMvc http;
    @Autowired ObjectMapper json;
    private static final String REGISTRATION = """
        {"login":"agent_1","fullName":"Тест","phone":"123","password":"example1","confirmPassword":"example1"}
        """;

    @Test
    void registerLoginAndChangePassword() throws Exception {
        var response = http.perform(post("/api/auth/register").contentType("application/json").content(REGISTRATION))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.agent.login").value("agent_1")).andReturn();
        String token = "Bearer " + json.readTree(response.getResponse().getContentAsByteArray()).get("token").asText();
        http.perform(get("/api/auth/me").header("Authorization", token))
            .andExpect(status().isOk()).andExpect(jsonPath("$.passwordHash").doesNotExist());
        http.perform(post("/api/auth/register").contentType("application/json").content(REGISTRATION))
            .andExpect(status().isConflict());
        var change = """
            {"oldPassword":"example1","newPassword":"example2","confirmPassword":"example2"}
            """;
        http.perform(put("/api/auth/password").header("Authorization", token).contentType("application/json")
            .content(change.replace("example1", "wrong"))).andExpect(status().isBadRequest());
        http.perform(put("/api/auth/password").header("Authorization", token).contentType("application/json")
            .content(change)).andExpect(status().isNoContent());
        String login = """
            {"login":"agent_1","password":"example1"}
            """;
        http.perform(post("/api/auth/login").contentType("application/json").content(login))
            .andExpect(status().isUnauthorized());
        http.perform(post("/api/auth/login").contentType("application/json").content(login.replace("example1","example2")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.token").isString());
    }

    @Test
    void recoveryRotatesCodeAndRevokesSessions() throws Exception {
        String registration = REGISTRATION.replace("agent_1", "recover_me");
        var created = http.perform(post("/api/auth/register").contentType("application/json").content(registration))
            .andExpect(status().isCreated()).andReturn();
        var session = json.readTree(created.getResponse().getContentAsByteArray());
        String bearer = "Bearer " + session.get("token").asText();
        String code = session.get("recoveryCode").asText();
        var request = json.createObjectNode();
        request.put("login", "recover_me");
        request.put("recoveryCode", code);
        request.put("newPassword", "replacement1");
        request.put("confirmPassword", "replacement1");
        http.perform(post("/api/auth/recovery-code").header("Authorization", bearer)
            .contentType("application/json").content("{\"password\":\"wrong\"}")).andExpect(status().isBadRequest());
        var reset = http.perform(post("/api/auth/recover").contentType("application/json").content(request.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.recoveryCode").isString()).andReturn();
        String next = json.readTree(reset.getResponse().getContentAsByteArray()).get("recoveryCode").asText();
        assertNotEquals(code, next);
        http.perform(post("/api/auth/recover").contentType("application/json").content(request.toString()))
            .andExpect(status().isBadRequest());
        http.perform(get("/api/auth/me").header("Authorization", bearer)).andExpect(status().isUnauthorized());
        http.perform(post("/api/auth/login").contentType("application/json")
            .content("{\"login\":\"recover_me\",\"password\":\"replacement1\"}")).andExpect(status().isOk());
    }

    @Test
    void rejectsInvalidLoginAndMissingToken() throws Exception {
        http.perform(post("/api/auth/register").contentType("application/json").content(REGISTRATION.replace("agent_1","x")))
            .andExpect(status().isBadRequest());
        http.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
    }
    
    private ResultActions postJson(
            String endpoint, Object body, String jwt) throws Exception {
        var req = post("/api/auth/" + endpoint).contentType("application/json")
            .content(json.writeValueAsBytes(body));
        if (jwt != null) req.header("Authorization", "Bearer " + jwt);
        return http.perform(req);
    }

    private List<EmailDelivery.Letter> letters(String path) {
        return events.stream(EmailDelivery.Letter.class)
            .filter(letter -> letter.path().equals(path)).toList();
    }

    @Test
    void confirmedAddressCanResetExactlyOnce() throws Exception {
        var registration = (ObjectNode)
            json.readTree(REGISTRATION.replace("agent_1", "email_agent"));
        String address = "agent@example.org";
        registration.put("email", address);
        var created = postJson("register", registration, null).andExpect(status().isCreated());
        String jwt = json.readTree(created.andReturn().getResponse().getContentAsByteArray())
            .get("token").asText();
        var email = Map.of("email", address);
        var link = Map.of("token", letters("/email/verify").getFirst().token());
        postJson("email/request", email, null).andExpect(status().isAccepted());
        assertTrue(letters("/email/reset").isEmpty());
        postJson("email/verify", link, null).andExpect(status().isUnauthorized());
        var other = postJson("register", json.readTree(REGISTRATION.replace("agent_1","other_agent")), null)
            .andExpect(status().isCreated());
        String otherJwt = json.readTree(other.andReturn().getResponse().getContentAsByteArray())
            .get("token").asText();
        postJson("email/verify", link, otherJwt).andExpect(status().isBadRequest());
        postJson("email/verify", link, jwt).andExpect(status().isNoContent());
        postJson("email/verify", link, jwt).andExpect(status().isBadRequest());
        postJson("email/request", Map.of("email", "absent@example.org"), null)
            .andExpect(status().isAccepted());
        postJson("email/request", email, null).andExpect(status().isAccepted());
        postJson("email/request", email, null).andExpect(status().isAccepted());
        assertEquals(1, letters("/email/reset").size());
        var reset = Map.of("token", letters("/email/reset").getFirst().token(),
            "newPassword", "replacement1", "confirmPassword", "replacement1");
        postJson("email/reset", reset, null).andExpect(status().isOk())
            .andExpect(jsonPath("$.recoveryCode").isString());
        postJson("email/reset", reset, null).andExpect(status().isBadRequest());
        http.perform(get("/api/auth/me").header("Authorization", "Bearer " + jwt))
            .andExpect(status().isUnauthorized());
        postJson("login", Map.of("login", "email_agent", "password", "replacement1"), null)
            .andExpect(status().isOk());
    }

    @Test
    void existingAgentCanBindAndExpiredResetIsRejected() throws Exception {
        var created = postJson("register", json.readTree(REGISTRATION.replace("agent_1","bind_agent")), null)
            .andExpect(status().isCreated());
        String jwt = json.readTree(created.andReturn().getResponse().getContentAsByteArray())
            .get("token").asText();
        String address = "second@example.org";
        postJson("email/bind", Map.of("email",address,"password","wrong"),jwt)
            .andExpect(status().isBadRequest());
        var bind = Map.of("email",address,"password","example1");
        postJson("email/bind", bind, jwt).andExpect(status().isAccepted());
        postJson("email/bind", bind, jwt).andExpect(status().isTooManyRequests());
        var link = Map.of("token",letters("/email/verify").getFirst().token());
        postJson("email/verify", link, jwt).andExpect(status().isNoContent());
        postJson("email/request", Map.of("email",address), null).andExpect(status().isAccepted());
        db.sql("UPDATE agents SET reset_until=0 WHERE email=?").param(address).update();
        postJson("email/reset", Map.of("token",letters("/email/reset").getFirst().token(),
            "newPassword","replacement1","confirmPassword","replacement1"), null)
            .andExpect(status().isBadRequest());
    }

    @Test
    void disabledMailRollsBackRegistrationOnlyWhenEmailWasRequested() throws Exception {
        var local = new EmailDelivery(RestClient.builder(), "", "", "");
        try {
            var disabled = assertThrows(ResponseStatusException.class, local::requireEnabled);
            assertEquals(503, disabled.getStatusCode().value());
            org.mockito.Mockito.doThrow(disabled).when(delivery).requireEnabled();
            var registration = (ObjectNode) json.readTree(REGISTRATION.replace("agent_1", "local_agent"));
            registration.put("email", "local@example.org");
            postJson("register", registration, null).andExpect(status().isServiceUnavailable());
            registration.remove("email");
            postJson("register", registration, null).andExpect(status().isCreated());
            assertTrue(letters("/email/verify").isEmpty());
        } finally {
            local.stop();
        }
    }

    @Test
    void generatesExpectedProviderRequestWithoutExternalNetwork() {
        var builder = RestClient.builder();
        var provider = MockRestServiceServer.bindTo(builder).build();
        var mail = new EmailDelivery(builder, "test-only", "Buro <noreply@example.org>", "https://buro.example/");
        String token = "x".repeat(32);
        provider.expect(MockRestRequestMatchers.requestTo("https://api.resend.com/emails"))
            .andExpect(MockRestRequestMatchers.method(org.springframework.http.HttpMethod.POST))
            .andExpect(MockRestRequestMatchers.header("Authorization", "Bearer test-only"))
            .andExpect(MockRestRequestMatchers.jsonPath("$.to[0]").value("agent@example.org"))
            .andExpect(MockRestRequestMatchers.jsonPath("$.from").value("Buro <noreply@example.org>"))
            .andExpect(MockRestRequestMatchers.jsonPath("$.subject").value("Бюро — восстановление пароля"))
            .andExpect(MockRestRequestMatchers.jsonPath("$.text").value(containsString("https://buro.example/email/reset#" + token)))
            .andRespond(withSuccess());
        try {
            mail.afterCommit(new EmailDelivery.Letter("agent@example.org", "/email/reset", token));
            provider.verify(Duration.ofSeconds(3));
        } finally {
            mail.stop();
        }
    }
}
