package dev.jordi.senda.debt;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface DebtMovementRepository extends JpaRepository<DebtMovement, Long> {

    /** Oldest first, so the running balance can be accumulated in order. */
    List<DebtMovement> findByContactIdAndUserIdOrderByDateAscIdAsc(Long contactId, Long userId);

    Optional<DebtMovement> findByIdAndUserId(Long id, Long userId);

    /**
     * Per-contact totals for one user in a single query (no N+1). Each row is
     * {@code [contactId, balance, lastDate, count]}; contacts without movements are absent.
     */
    @Query("select m.contactId, sum(m.amount), max(m.date), count(m) from DebtMovement m "
            + "where m.userId = :userId group by m.contactId")
    List<Object[]> summariesByUser(@Param("userId") Long userId);

    /** Balance of every contact of the user that has movements. */
    @Query("select sum(m.amount) from DebtMovement m where m.userId = :userId group by m.contactId")
    List<BigDecimal> balancesByUser(@Param("userId") Long userId);
}
