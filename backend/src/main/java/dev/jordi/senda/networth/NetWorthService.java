package dev.jordi.senda.networth;

import dev.jordi.senda.account.AccountRepository;
import dev.jordi.senda.debt.DebtMovementRepository;
import dev.jordi.senda.investment.Holding;
import dev.jordi.senda.investment.HoldingRepository;
import dev.jordi.senda.investment.Nft;
import dev.jordi.senda.investment.NftRepository;
import dev.jordi.senda.space.SpaceAccess;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

@Service
public class NetWorthService {

    static final int MAX_HISTORY_DAYS = 3650;
    // The user's local zone: "today" must match the LocalDate of their transactions,
    // not the (possibly UTC) server clock.
    private static final ZoneId ZONE = ZoneId.of("Europe/Madrid");
    // Each member's net worth includes half of their couple spaces' account balances.
    private static final BigDecimal HALF = new BigDecimal("0.50");

    private final AccountRepository accountRepository;
    private final HoldingRepository holdingRepository;
    private final NftRepository nftRepository;
    private final DebtMovementRepository debtMovementRepository;
    private final NetWorthSnapshotRepository snapshotRepository;
    private final SpaceAccess spaceAccess;

    public NetWorthService(AccountRepository accountRepository,
                           HoldingRepository holdingRepository,
                           NftRepository nftRepository,
                           DebtMovementRepository debtMovementRepository,
                           NetWorthSnapshotRepository snapshotRepository,
                           SpaceAccess spaceAccess) {
        this.accountRepository = accountRepository;
        this.holdingRepository = holdingRepository;
        this.nftRepository = nftRepository;
        this.debtMovementRepository = debtMovementRepository;
        this.snapshotRepository = snapshotRepository;
        this.spaceAccess = spaceAccess;
    }

    @Transactional
    public NetWorthResponse calculate(Long userId) {
        BigDecimal liquid = calculateLiquid(userId);
        BigDecimal investmentsHoldings = calculateHoldings(userId);
        BigDecimal investmentsNfts = calculateNfts(userId);
        BigDecimal investments = investmentsHoldings.add(investmentsNfts).setScale(2, RoundingMode.HALF_UP);
        BigDecimal debtsInFavor = calculateDebts(userId, 1)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal debtsAgainst = calculateDebts(userId, -1)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal coupleShare = calculateCoupleShare(userId);

        BigDecimal net = liquid
                .add(investments)
                .add(coupleShare)
                .add(debtsInFavor)
                .subtract(debtsAgainst)
                .setScale(2, RoundingMode.HALF_UP);

        recordDailySnapshot(userId, net, liquid, investments, debtsInFavor, debtsAgainst, coupleShare);

        return new NetWorthResponse(
                liquid,
                investments,
                investmentsHoldings.setScale(2, RoundingMode.HALF_UP),
                investmentsNfts.setScale(2, RoundingMode.HALF_UP),
                debtsInFavor,
                debtsAgainst,
                net,
                coupleShare);
    }

    /**
     * Net-worth history for the last {@code days} days (oldest first). Each day
     * has at most one snapshot; days the user did not open the app are simply
     * absent from the series.
     */
    @Transactional(readOnly = true)
    public List<NetWorthHistoryPoint> history(Long userId, int days) {
        int bounded = Math.min(Math.max(days, 1), MAX_HISTORY_DAYS);
        LocalDate from = LocalDate.now(ZONE).minusDays(bounded - 1L);
        return snapshotRepository
                .findByUserIdAndSnapshotDateGreaterThanEqualOrderBySnapshotDateAsc(userId, from).stream()
                .map(s -> new NetWorthHistoryPoint(
                        s.getSnapshotDate(), s.getNet(), s.getLiquid(), s.getInvestments(),
                        s.getDebtsInFavor(), s.getDebtsAgainst(), s.getCoupleShare()))
                .toList();
    }

    /**
     * Persists today's snapshot once per day (lazy, scheduler-free). The insert is
     * idempotent ({@code ON CONFLICT DO NOTHING}), so a concurrent request on the
     * same day is a harmless no-op and never aborts this read transaction.
     */
    private void recordDailySnapshot(Long userId, BigDecimal net, BigDecimal liquid,
                                     BigDecimal investments, BigDecimal debtsInFavor, BigDecimal debtsAgainst,
                                     BigDecimal coupleShare) {
        snapshotRepository.insertIfAbsent(
                userId, LocalDate.now(ZONE), net, liquid, investments, debtsInFavor, debtsAgainst, coupleShare);
    }

    /**
     * Half of the balance of the accounts belonging to the user's ACTIVE couple
     * spaces. The other member independently adds their own 50%, so the total is
     * never double-counted; personal liquid already excludes couple accounts.
     */
    private BigDecimal calculateCoupleShare(Long userId) {
        List<Long> spaceIds = spaceAccess.activeSpaceIds(userId);
        if (spaceIds.isEmpty()) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal balance = accountRepository.sumActiveBalanceBySpaceIds(spaceIds);
        if (balance == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return balance.multiply(HALF).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal calculateLiquid(Long userId) {
        BigDecimal balance = accountRepository.sumActiveBalance(userId);
        // sumActiveBalance returns null when the user has no active accounts
        return (balance != null ? balance : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal calculateHoldings(Long userId) {
        List<Holding> holdings = holdingRepository.findByUserId(userId);
        return holdings.stream()
                .map(h -> {
                    BigDecimal price = h.getCurrentPrice();
                    // Holdings without a market price contribute 0 to net worth
                    if (price == null) return BigDecimal.ZERO;
                    return h.getQuantity().multiply(price);
                })
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal calculateNfts(Long userId) {
        List<Nft> nfts = nftRepository.findByUserId(userId);
        return nfts.stream()
                .map(Nft::getOurCurrentValue)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * Sum of the per-person balances with the given sign, as a positive amount:
     * {@code signum = 1} is what others owe the user, {@code -1} what the user owes.
     */
    private BigDecimal calculateDebts(Long userId, int signum) {
        return debtMovementRepository.balancesByUser(userId).stream()
                .filter(balance -> balance.signum() == signum)
                .map(BigDecimal::abs)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
