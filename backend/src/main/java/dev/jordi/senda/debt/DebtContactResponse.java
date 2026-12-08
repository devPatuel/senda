package dev.jordi.senda.debt;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * @param balance positive = the person owes the user, negative = the user owes them
 */
public record DebtContactResponse(
        Long id,
        String name,
        BigDecimal balance,
        LocalDate lastMovementDate,
        long movementCount,
        Instant createdAt) {
}
