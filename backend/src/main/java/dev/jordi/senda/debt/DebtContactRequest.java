package dev.jordi.senda.debt;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param firstMovement optional, only read on create: saved in the same transaction so a
 *                      failed movement never leaves an empty contact behind
 */
public record DebtContactRequest(
        @NotBlank @Size(max = 100) String name,
        @Valid DebtMovementRequest firstMovement) {
}
