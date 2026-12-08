package dev.jordi.senda.debt;

import dev.jordi.senda.common.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class DebtService {

    private final DebtContactRepository contactRepository;
    private final DebtMovementRepository movementRepository;

    public DebtService(DebtContactRepository contactRepository, DebtMovementRepository movementRepository) {
        this.contactRepository = contactRepository;
        this.movementRepository = movementRepository;
    }

    // -------------------------------------------------------------------------
    // Contacts
    // -------------------------------------------------------------------------

    /** Open balances first (largest first), then settled ones by latest activity. */
    @Transactional(readOnly = true)
    public List<DebtContactResponse> list(Long userId) {
        Map<Long, Object[]> summaries = new HashMap<>();
        for (Object[] row : movementRepository.summariesByUser(userId)) {
            summaries.put((Long) row[0], row);
        }
        return contactRepository.findByUserId(userId).stream()
                .map(c -> toResponse(c, summaries.get(c.getId())))
                .sorted(Comparator
                        .comparing((DebtContactResponse r) -> r.balance().signum() == 0)
                        .thenComparing(r -> r.balance().abs(), Comparator.reverseOrder())
                        .thenComparing(DebtContactResponse::lastMovementDate,
                                Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    @Transactional(readOnly = true)
    public DebtContactResponse get(Long userId, Long id) {
        return summarize(findOwned(userId, id));
    }

    @Transactional
    public DebtContactResponse create(Long userId, DebtContactRequest request) {
        String name = request.name().trim();
        ensureNameFree(userId, name, null);
        DebtContact contact = contactRepository.save(new DebtContact(userId, name));
        if (request.firstMovement() != null) {
            saveMovement(userId, contact.getId(), request.firstMovement());
        }
        return summarize(contact);
    }

    @Transactional
    public DebtContactResponse rename(Long userId, Long id, DebtContactRequest request) {
        DebtContact contact = findOwned(userId, id);
        String name = request.name().trim();
        ensureNameFree(userId, name, id);
        contact.setName(name);
        return summarize(contact);
    }

    @Transactional
    public void delete(Long userId, Long id) {
        // debt_movements cascade at DB level (ON DELETE CASCADE)
        contactRepository.delete(findOwned(userId, id));
    }

    // -------------------------------------------------------------------------
    // Movements
    // -------------------------------------------------------------------------

    /** Newest first, each with the balance it left. */
    @Transactional(readOnly = true)
    public List<DebtMovementResponse> listMovements(Long userId, Long contactId) {
        findOwned(userId, contactId);
        List<DebtMovementResponse> result = new ArrayList<>();
        BigDecimal running = BigDecimal.ZERO;
        for (DebtMovement m : movementRepository.findByContactIdAndUserIdOrderByDateAscIdAsc(contactId, userId)) {
            running = running.add(m.getAmount());
            result.add(toResponse(m, running));
        }
        return result.reversed();
    }

    @Transactional
    public DebtMovementResponse addMovement(Long userId, Long contactId, DebtMovementRequest request) {
        findOwned(userId, contactId);
        DebtMovement saved = saveMovement(userId, contactId, request);
        // The movement may be back-dated, so its balance comes from the ordered ledger
        return listMovements(userId, contactId).stream()
                .filter(m -> m.id().equals(saved.getId()))
                .findFirst()
                .orElseThrow();
    }

    @Transactional
    public void deleteMovement(Long userId, Long contactId, Long movementId) {
        findOwned(userId, contactId);
        DebtMovement movement = movementRepository.findByIdAndUserId(movementId, userId)
                .filter(m -> m.getContactId().equals(contactId))
                .orElseThrow(() -> new NotFoundException("Movement not found"));
        movementRepository.delete(movement);
    }

    // -------------------------------------------------------------------------
    // Internal helpers
    // -------------------------------------------------------------------------

    private DebtMovement saveMovement(Long userId, Long contactId, DebtMovementRequest request) {
        if (request.amount().signum() == 0) {
            throw new InvalidDebtException("Amount cannot be zero");
        }
        String note = request.note() == null || request.note().isBlank() ? null : request.note().trim();
        return movementRepository.save(
                new DebtMovement(contactId, userId, request.amount(), request.date(), note));
    }

    private void ensureNameFree(Long userId, String name, Long ownId) {
        contactRepository.findByUserIdAndNameIgnoreCase(userId, name)
                .filter(other -> !other.getId().equals(ownId))
                .ifPresent(other -> {
                    throw new InvalidDebtException("A contact with this name already exists");
                });
    }

    private DebtContact findOwned(Long userId, Long id) {
        // 404 (not 403) for another user's contact: do not reveal its existence
        return contactRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new NotFoundException("Debt contact not found"));
    }

    private DebtContactResponse summarize(DebtContact contact) {
        List<DebtMovement> movements =
                movementRepository.findByContactIdAndUserIdOrderByDateAscIdAsc(contact.getId(), contact.getUserId());
        BigDecimal balance = movements.stream().map(DebtMovement::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        LocalDate last = movements.isEmpty() ? null : movements.getLast().getDate();
        return new DebtContactResponse(contact.getId(), contact.getName(), balance, last,
                movements.size(), contact.getCreatedAt());
    }

    private static DebtContactResponse toResponse(DebtContact c, Object[] summary) {
        if (summary == null) {
            return new DebtContactResponse(c.getId(), c.getName(), BigDecimal.ZERO, null, 0, c.getCreatedAt());
        }
        return new DebtContactResponse(c.getId(), c.getName(), (BigDecimal) summary[1],
                (LocalDate) summary[2], ((Number) summary[3]).longValue(), c.getCreatedAt());
    }

    private static DebtMovementResponse toResponse(DebtMovement m, BigDecimal balanceAfter) {
        return new DebtMovementResponse(m.getId(), m.getContactId(), m.getAmount(), m.getDate(),
                m.getNote(), balanceAfter, m.getCreatedAt());
    }
}
