package dev.jordi.senda.debt;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * @param balanceAfter the contact's balance once this movement is applied (in date order)
 */
public record DebtMovementResponse(
        Long id,
        Long contactId,
        BigDecimal amount,
        LocalDate date,
        String note,
        BigDecimal balanceAfter,
        Instant createdAt) {
}
