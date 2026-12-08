package dev.jordi.senda.debt;

import dev.jordi.senda.common.CurrentUser;
import dev.jordi.senda.common.ErrorResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/debts")
public class DebtController {

    private final DebtService debtService;

    public DebtController(DebtService debtService) {
        this.debtService = debtService;
    }

    @GetMapping
    public List<DebtContactResponse> list() {
        return debtService.list(CurrentUser.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DebtContactResponse create(@Valid @RequestBody DebtContactRequest request) {
        return debtService.create(CurrentUser.id(), request);
    }

    @GetMapping("/{id}")
    public DebtContactResponse get(@PathVariable Long id) {
        return debtService.get(CurrentUser.id(), id);
    }

    @PutMapping("/{id}")
    public DebtContactResponse rename(@PathVariable Long id, @Valid @RequestBody DebtContactRequest request) {
        return debtService.rename(CurrentUser.id(), id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        debtService.delete(CurrentUser.id(), id);
    }

    // --- Movement sub-resource ---

    @PostMapping("/{id}/movements")
    @ResponseStatus(HttpStatus.CREATED)
    public DebtMovementResponse addMovement(@PathVariable Long id,
                                            @Valid @RequestBody DebtMovementRequest request) {
        return debtService.addMovement(CurrentUser.id(), id, request);
    }

    @GetMapping("/{id}/movements")
    public List<DebtMovementResponse> listMovements(@PathVariable Long id) {
        return debtService.listMovements(CurrentUser.id(), id);
    }

    @DeleteMapping("/{id}/movements/{movementId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteMovement(@PathVariable Long id, @PathVariable Long movementId) {
        debtService.deleteMovement(CurrentUser.id(), id, movementId);
    }

    /**
     * Controller-local handler: business-rule violations of this module map to
     * 400 Bad Request with a clear message.
     */
    @ExceptionHandler(InvalidDebtException.class)
    public ResponseEntity<ErrorResponse> handleInvalidDebt(InvalidDebtException ex) {
        return ResponseEntity.badRequest()
                .body(ErrorResponse.of(400, "Bad Request", ex.getMessage()));
    }
}
