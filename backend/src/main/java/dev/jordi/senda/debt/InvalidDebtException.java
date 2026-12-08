package dev.jordi.senda.debt;

/**
 * Business-rule violation that maps to 400 Bad Request (e.g. a zero amount, or a
 * contact name already in use).
 * Handled locally in {@link DebtController}.
 */
public class InvalidDebtException extends RuntimeException {

    public InvalidDebtException(String message) {
        super(message);
    }
}
