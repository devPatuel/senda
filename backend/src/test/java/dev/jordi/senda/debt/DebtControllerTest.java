package dev.jordi.senda.debt;

import dev.jordi.senda.user.UserRepository;
import dev.jordi.senda.common.GlobalExceptionHandler;
import dev.jordi.senda.common.JwtAuthFilter;
import dev.jordi.senda.apitoken.ApiTokenService;
import dev.jordi.senda.common.JwtService;
import dev.jordi.senda.common.NotFoundException;
import dev.jordi.senda.common.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(DebtController.class)
@Import({SecurityConfig.class, JwtAuthFilter.class, JwtService.class, GlobalExceptionHandler.class})
class DebtControllerTest {

    @MockitoBean
    private ApiTokenService apiTokenService;

    @MockitoBean
    private UserRepository userRepository;

    private static final Long USER_ID = 1L;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private DebtService debtService;

    private String bearer;

    @BeforeEach
    void setUp() {
        // The filter checks the token version against the stored one
        when(userRepository.findTokenVersionById(USER_ID)).thenReturn(Optional.of(0));
        bearer = "Bearer " + jwtService.generateToken(USER_ID);
    }

    private static final DebtContactResponse SAMPLE_CONTACT = new DebtContactResponse(
            10L, "Rodrigo", new BigDecimal("41.00"), LocalDate.of(2026, 12, 8), 3,
            Instant.parse("2026-11-02T12:00:00Z"));

    private static final DebtMovementResponse SAMPLE_MOVEMENT = new DebtMovementResponse(
            1L, 10L, new BigDecimal("-5.00"), LocalDate.of(2026, 11, 15), "Bizum",
            new BigDecimal("14.00"), Instant.parse("2026-11-15T10:00:00Z"));

    @Test
    void requestWithoutTokenReturns401() throws Exception {
        mockMvc.perform(get("/api/debts"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void postWithoutNameReturns400WithFieldError() throws Exception {
        mockMvc.perform(post("/api/debts")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.name").exists());
    }

    @Test
    void postWithAnInvalidFirstMovementReturns400() throws Exception {
        mockMvc.perform(post("/api/debts")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Rodrigo", "firstMovement": {"note": "x"}}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors['firstMovement.amount']").exists())
                .andExpect(jsonPath("$.fieldErrors['firstMovement.date']").exists());
    }

    @Test
    void postValidReturns201WithBalance() throws Exception {
        when(debtService.create(eq(USER_ID), any())).thenReturn(SAMPLE_CONTACT);

        mockMvc.perform(post("/api/debts")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Rodrigo", "firstMovement": {"amount": 19.00, "date": "2026-11-02"}}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Rodrigo"))
                .andExpect(jsonPath("$.balance").value(41.00))
                .andExpect(jsonPath("$.movementCount").value(3));
    }

    @Test
    void duplicateNameReturns400WithMessage() throws Exception {
        when(debtService.create(eq(USER_ID), any()))
                .thenThrow(new InvalidDebtException("A contact with this name already exists"));

        mockMvc.perform(post("/api/debts")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Rodrigo\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A contact with this name already exists"));
    }

    @Test
    void listReturnsContacts() throws Exception {
        when(debtService.list(USER_ID)).thenReturn(List.of(SAMPLE_CONTACT));

        mockMvc.perform(get("/api/debts").header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(10));
    }

    @Test
    void getForeignContactReturns404() throws Exception {
        when(debtService.get(USER_ID, 99L)).thenThrow(new NotFoundException("Debt contact not found"));

        mockMvc.perform(get("/api/debts/99").header("Authorization", bearer))
                .andExpect(status().isNotFound());
    }

    @Test
    void putRenamesAndReturns200() throws Exception {
        when(debtService.rename(eq(USER_ID), eq(10L), any())).thenReturn(SAMPLE_CONTACT);

        mockMvc.perform(put("/api/debts/10")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Rodrigo\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Rodrigo"));
    }

    @Test
    void deleteReturns204() throws Exception {
        mockMvc.perform(delete("/api/debts/10").header("Authorization", bearer))
                .andExpect(status().isNoContent());
        verify(debtService).delete(USER_ID, 10L);
    }

    @Test
    void addMovementAcceptsANegativeAmount() throws Exception {
        when(debtService.addMovement(eq(USER_ID), eq(10L), any())).thenReturn(SAMPLE_MOVEMENT);

        mockMvc.perform(post("/api/debts/10/movements")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount": -5.00, "date": "2026-11-15", "note": "Bizum"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value(-5.00))
                .andExpect(jsonPath("$.balanceAfter").value(14.00));
    }

    @Test
    void addMovementWithTooManyDecimalsReturns400() throws Exception {
        mockMvc.perform(post("/api/debts/10/movements")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 1.234, \"date\": \"2026-11-15\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.amount").exists());
    }

    @Test
    void listMovementsReturnsTheLedger() throws Exception {
        when(debtService.listMovements(USER_ID, 10L)).thenReturn(List.of(SAMPLE_MOVEMENT));

        mockMvc.perform(get("/api/debts/10/movements").header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].note").value("Bizum"));
    }

    @Test
    void deleteForeignMovementReturns404() throws Exception {
        doThrow(new NotFoundException("Movement not found")).when(debtService).deleteMovement(USER_ID, 10L, 5L);

        mockMvc.perform(delete("/api/debts/10/movements/5").header("Authorization", bearer))
                .andExpect(status().isNotFound());
    }
}
