package dev.jordi.senda.debt;

import dev.jordi.senda.common.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DebtServiceTest {

    private static final Long USER_ID = 1L;
    private static final LocalDate DAY = LocalDate.of(2026, 11, 2);

    @Mock
    private DebtContactRepository contactRepository;
    @Mock
    private DebtMovementRepository movementRepository;

    private DebtService service;

    @BeforeEach
    void setUp() {
        service = new DebtService(contactRepository, movementRepository);
    }

    private static DebtContact contact(Long id, String name) {
        DebtContact c = new DebtContact(USER_ID, name);
        ReflectionTestUtils.setField(c, "id", id);
        return c;
    }

    private static DebtMovement movement(Long id, Long contactId, String amount, LocalDate date) {
        DebtMovement m = new DebtMovement(contactId, USER_ID, new BigDecimal(amount), date, null);
        ReflectionTestUtils.setField(m, "id", id);
        return m;
    }

    @Test
    void createRejectsANameAlreadyInUseIgnoringCase() {
        when(contactRepository.findByUserIdAndNameIgnoreCase(USER_ID, "rodrigo"))
                .thenReturn(Optional.of(contact(5L, "Rodrigo")));

        assertThatThrownBy(() -> service.create(USER_ID, new DebtContactRequest(" rodrigo ", null)))
                .isInstanceOf(InvalidDebtException.class);
        verify(contactRepository, never()).save(any());
    }

    @Test
    void createWithZeroFirstMovementIsRejected() {
        when(contactRepository.save(any())).thenAnswer(inv -> {
            DebtContact c = inv.getArgument(0);
            ReflectionTestUtils.setField(c, "id", 7L);
            return c;
        });

        assertThatThrownBy(() -> service.create(USER_ID, new DebtContactRequest("Rodrigo",
                new DebtMovementRequest(BigDecimal.ZERO, DAY, null))))
                .isInstanceOf(InvalidDebtException.class);
        verify(movementRepository, never()).save(any());
    }

    @Test
    void renameToItsOwnNameInOtherCaseIsAllowed() {
        DebtContact rodrigo = contact(5L, "rodrigo");
        when(contactRepository.findByIdAndUserId(5L, USER_ID)).thenReturn(Optional.of(rodrigo));
        when(contactRepository.findByUserIdAndNameIgnoreCase(USER_ID, "Rodrigo")).thenReturn(Optional.of(rodrigo));

        DebtContactResponse r = service.rename(USER_ID, 5L, new DebtContactRequest("Rodrigo", null));

        assertThat(r.name()).isEqualTo("Rodrigo");
    }

    @Test
    void movementsComeNewestFirstWithTheBalanceEachOneLeft() {
        when(contactRepository.findByIdAndUserId(5L, USER_ID)).thenReturn(Optional.of(contact(5L, "Rodrigo")));
        when(movementRepository.findByContactIdAndUserIdOrderByDateAscIdAsc(5L, USER_ID)).thenReturn(List.of(
                movement(1L, 5L, "19.00", DAY),
                movement(2L, 5L, "-5.00", DAY.plusDays(13)),
                movement(3L, 5L, "27.00", DAY.plusDays(36))));

        List<DebtMovementResponse> list = service.listMovements(USER_ID, 5L);

        assertThat(list).extracting(DebtMovementResponse::id).containsExactly(3L, 2L, 1L);
        assertThat(list).extracting(DebtMovementResponse::balanceAfter)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("41.00"), new BigDecimal("14.00"), new BigDecimal("19.00"));
    }

    @Test
    void listPutsOpenBalancesFirstLargestFirstAndSettledLast() {
        when(contactRepository.findByUserId(USER_ID)).thenReturn(List.of(
                contact(1L, "Saldada"), contact(2L, "Pequeña"), contact(3L, "Le debo"), contact(4L, "Vacía")));
        when(movementRepository.summariesByUser(USER_ID)).thenReturn(List.of(
                new Object[]{1L, new BigDecimal("0.00"), DAY, 2L},
                new Object[]{2L, new BigDecimal("10.00"), DAY, 1L},
                new Object[]{3L, new BigDecimal("-80.00"), DAY, 1L}));

        List<DebtContactResponse> list = service.list(USER_ID);

        assertThat(list).extracting(DebtContactResponse::name)
                .containsExactly("Le debo", "Pequeña", "Saldada", "Vacía");
        assertThat(list.get(3).movementCount()).isZero();
    }

    @Test
    void deletingAMovementOfAnotherContactIsNotFound() {
        when(contactRepository.findByIdAndUserId(5L, USER_ID)).thenReturn(Optional.of(contact(5L, "Rodrigo")));
        when(movementRepository.findByIdAndUserId(9L, USER_ID)).thenReturn(Optional.of(movement(9L, 6L, "3.00", DAY)));

        assertThatThrownBy(() -> service.deleteMovement(USER_ID, 5L, 9L)).isInstanceOf(NotFoundException.class);
        verify(movementRepository, never()).delete(any());
    }

    @Test
    void foreignContactIsNotFound() {
        when(contactRepository.findByIdAndUserId(5L, USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.listMovements(USER_ID, 5L)).isInstanceOf(NotFoundException.class);
    }
}
