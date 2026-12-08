package dev.jordi.senda.debt;

import dev.jordi.senda.TestcontainersConfiguration;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V37 turns the old debts (fixed amount + payments) into one ledger per person. Runs the
 * migrations up to V36 in a scratch schema, loads old-style data and checks the result.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DebtMigrationTest {

    private static final String SCHEMA = "debt_migration_check";

    @Autowired
    private DataSource dataSource;

    @AfterEach
    void dropSchema() {
        new JdbcTemplate(dataSource).execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
    }

    private Flyway flyway(String target) {
        return Flyway.configure().dataSource(dataSource).schemas(SCHEMA).target(target).load();
    }

    @Test
    void oldDebtsBecomeOneSignedLedgerPerPerson() {
        flyway("36").migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO " + SCHEMA + ".users (id, email, password_hash, name) VALUES (1, 'a@x.com', 'h', 'A')");
        // Rodrigo owed 19 (paid 5) and later 27 more, typed once with a different case
        jdbc.update("INSERT INTO " + SCHEMA + ".debts (id, user_id, direction, counterparty, concept, original_amount, date) "
                + "VALUES (1, 1, 'THEY_OWE_ME', 'Rodrigo', 'Cena', 19.00, '2026-11-02')");
        jdbc.update("INSERT INTO " + SCHEMA + ".debts (id, user_id, direction, counterparty, concept, original_amount, date) "
                + "VALUES (2, 1, 'THEY_OWE_ME', ' rodrigo', 'Concierto', 27.00, '2026-12-01')");
        jdbc.update("INSERT INTO " + SCHEMA + ".debt_payments (debt_id, user_id, amount, date, note) "
                + "VALUES (1, 1, 5.00, '2026-11-15', 'Bizum')");
        // The user owed Ana 100 and paid 30 back without a note
        jdbc.update("INSERT INTO " + SCHEMA + ".debts (id, user_id, direction, counterparty, concept, original_amount, date) "
                + "VALUES (3, 1, 'I_OWE', 'Ana', 'Préstamo', 100.00, '2026-10-01')");
        jdbc.update("INSERT INTO " + SCHEMA + ".debt_payments (debt_id, user_id, amount, date) VALUES (3, 1, 30.00, '2026-10-20')");

        flyway("37").migrate();

        List<Map<String, Object>> contacts = jdbc.queryForList(
                "SELECT c.name, sum(m.amount) AS balance, count(m.id) AS n FROM " + SCHEMA + ".debt_contacts c "
                        + "JOIN " + SCHEMA + ".debt_movements m ON m.contact_id = c.id GROUP BY c.name ORDER BY c.name");
        assertThat(contacts).hasSize(2);
        assertThat(contacts.get(0).get("name")).isEqualTo("Ana");
        assertThat(contacts.get(0).get("balance").toString()).isEqualTo("-70.00");
        assertThat(contacts.get(0).get("n")).isEqualTo(2L);
        assertThat(contacts.get(1).get("name")).isEqualTo("Rodrigo");
        assertThat(contacts.get(1).get("balance").toString()).isEqualTo("41.00");
        assertThat(contacts.get(1).get("n")).isEqualTo(3L);

        assertThat(jdbc.queryForList("SELECT note FROM " + SCHEMA + ".debt_movements ORDER BY date", String.class))
                .containsExactly("Préstamo", "Pago · Préstamo", "Cena", "Bizum", "Concierto");
        assertThat(jdbc.queryForObject("SELECT to_regclass('" + SCHEMA + ".debts') IS NULL", Boolean.class)).isTrue();
    }
}
