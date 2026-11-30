package estate.core;

import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CoreTest {
    @Autowired MockMvc http;
    @Autowired JdbcClient db;
    private static final String PROPERTY = """
        {"address":"Дом 1","clientFullName":"Клиент","clientPhone":"123","comment":null}
        """;

    @Test
    void enforcesOwnershipAndDeleteRestriction() throws Exception {
        for (int id : new int[]{10, 20}) {
            db.sql("INSERT INTO agents (id, login, full_name, phone, password_hash, recovery_hash) VALUES (?, ?, 'Agent', '1', 'unused', 'unused')")
                .params(id, "test" + id).update();
        }
        var owner = jwt().jwt(t -> t.subject("10"));
        var other = jwt().jwt(t -> t.subject("20"));
        http.perform(post("/api/properties").with(owner).contentType("application/json").content(PROPERTY))
            .andExpect(status().isCreated());
        long id = db.sql("SELECT id FROM properties WHERE agent_id=10").query(Long.class).single();
        var deal = """
            {"propertyId":%d,"dealDate":"%s","commissionAmount":123.45,"clientFullName":"Клиент","clientPhone":"123"}
            """.formatted(id, LocalDate.now(ZoneOffset.UTC));
        http.perform(post("/api/deals").with(other).contentType("application/json").content(deal))
            .andExpect(status().isNotFound());
        http.perform(put("/api/properties/" + id).with(other).contentType("application/json").content(PROPERTY))
            .andExpect(status().isNotFound());
        http.perform(post("/api/deals").with(owner).contentType("application/json").content(deal.replace("123.45","-1")))
            .andExpect(status().isBadRequest());
        http.perform(post("/api/deals").with(owner).contentType("application/json").content(deal))
            .andExpect(status().isCreated());
        http.perform(get("/api/deals").with(other)).andExpect(jsonPath("$.length()").value(0));
        http.perform(get("/api/metrics").with(other)).andExpect(jsonPath("$.commission").value(0));
        http.perform(get("/api/metrics").with(owner)).andExpect(jsonPath("$.commission").value(123.45))
            .andExpect(jsonPath("$.monthDeals").value(1));
        http.perform(delete("/api/properties/" + id).with(owner)).andExpect(status().isConflict());
        long dealId = db.sql("SELECT id FROM deals WHERE agent_id=10").query(Long.class).single();
        http.perform(delete("/api/deals/" + dealId).with(other)).andExpect(status().isNotFound());
        http.perform(delete("/api/deals/" + dealId).with(owner)).andExpect(status().isNoContent());
        http.perform(delete("/api/properties/" + id).with(owner)).andExpect(status().isNoContent());
    }

    @Test
    void requiresToken() throws Exception {
        http.perform(get("/api/metrics")).andExpect(status().isUnauthorized());
    }
}
