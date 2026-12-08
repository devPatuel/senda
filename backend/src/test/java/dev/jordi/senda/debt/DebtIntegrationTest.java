package dev.jordi.senda.debt;

import com.jayway.jsonpath.JsonPath;
import dev.jordi.senda.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class DebtIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    private String tokenA;
    private String tokenB;

    @BeforeEach
    void registerUsers() throws Exception {
        tokenA = register("debt_usera@example.com", "Debt User A");
        tokenB = register("debt_userb@example.com", "Debt User B");
    }

    private String register(String email, String name) throws Exception {
        String body = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "password123", "name": "%s"}
                                """.formatted(email, name)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    private long createContact(String token, String name) throws Exception {
        String body = mockMvc.perform(post("/api/debts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "%s"}
                                """.formatted(name)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private long addMovement(String token, long contactId, String amount, String date) throws Exception {
        String body = mockMvc.perform(post("/api/debts/" + contactId + "/movements")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount": %s, "date": "%s", "note": "x"}
                                """.formatted(amount, date)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    @Test
    void aRunningLedgerKeepsOneBalancePerPerson() throws Exception {
        long rodrigo = createContact(tokenA, "Rodrigo");
        addMovement(tokenA, rodrigo, "19.00", "2026-11-02");
        addMovement(tokenA, rodrigo, "-5.00", "2026-11-15");
        addMovement(tokenA, rodrigo, "27.00", "2026-12-08");

        mockMvc.perform(get("/api/debts/" + rodrigo).header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(41.00))
                .andExpect(jsonPath("$.movementCount").value(3))
                .andExpect(jsonPath("$.lastMovementDate").value("2026-12-08"));

        mockMvc.perform(get("/api/debts/" + rodrigo + "/movements").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].amount").value(27.00))
                .andExpect(jsonPath("$[0].balanceAfter").value(41.00))
                .andExpect(jsonPath("$[2].balanceAfter").value(19.00));
    }

    @Test
    void theBalanceCanCrossToTheOtherSide() throws Exception {
        long ana = createContact(tokenA, "Ana");
        addMovement(tokenA, ana, "10.00", "2026-11-01");
        long overpay = addMovement(tokenA, ana, "-25.00", "2026-11-05");

        mockMvc.perform(get("/api/debts").header("Authorization", "Bearer " + tokenA))
                .andExpect(jsonPath("$[0].balance").value(-15.00));

        mockMvc.perform(delete("/api/debts/" + ana + "/movements/" + overpay)
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/debts/" + ana).header("Authorization", "Bearer " + tokenA))
                .andExpect(jsonPath("$.balance").value(10.00));
    }

    @Test
    void createWithAFirstMovementAndRejectDuplicatesOrZero() throws Exception {
        mockMvc.perform(post("/api/debts")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Pau", "firstMovement": {"amount": 12.50, "date": "2026-12-01", "note": "Cine"}}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.balance").value(12.50))
                .andExpect(jsonPath("$.movementCount").value(1));

        mockMvc.perform(post("/api/debts")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "pau"}
                                """))
                .andExpect(status().isBadRequest());

        long marta = createContact(tokenA, "Marta");
        mockMvc.perform(post("/api/debts/" + marta + "/movements")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount": 0, "date": "2026-12-01"}
                                """))
                .andExpect(status().isBadRequest());

        // The same name is free for another user
        createContact(tokenB, "Pau");
    }

    @Test
    void renameAndDeleteTheContactWithItsMovements() throws Exception {
        long id = createContact(tokenA, "Rodri");
        addMovement(tokenA, id, "8.00", "2026-12-01");

        mockMvc.perform(put("/api/debts/" + id)
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Rodrigo"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Rodrigo"))
                .andExpect(jsonPath("$.balance").value(8.00));

        mockMvc.perform(delete("/api/debts/" + id).header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/debts").header("Authorization", "Bearer " + tokenA))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void userBCannotSeeOrTouchUserAContacts() throws Exception {
        long idA = createContact(tokenA, "Carlos");
        long movA = addMovement(tokenA, idA, "200.00", "2026-06-01");

        mockMvc.perform(get("/api/debts").header("Authorization", "Bearer " + tokenB))
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(get("/api/debts/" + idA).header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/debts/" + idA + "/movements").header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/debts/" + idA)
                        .header("Authorization", "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Hack\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/debts/" + idA + "/movements")
                        .header("Authorization", "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 5, \"date\": \"2026-06-02\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/debts/" + idA + "/movements/" + movA).header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/debts/" + idA).header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        // B's own contact cannot reach A's movement either
        long idB = createContact(tokenB, "Otro");
        mockMvc.perform(delete("/api/debts/" + idB + "/movements/" + movA).header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/debts/" + idA).header("Authorization", "Bearer " + tokenA))
                .andExpect(jsonPath("$.name").value("Carlos"))
                .andExpect(jsonPath("$.balance").value(200.00));
    }
}
