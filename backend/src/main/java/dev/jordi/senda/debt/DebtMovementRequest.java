package dev.jordi.senda.debt;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * @param amount signed: positive = the person owes more, negative = the person pays
 *               (or the user owes more). Zero is rejected by the service.
 */
public record DebtMovementRequest(
        @NotNull @Digits(integer = 12, fraction = 2) BigDecimal amount,
        @NotNull LocalDate date,
        @Size(max = 255) String note) {
}
