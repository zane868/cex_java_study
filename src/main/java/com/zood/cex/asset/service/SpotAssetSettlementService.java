package com.zood.cex.asset.service;

import com.zood.cex.matching.domain.Order;
import com.zood.cex.matching.domain.OrderStatus;
import com.zood.cex.matching.domain.OrderType;
import com.zood.cex.matching.domain.Side;
import com.zood.cex.matching.domain.Trade;
import com.zood.cex.matching.service.SpotSettlementGateway;
import com.zood.cex.matching.vo.MatchResult;
import com.zood.cex.matching.vo.OrderRequest;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class SpotAssetSettlementService implements SpotSettlementGateway {
    private static final Logger LOGGER = LoggerFactory.getLogger(SpotAssetSettlementService.class);
    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public void reserve(String providerUserId, OrderRequest request, BigDecimal marketBuyQuote) {
        Long userId = internalUserId(providerUserId);
        if (userId == null) {
            throw new IllegalArgumentException("authenticated user is not initialized");
        }
        TradingPair pair = tradingPair(request.symbol());
        AssetLocation lockedAsset = request.side() == Side.SELL
                ? assetLocation(pair.baseAsset())
                : assetLocation(pair.quoteAsset());
        BigDecimal lockedAmount = reservationAmount(request, marketBuyQuote);

        List<Integer> inserted = jdbcTemplate.query("""
                        insert into spot_order_reservations(
                            user_id, client_order_id, symbol, side, base_asset, quote_asset,
                            locked_asset, locked_chain, locked_network,
                            reserved_amount, remaining_amount, status
                        )
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'OPEN')
                        on conflict(user_id, client_order_id) do nothing
                        returning 1
                        """,
                (rs, rowNum) -> rs.getInt(1),
                userId,
                request.clientOrderId(),
                request.symbol(),
                request.side().name(),
                pair.baseAsset(),
                pair.quoteAsset(),
                lockedAsset.asset(),
                lockedAsset.chain(),
                lockedAsset.network(),
                lockedAmount,
                lockedAmount
        );
        if (inserted.isEmpty()) {
            return;
        }

        ensureAccount(userId, lockedAsset);
        int updated = jdbcTemplate.update("""
                        update user_asset_accounts
                           set available = available - ?,
                               frozen = frozen + ?,
                               updated_at = now()
                         where user_id = ?
                           and asset = ?
                           and chain = ?
                           and network = ?
                           and available >= ?
                        """,
                lockedAmount,
                lockedAmount,
                userId,
                lockedAsset.asset(),
                lockedAsset.chain(),
                lockedAsset.network(),
                lockedAmount
        );
        if (updated != 1) {
            throw new IllegalArgumentException("insufficient " + lockedAsset.asset() + " available balance");
        }
    }

    @Transactional
    public void releaseReservation(String providerUserId, String clientOrderId) {
        Long userId = internalUserId(providerUserId);
        if (userId != null) {
            releaseInternal(userId, clientOrderId);
        }
    }

    public TradingActivity tradingActivity(String providerUserId, String symbol, int limit) {
        Long userId = internalUserId(providerUserId);
        if (userId == null) {
            throw new IllegalArgumentException("authenticated user is not initialized");
        }
        String normalizedSymbol = symbol == null || symbol.isBlank()
                ? null
                : symbol.trim().toUpperCase(Locale.ROOT);
        int boundedLimit = Math.max(1, Math.min(200, limit));

        List<SpotPosition> positions = jdbcTemplate.query("""
                        select asset, chain, network, available, frozen, updated_at
                        from user_asset_accounts
                        where user_id = ?
                          and (available <> 0 or frozen <> 0)
                        order by asset, chain, network
                        """,
                (rs, rowNum) -> new SpotPosition(
                        rs.getString("asset"),
                        rs.getString("chain"),
                        rs.getString("network"),
                        rs.getBigDecimal("available").toPlainString(),
                        rs.getBigDecimal("frozen").toPlainString(),
                        rs.getTimestamp("updated_at").toInstant()
                ),
                userId
        );

        List<ActivityOrder> orders = jdbcTemplate.query("""
                        select reservation.client_order_id,
                               reservation.symbol,
                               reservation.side,
                               reservation.locked_asset,
                               reservation.reserved_amount,
                               reservation.remaining_amount,
                               coalesce(sum(settlement.trade_quantity), 0) as filled_quantity,
                               coalesce(sum(abs(settlement.quote_delta)), 0) as filled_quote,
                               case
                                   when reservation.status = 'OPEN' and reservation.remaining_amount > 0 then 'OPEN'
                                   when count(settlement.settlement_key) > 0 then 'FILLED'
                                   else reservation.status
                               end as display_status,
                               reservation.created_at,
                               reservation.updated_at
                        from spot_order_reservations reservation
                        left join spot_asset_settlements settlement
                          on settlement.reservation_id = reservation.id
                        where reservation.user_id = ?
                          and (cast(? as text) is null or reservation.symbol = ?)
                        group by reservation.id
                        order by reservation.created_at desc
                        limit ?
                        """,
                (rs, rowNum) -> new ActivityOrder(
                        rs.getString("client_order_id"),
                        rs.getString("symbol"),
                        rs.getString("side"),
                        rs.getString("locked_asset"),
                        rs.getBigDecimal("reserved_amount").toPlainString(),
                        rs.getBigDecimal("remaining_amount").toPlainString(),
                        rs.getBigDecimal("filled_quantity").toPlainString(),
                        rs.getBigDecimal("filled_quote").toPlainString(),
                        rs.getString("display_status"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("updated_at").toInstant()
                ),
                userId,
                normalizedSymbol,
                normalizedSymbol,
                boundedLimit
        );

        List<SettlementTrade> trades = jdbcTemplate.query("""
                        select settlement_key, client_order_id, symbol, side, liquidity_role,
                               trade_price, trade_quantity, base_delta, quote_delta, created_at
                        from spot_asset_settlements
                        where user_id = ?
                          and (cast(? as text) is null or symbol = ?)
                        order by created_at desc
                        limit ?
                        """,
                (rs, rowNum) -> new SettlementTrade(
                        rs.getString("settlement_key"),
                        rs.getString("client_order_id"),
                        rs.getString("symbol"),
                        rs.getString("side"),
                        rs.getString("liquidity_role"),
                        rs.getBigDecimal("trade_price").toPlainString(),
                        rs.getBigDecimal("trade_quantity").toPlainString(),
                        rs.getBigDecimal("base_delta").toPlainString(),
                        rs.getBigDecimal("quote_delta").toPlainString(),
                        rs.getTimestamp("created_at").toInstant()
                ),
                userId,
                normalizedSymbol,
                normalizedSymbol,
                boundedLimit
        );

        List<FundFlow> fundFlows = jdbcTemplate.query("""
                        select flow_type, asset, amount, reference, status, created_at
                        from (
                            select 'DEPOSIT' as flow_type,
                                   asset,
                                   amount,
                                   tx_hash as reference,
                                   status,
                                   coalesce(credited_at, created_at) as created_at
                            from chain_deposits
                            where user_id = ?
                            union all
                            select 'TRADE_BASE' as flow_type,
                                   split_part(symbol, '-', 1) as asset,
                                   base_delta as amount,
                                   settlement_key as reference,
                                   'SETTLED' as status,
                                   created_at
                            from spot_asset_settlements
                            where user_id = ?
                            union all
                            select 'TRADE_QUOTE' as flow_type,
                                   split_part(symbol, '-', 2) as asset,
                                   quote_delta as amount,
                                   settlement_key as reference,
                                   'SETTLED' as status,
                                   created_at
                            from spot_asset_settlements
                            where user_id = ?
                        ) flow
                        order by created_at desc
                        limit ?
                        """,
                (rs, rowNum) -> new FundFlow(
                        rs.getString("flow_type"),
                        rs.getString("asset"),
                        rs.getBigDecimal("amount").toPlainString(),
                        rs.getString("reference"),
                        rs.getString("status"),
                        rs.getTimestamp("created_at").toInstant()
                ),
                userId,
                userId,
                userId,
                boundedLimit
        );
        return new TradingActivity(positions, orders, trades, fundFlows);
    }

    @Override
    @Transactional
    public void settle(MatchResult result, OrderLookup orderLookup) {
        for (Trade trade : result.trades()) {
            Order taker = orderLookup.find(trade.symbol(), trade.takerOrderId())
                    .orElseThrow(() -> new IllegalStateException("taker order is missing during settlement"));
            Order maker = orderLookup.find(trade.symbol(), trade.makerOrderId())
                    .orElseThrow(() -> new IllegalStateException("maker order is missing during settlement"));
            settleOrder(trade, taker, maker, taker, "TAKER");
            settleOrder(trade, taker, maker, maker, "MAKER");
            if (isTerminal(maker.status())) {
                releaseByOrder(maker);
            }
        }
        if (isTerminal(result.order().status())) {
            releaseByOrder(result.order());
        }
    }

    @Override
    @Transactional
    public void release(Order order) {
        releaseByOrder(order);
    }

    static BigDecimal reservationAmount(OrderRequest request, BigDecimal marketBuyQuote) {
        if (request.side() == Side.SELL) {
            return request.quantity();
        }
        if (request.type() == OrderType.LIMIT) {
            return request.price().multiply(request.quantity());
        }
        if (marketBuyQuote == null || marketBuyQuote.signum() <= 0) {
            throw new IllegalArgumentException("market buy has insufficient sell-side liquidity");
        }
        return marketBuyQuote;
    }

    private void settleOrder(
            Trade trade,
            Order taker,
            Order maker,
            Order userOrder,
            String role
    ) {
        Reservation reservation = reservation(userOrder);
        if (reservation == null) {
            if (internalUserId(userOrder.userId()) != null) {
                LOGGER.warn("Skipping unreserved user order settlement: symbol={}, clientOrderId={}",
                        userOrder.symbol(), userOrder.clientOrderId());
            }
            return;
        }

        String settlementKey = String.join(":",
                trade.symbol(),
                taker.clientOrderId(),
                maker.clientOrderId(),
                userOrder.clientOrderId(),
                role
        );
        BigDecimal quoteQuantity = trade.price().multiply(trade.quantity());
        BigDecimal baseDelta = userOrder.side() == Side.BUY ? trade.quantity() : trade.quantity().negate();
        BigDecimal quoteDelta = userOrder.side() == Side.BUY ? quoteQuantity.negate() : quoteQuantity;
        List<Integer> inserted = jdbcTemplate.query("""
                        insert into spot_asset_settlements(
                            settlement_key, reservation_id, user_id, client_order_id,
                            symbol, side, liquidity_role, trade_price, trade_quantity,
                            base_delta, quote_delta
                        )
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        on conflict(settlement_key) do nothing
                        returning 1
                        """,
                (rs, rowNum) -> rs.getInt(1),
                settlementKey,
                reservation.id(),
                reservation.userId(),
                userOrder.clientOrderId(),
                trade.symbol(),
                userOrder.side().name(),
                role,
                trade.price(),
                trade.quantity(),
                baseDelta,
                quoteDelta
        );
        if (inserted.isEmpty()) {
            return;
        }

        TradingPair pair = tradingPair(trade.symbol());
        AssetLocation base = assetLocation(pair.baseAsset());
        AssetLocation quote = assetLocation(pair.quoteAsset());
        if (userOrder.side() == Side.SELL) {
            consumeFrozen(reservation, trade.quantity());
            creditAvailable(reservation.userId(), quote, quoteQuantity);
        } else {
            BigDecimal frozenReduction = userOrder.type() == OrderType.LIMIT
                    ? userOrder.price().multiply(trade.quantity())
                    : quoteQuantity;
            consumeFrozen(reservation, frozenReduction);
            BigDecimal priceImprovement = frozenReduction.subtract(quoteQuantity);
            if (priceImprovement.signum() < 0) {
                throw new IllegalStateException("trade cost exceeds reserved quote balance");
            }
            if (priceImprovement.signum() > 0) {
                creditAvailable(reservation.userId(), quote, priceImprovement);
            }
            creditAvailable(reservation.userId(), base, trade.quantity());
        }
    }

    private Reservation reservation(Order order) {
        return jdbcTemplate.query("""
                        select reservation.id, reservation.user_id, reservation.client_order_id,
                               reservation.locked_asset, reservation.locked_chain,
                               reservation.locked_network, reservation.remaining_amount
                          from spot_order_reservations reservation
                          join users owner on owner.user_id = reservation.user_id
                         where owner.provider = 'supabase'
                           and owner.provider_user_id = ?
                           and reservation.client_order_id = ?
                         for update of reservation
                        """,
                rs -> rs.next()
                        ? new Reservation(
                        rs.getLong("id"),
                        rs.getLong("user_id"),
                        rs.getString("client_order_id"),
                        new AssetLocation(
                                rs.getString("locked_asset"),
                                rs.getString("locked_chain"),
                                rs.getString("locked_network")
                        ),
                        rs.getBigDecimal("remaining_amount")
                )
                        : null,
                order.userId(),
                order.clientOrderId()
        );
    }

    private void consumeFrozen(Reservation reservation, BigDecimal amount) {
        if (amount.signum() <= 0 || reservation.remainingAmount().compareTo(amount) < 0) {
            throw new IllegalStateException("settlement exceeds reserved balance");
        }
        int accountUpdated = jdbcTemplate.update("""
                        update user_asset_accounts
                           set frozen = frozen - ?,
                               updated_at = now()
                         where user_id = ?
                           and asset = ?
                           and chain = ?
                           and network = ?
                           and frozen >= ?
                        """,
                amount,
                reservation.userId(),
                reservation.lockedAsset().asset(),
                reservation.lockedAsset().chain(),
                reservation.lockedAsset().network(),
                amount
        );
        if (accountUpdated != 1) {
            throw new IllegalStateException("frozen balance is inconsistent with reservation");
        }
        jdbcTemplate.update("""
                        update spot_order_reservations
                           set remaining_amount = remaining_amount - ?,
                               updated_at = now()
                         where id = ?
                        """,
                amount,
                reservation.id()
        );
    }

    private void creditAvailable(long userId, AssetLocation asset, BigDecimal amount) {
        ensureAccount(userId, asset);
        jdbcTemplate.update("""
                        update user_asset_accounts
                           set available = available + ?,
                               updated_at = now()
                         where user_id = ?
                           and asset = ?
                           and chain = ?
                           and network = ?
                        """,
                amount,
                userId,
                asset.asset(),
                asset.chain(),
                asset.network()
        );
    }

    private void releaseByOrder(Order order) {
        Long userId = internalUserId(order.userId());
        if (userId != null) {
            releaseInternal(userId, order.clientOrderId());
        }
    }

    private void releaseInternal(long userId, String clientOrderId) {
        Reservation reservation = jdbcTemplate.query("""
                        select id, user_id, client_order_id, locked_asset, locked_chain,
                               locked_network, remaining_amount
                          from spot_order_reservations
                         where user_id = ? and client_order_id = ?
                         for update
                        """,
                rs -> rs.next()
                        ? new Reservation(
                        rs.getLong("id"),
                        rs.getLong("user_id"),
                        rs.getString("client_order_id"),
                        new AssetLocation(
                                rs.getString("locked_asset"),
                                rs.getString("locked_chain"),
                                rs.getString("locked_network")
                        ),
                        rs.getBigDecimal("remaining_amount")
                )
                        : null,
                userId,
                clientOrderId
        );
        if (reservation == null) {
            return;
        }
        if (reservation.remainingAmount().signum() == 0) {
            jdbcTemplate.update("""
                            update spot_order_reservations
                               set status = 'RELEASED',
                                   released_at = coalesce(released_at, now()),
                                   updated_at = now()
                             where id = ?
                            """,
                    reservation.id()
            );
            return;
        }
        int accountUpdated = jdbcTemplate.update("""
                        update user_asset_accounts
                           set frozen = frozen - ?,
                               available = available + ?,
                               updated_at = now()
                         where user_id = ?
                           and asset = ?
                           and chain = ?
                           and network = ?
                           and frozen >= ?
                        """,
                reservation.remainingAmount(),
                reservation.remainingAmount(),
                reservation.userId(),
                reservation.lockedAsset().asset(),
                reservation.lockedAsset().chain(),
                reservation.lockedAsset().network(),
                reservation.remainingAmount()
        );
        if (accountUpdated != 1) {
            throw new IllegalStateException("unable to release reserved balance");
        }
        jdbcTemplate.update("""
                        update spot_order_reservations
                           set remaining_amount = 0,
                               status = 'RELEASED',
                               released_at = now(),
                               updated_at = now()
                         where id = ?
                        """,
                reservation.id()
        );
    }

    private Long internalUserId(String providerUserId) {
        return jdbcTemplate.query("""
                        select user_id
                          from users
                         where provider = 'supabase'
                           and provider_user_id = ?
                        """,
                rs -> rs.next() ? rs.getLong("user_id") : null,
                providerUserId
        );
    }

    private void ensureAccount(long userId, AssetLocation asset) {
        jdbcTemplate.update("""
                        insert into user_asset_accounts(user_id, asset, chain, network, available, frozen)
                        values (?, ?, ?, ?, 0, 0)
                        on conflict(user_id, asset, chain, network) do nothing
                        """,
                userId,
                asset.asset(),
                asset.chain(),
                asset.network()
        );
    }

    private static TradingPair tradingPair(String symbol) {
        String[] assets = symbol.toUpperCase().split("-", -1);
        if (assets.length != 2 || assets[0].isBlank() || assets[1].isBlank()) {
            throw new IllegalArgumentException("invalid trading symbol: " + symbol);
        }
        return new TradingPair(assets[0], assets[1]);
    }

    private static AssetLocation assetLocation(String asset) {
        return switch (asset.toUpperCase()) {
            case "SOL" -> new AssetLocation("SOL", "SOLANA", "DEVNET");
            case "TRX" -> new AssetLocation("TRX", "TRON", "NILE");
            default -> new AssetLocation(asset.toUpperCase(), "EVM", "SEPOLIA");
        };
    }

    private static boolean isTerminal(OrderStatus status) {
        return switch (status) {
            case NEW, PARTIALLY_FILLED, PARTIALLY_FILLED_INTERNAL,
                    PARTIALLY_FILLED_EXTERNAL, ROUTING_EXTERNAL -> false;
            default -> true;
        };
    }

    private record TradingPair(String baseAsset, String quoteAsset) {
    }

    private record AssetLocation(String asset, String chain, String network) {
    }

    private record Reservation(
            long id,
            long userId,
            String clientOrderId,
            AssetLocation lockedAsset,
            BigDecimal remainingAmount
    ) {
    }

    public record TradingActivity(
            List<SpotPosition> positions,
            List<ActivityOrder> orders,
            List<SettlementTrade> trades,
            List<FundFlow> fundFlows
    ) {
    }

    public record SpotPosition(
            String asset,
            String chain,
            String network,
            String available,
            String frozen,
            Instant updatedAt
    ) {
    }

    public record ActivityOrder(
            String clientOrderId,
            String symbol,
            String side,
            String lockedAsset,
            String reservedAmount,
            String remainingAmount,
            String filledQuantity,
            String filledQuote,
            String status,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record SettlementTrade(
            String settlementKey,
            String clientOrderId,
            String symbol,
            String side,
            String liquidityRole,
            String price,
            String quantity,
            String baseDelta,
            String quoteDelta,
            Instant createdAt
    ) {
    }

    public record FundFlow(
            String type,
            String asset,
            String amount,
            String reference,
            String status,
            Instant createdAt
    ) {
    }
}
