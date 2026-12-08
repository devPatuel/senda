package dev.jordi.senda.networth;

import dev.jordi.senda.account.AccountRepository;
import dev.jordi.senda.debt.DebtMovementRepository;
import dev.jordi.senda.investment.Holding;
import dev.jordi.senda.investment.HoldingRepository;
import dev.jordi.senda.investment.Nft;
import dev.jordi.senda.investment.NftRepository;
import dev.jordi.senda.space.SpaceAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NetWorthServiceTest {

    private static final Long USER_ID = 1L;

    @Mock
    private AccountRepository accountRepository;
    @Mock
    private HoldingRepository holdingRepository;
    @Mock
    private NftRepository nftRepository;
    @Mock
    private DebtMovementRepository debtMovementRepository;
    @Mock
    private NetWorthSnapshotRepository snapshotRepository;
    @Mock
    private SpaceAccess spaceAccess;

    private NetWorthService service;

    @BeforeEach
    void setUp() {
        service = new NetWorthService(
                accountRepository, holdingRepository, nftRepository,
                debtMovementRepository, snapshotRepository, spaceAccess);
        // Default: no couple spaces, so coupleShare is 0 and existing net values stand.
        // Tests that exercise spaces override this stub.
        lenient().when(spaceAccess.activeSpaceIds(USER_ID)).thenReturn(List.of());
    }

    // --- helpers ---

    private static Holding holding(Long id, String quantity, String price) {
        Holding h = new Holding(USER_ID, null, "SYM", "Name",
                new BigDecimal(quantity), new BigDecimal("100.00"));
        ReflectionTestUtils.setField(h, "id", id);
        if (price != null) {
            h.setCurrentPrice(new BigDecimal(price));
        }
        return h;
    }

    private static Nft nft(Long id, String ourCurrentValue) {
        Nft n = new Nft(USER_ID, "NFT", "Collection", "ETH",
                new BigDecimal("1.0"), new BigDecimal("1000.00"),
                new BigDecimal(ourCurrentValue), null);
        ReflectionTestUtils.setField(n, "id", id);
        return n;
    }

    // --- full scenario ---

    @Test
    void calculatesNetWorthWithAllComponents() {
        // Liquid: 3000.00
        when(accountRepository.sumActiveBalance(USER_ID)).thenReturn(new BigDecimal("3000.00"));

        // Holdings: BTC 2 units @ 20000 = 40000; ETH 5 units with no price -> 0
        Holding btc = holding(1L, "2", "20000");
        Holding eth = holding(2L, "5", null);
        when(holdingRepository.findByUserId(USER_ID)).thenReturn(List.of(btc, eth));

        // NFTs: one at 500.00
        when(nftRepository.findByUserId(USER_ID)).thenReturn(List.of(nft(1L, "500.00")));

        // Per-person balances: Laura owes 150, I owe the bank 700, Pau is settled
        when(debtMovementRepository.balancesByUser(USER_ID)).thenReturn(List.of(
                new BigDecimal("150.00"), new BigDecimal("-700.00"), BigDecimal.ZERO));

        NetWorthResponse result = service.calculate(USER_ID);

        // liquid = 3000.00
        assertThat(result.liquid()).isEqualByComparingTo("3000.00");
        // holdings = 2 * 20000 = 40000
        assertThat(result.investmentsHoldings()).isEqualByComparingTo("40000.00");
        // nfts = 500
        assertThat(result.investmentsNfts()).isEqualByComparingTo("500.00");
        // investments = 40500
        assertThat(result.investments()).isEqualByComparingTo("40500.00");
        // debts in favor = 150
        assertThat(result.debtsInFavor()).isEqualByComparingTo("150.00");
        // debts against = 700
        assertThat(result.debtsAgainst()).isEqualByComparingTo("700.00");
        // net = 3000 + 40500 + 150 - 700 = 42950
        assertThat(result.net()).isEqualByComparingTo("42950.00");
        // structural invariant
        assertThat(result.net()).isEqualByComparingTo(
                result.liquid()
                        .add(result.investments())
                        .add(result.debtsInFavor())
                        .subtract(result.debtsAgainst()));
    }

    @Test
    void holdingWithoutPriceCountsAsZero() {
        when(accountRepository.sumActiveBalance(USER_ID)).thenReturn(BigDecimal.ZERO);
        when(holdingRepository.findByUserId(USER_ID)).thenReturn(List.of(holding(1L, "10", null)));
        when(nftRepository.findByUserId(USER_ID)).thenReturn(List.of());

        NetWorthResponse result = service.calculate(USER_ID);

        assertThat(result.investmentsHoldings()).isEqualByComparingTo("0.00");
        assertThat(result.investments()).isEqualByComparingTo("0.00");
    }

    @Test
    void balancesSplitBySignIntoInFavorAndAgainst() {
        when(accountRepository.sumActiveBalance(USER_ID)).thenReturn(BigDecimal.ZERO);
        when(holdingRepository.findByUserId(USER_ID)).thenReturn(List.of());
        when(nftRepository.findByUserId(USER_ID)).thenReturn(List.of());
        // Two people owe me, one I owe after they paid me more than they owed
        when(debtMovementRepository.balancesByUser(USER_ID)).thenReturn(List.of(
                new BigDecimal("41.00"), new BigDecimal("9.00"), new BigDecimal("-3.50")));

        NetWorthResponse result = service.calculate(USER_ID);

        assertThat(result.debtsInFavor()).isEqualByComparingTo("50.00");
        assertThat(result.debtsAgainst()).isEqualByComparingTo("3.50");
        assertThat(result.net()).isEqualByComparingTo("46.50");
    }

    // --- all-empty scenario ---

    @Test
    void allEmptyReturnsAllZeros() {
        when(accountRepository.sumActiveBalance(USER_ID)).thenReturn(null);
        when(holdingRepository.findByUserId(USER_ID)).thenReturn(List.of());
        when(nftRepository.findByUserId(USER_ID)).thenReturn(List.of());

        NetWorthResponse result = service.calculate(USER_ID);

        assertThat(result.liquid()).isEqualByComparingTo("0.00");
        assertThat(result.investments()).isEqualByComparingTo("0.00");
        assertThat(result.investmentsHoldings()).isEqualByComparingTo("0.00");
        assertThat(result.investmentsNfts()).isEqualByComparingTo("0.00");
        assertThat(result.debtsInFavor()).isEqualByComparingTo("0.00");
        assertThat(result.debtsAgainst()).isEqualByComparingTo("0.00");
        assertThat(result.net()).isEqualByComparingTo("0.00");
    }

    // --- couple share ---

    @Test
    void coupleShareIsHalfOfActiveSpaceAccountBalances() {
        // No personal assets, one space with 1000 active balance -> coupleShare 500
        when(accountRepository.sumActiveBalance(USER_ID)).thenReturn(null);
        when(holdingRepository.findByUserId(USER_ID)).thenReturn(List.of());
        when(nftRepository.findByUserId(USER_ID)).thenReturn(List.of());
        when(spaceAccess.activeSpaceIds(USER_ID)).thenReturn(List.of(7L));
        when(accountRepository.sumActiveBalanceBySpaceIds(List.of(7L))).thenReturn(new BigDecimal("1000.00"));

        NetWorthResponse response = service.calculate(USER_ID);

        assertThat(response.coupleShare()).isEqualByComparingTo("500.00");
        assertThat(response.net()).isEqualByComparingTo("500.00");
    }

    @Test
    void coupleShareIsZeroWhenUserHasNoSpaces() {
        when(accountRepository.sumActiveBalance(USER_ID)).thenReturn(new BigDecimal("200.00"));
        when(holdingRepository.findByUserId(USER_ID)).thenReturn(List.of());
        when(nftRepository.findByUserId(USER_ID)).thenReturn(List.of());
        when(spaceAccess.activeSpaceIds(USER_ID)).thenReturn(List.of());

        NetWorthResponse response = service.calculate(USER_ID);

        assertThat(response.coupleShare()).isEqualByComparingTo("0.00");
        assertThat(response.net()).isEqualByComparingTo("200.00");
        // No aggregate query when there are no spaces
        verify(accountRepository, never()).sumActiveBalanceBySpaceIds(any());
    }
}
