package dev.jordi.senda.debt;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DebtContactRepository extends JpaRepository<DebtContact, Long> {

    List<DebtContact> findByUserId(Long userId);

    Optional<DebtContact> findByIdAndUserId(Long id, Long userId);

    Optional<DebtContact> findByUserIdAndNameIgnoreCase(Long userId, String name);
}
