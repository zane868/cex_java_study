package com.zood.cex.perpetual.service;

import com.zood.cex.matching.domain.OrderTimeInForce;
import com.zood.cex.matching.domain.OrderType;
import com.zood.cex.matching.domain.Side;
import com.zood.cex.perpetual.domain.PositionAction;
import com.zood.cex.perpetual.domain.PositionSide;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class PerpetualTradingService {
    private static final int CALCULATION_SCALE = PerpetualCalculator.MONEY_SCALE;

    private final JdbcTemplate jdbcTemplate;
    private final PerpetualPriceService priceService;
    private final BigDecimal initialDemoBalance;
    private final Duration fundingInterval;

    public PerpetualTradingService(
            JdbcTemplate jdbcTemplate,
            PerpetualPriceService priceService,
            @Value("${app.perpetual.initial-demo-balance:10000}") BigDecimal initialDemoBalance,
            @Value("${app.perpetual.funding-interval-hours:8}") long fundingIntervalHours
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.priceService = priceService;
        if (initialDemoBalance == null || initialDemoBalance.signum() < 0) {
            throw new IllegalArgumentException("initial demo perpetual balance must not be negative");
        }
        this.initialDemoBalance = initialDemoBalance;
        this.fundingInterval = Duration.ofHours(Math.max(1, fundingIntervalHours));
    }

    public List<ContractMarket> contracts() {
        List<Contract> contracts = jdbcTemplate.query("""
                        select symbol, underlying_asset, quote_asset, okx_instrument_id,
                               price_scale, quantity_scale, max_leverage,
                               maintenance_margin_rate, taker_fee_rate, funding_rate, status
                        from perpetual_contracts
                        order by symbol
                        """,
                (rs, rowNum) -> contractRow(rs)
        );
        return contracts.parallelStream().map(contract -> {
            try {
                PerpetualPriceService.Quote quote = priceService.quote(contract.okxInstrumentId());
                return ContractMarket.from(contract, quote, null);
            } catch (RuntimeException exception) {
                return ContractMarket.from(contract, null, conciseError(exception));
            }
        }).toList();
    }

    public List<String> activeSymbols() {
        return jdbcTemplate.queryForList(
                "select symbol from perpetual_contracts where status = 'ACTIVE' order by symbol",
                String.class
        );
    }

    public ContractMarket ticker(String symbol) {
        Contract contract = contract(normalizeSymbol(symbol));
        return ContractMarket.from(contract, priceService.quote(contract.okxInstrumentId()), null);
    }

    @Transactional
    public PerpetualSnapshot accountSnapshot(String providerUserId) {
        long userId = requireUser(providerUserId);
        ensureAccount(userId);
        Account account = lockAccount(userId);
        List<PositionView> positions = positions(userId, true);
        BigDecimal unrealizedPnl = positions.stream()
                .map(PositionView::unrealizedPnl)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal isolatedMargin = positions.stream()
                .map(PositionView::isolatedMargin)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new PerpetualSnapshot(
                account.walletBalance(),
                account.availableBalance(),
                account.lockedMargin(),
                isolatedMargin,
                unrealizedPnl,
                account.walletBalance().add(unrealizedPnl),
                positions
        );
    }

    @Transactional
    public OrderView submit(String providerUserId, NewOrder command) {
        validate(command);
        long userId = requireUser(providerUserId);
        ensureAccount(userId);
        String clientOrderId = command.clientOrderId() == null || command.clientOrderId().isBlank()
                ? "perp-" + UUID.randomUUID()
                : command.clientOrderId().trim();
        OrderView existing = findOrderByClientId(userId, clientOrderId);
        if (existing != null) {
            return existing;
        }

        Contract contract = contract(normalizeSymbol(command.symbol()));
        if (!"ACTIVE".equals(contract.status())) {
            throw new IllegalArgumentException("contract is not active: " + contract.symbol());
        }
        if (command.leverage() > contract.maxLeverage()) {
            throw new IllegalArgumentException("leverage exceeds contract maximum of " + contract.maxLeverage());
        }
        ensureScale(command.quantity(), contract.quantityScale(), "quantity");
        if (command.type() == OrderType.LIMIT) {
            ensureScale(command.price(), contract.priceScale(), "price");
        }

        PositionSide positionSide = PositionSide.from(command.side(), command.action());
        PerpetualPriceService.Quote quote = priceService.quote(contract.okxInstrumentId());
        BigDecimal executionPrice = executablePrice(command, quote);
        BigDecimal reservePrice = executionPrice != null ? executionPrice : command.price();
        BigDecimal reservedMargin = BigDecimal.ZERO;
        BigDecimal reservedFee = BigDecimal.ZERO;

        if (command.action() == PositionAction.OPEN) {
            reservedMargin = PerpetualCalculator.initialMargin(
                    reservePrice,
                    command.quantity(),
                    command.leverage()
            );
            reservedFee = PerpetualCalculator.fee(
                    reservePrice,
                    command.quantity(),
                    contract.takerFeeRate()
            );
        }

        List<Long> insertedOrderIds = jdbcTemplate.query("""
                        insert into perpetual_orders(
                            client_order_id, user_id, symbol, side, position_action,
                            position_side, order_type, time_in_force, price, quantity,
                            leverage, reserved_margin, reserved_fee, status
                        ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'OPEN')
                        on conflict(user_id, client_order_id) do nothing
                        returning order_id
                        """,
                (rs, rowNum) -> rs.getLong(1),
                clientOrderId,
                userId,
                contract.symbol(),
                command.side().name(),
                command.action().name(),
                positionSide.name(),
                command.type().name(),
                normalizedTimeInForce(command).name(),
                command.type() == OrderType.LIMIT ? command.price() : null,
                command.quantity(),
                command.leverage(),
                reservedMargin,
                reservedFee
        );
        if (insertedOrderIds.isEmpty()) {
            OrderView duplicate = findOrderByClientId(userId, clientOrderId);
            if (duplicate == null) {
                throw new IllegalStateException("duplicate perpetual order is not yet visible");
            }
            return duplicate;
        }
        long orderId = insertedOrderIds.getFirst();

        if (command.action() == PositionAction.OPEN) {
            reserveAccount(userId, reservedMargin.add(reservedFee));
        } else {
            freezePosition(userId, contract.symbol(), positionSide, command.quantity());
        }

        if (executionPrice != null) {
            fillOrder(orderId, executionPrice, false);
        } else if (normalizedTimeInForce(command) == OrderTimeInForce.IOC) {
            cancelOrder(userId, orderId, "IOC order was not immediately executable");
        }
        return order(userId, orderId);
    }

    @Transactional
    public OrderView cancel(String providerUserId, long orderId) {
        long userId = requireUser(providerUserId);
        cancelOrder(userId, orderId, null);
        return order(userId, orderId);
    }

    public List<OrderView> orders(String providerUserId, String state, int limit) {
        long userId = requireUser(providerUserId);
        String normalizedState = state == null ? "ALL" : state.trim().toUpperCase(Locale.ROOT);
        if (!List.of("ALL", "OPEN", "HISTORY").contains(normalizedState)) {
            throw new IllegalArgumentException("state must be ALL, OPEN or HISTORY");
        }
        int boundedLimit = boundedLimit(limit);
        return jdbcTemplate.query("""
                        select * from perpetual_orders
                        where user_id = ?
                          and (? = 'ALL'
                               or (? = 'OPEN' and status = 'OPEN')
                               or (? = 'HISTORY' and status <> 'OPEN'))
                        order by created_at desc
                        limit ?
                        """,
                (rs, rowNum) -> orderRow(rs),
                userId,
                normalizedState,
                normalizedState,
                normalizedState,
                boundedLimit
        );
    }

    public List<FillView> fills(String providerUserId, int limit) {
        long userId = requireUser(providerUserId);
        return jdbcTemplate.query("""
                        select fill_id, order_id, symbol, position_side, execution_price,
                               quantity, fee, realized_pnl, liquidity_role, created_at
                        from perpetual_fills
                        where user_id = ?
                        order by created_at desc
                        limit ?
                        """,
                (rs, rowNum) -> new FillView(
                        rs.getLong("fill_id"),
                        rs.getLong("order_id"),
                        rs.getString("symbol"),
                        PositionSide.valueOf(rs.getString("position_side")),
                        rs.getBigDecimal("execution_price"),
                        rs.getBigDecimal("quantity"),
                        rs.getBigDecimal("fee"),
                        rs.getBigDecimal("realized_pnl"),
                        rs.getString("liquidity_role"),
                        rs.getTimestamp("created_at").toInstant()
                ),
                userId,
                boundedLimit(limit)
        );
    }

    public List<PositionHistoryView> positionHistory(String providerUserId, int limit) {
        long userId = requireUser(providerUserId);
        return jdbcTemplate.query("""
                        select position_id, symbol, side, average_entry_price,
                               average_exit_price, closed_quantity, realized_pnl,
                               leverage, status, opened_at, closed_at
                        from perpetual_positions
                        where user_id = ? and status <> 'OPEN'
                        order by closed_at desc nulls last
                        limit ?
                        """,
                (rs, rowNum) -> new PositionHistoryView(
                        rs.getLong("position_id"),
                        rs.getString("symbol"),
                        PositionSide.valueOf(rs.getString("side")),
                        rs.getBigDecimal("average_entry_price"),
                        rs.getBigDecimal("average_exit_price"),
                        rs.getBigDecimal("closed_quantity"),
                        rs.getBigDecimal("realized_pnl"),
                        rs.getBigDecimal("leverage"),
                        rs.getString("status"),
                        rs.getTimestamp("opened_at").toInstant(),
                        rs.getTimestamp("closed_at") == null ? null : rs.getTimestamp("closed_at").toInstant()
                ),
                userId,
                boundedLimit(limit)
        );
    }

    public List<LedgerEntryView> ledger(String providerUserId, int limit) {
        long userId = requireUser(providerUserId);
        return jdbcTemplate.query("""
                        select entry_id, entry_type, amount, wallet_balance_after,
                               reference_type, reference_id, created_at
                        from perpetual_ledger_entries
                        where user_id = ?
                        order by created_at desc
                        limit ?
                        """,
                (rs, rowNum) -> new LedgerEntryView(
                        rs.getLong("entry_id"),
                        rs.getString("entry_type"),
                        rs.getBigDecimal("amount"),
                        rs.getBigDecimal("wallet_balance_after"),
                        rs.getString("reference_type"),
                        rs.getString("reference_id"),
                        rs.getTimestamp("created_at").toInstant()
                ),
                userId,
                boundedLimit(limit)
        );
    }

    @Transactional
    public void processContract(String symbol) {
        Contract contract = contract(normalizeSymbol(symbol));
        PerpetualPriceService.Quote quote;
        try {
            quote = priceService.quote(contract.okxInstrumentId());
        } catch (RuntimeException ignored) {
            return;
        }
        List<Long> executableOrderIds = jdbcTemplate.query("""
                        select order_id
                        from perpetual_orders
                        where symbol = ? and status = 'OPEN' and order_type = 'LIMIT'
                          and ((side = 'BUY' and price >= ?) or (side = 'SELL' and price <= ?))
                        order by created_at
                        limit 200
                        for update skip locked
                        """,
                (rs, rowNum) -> rs.getLong(1),
                contract.symbol(),
                quote.bestAsk(),
                quote.bestBid()
        );
        for (Long orderId : executableOrderIds) {
            OrderRecord pending = lockOrder(orderId);
            if (pending != null && "OPEN".equals(pending.status())) {
                fillOrder(orderId, pending.price(), false);
            }
        }

        List<Long> positionIds = jdbcTemplate.query("""
                        select position_id
                        from perpetual_positions
                        where symbol = ? and status = 'OPEN' and quantity > 0
                        order by position_id
                        limit 200
                        for update skip locked
                        """,
                (rs, rowNum) -> rs.getLong(1),
                contract.symbol()
        );
        for (Long positionId : positionIds) {
            settleFundingIfDue(positionId, contract, quote.markPrice());
            liquidateIfNecessary(positionId, contract, quote.markPrice());
        }
    }

    private void settleFundingIfDue(long positionId, Contract contract, BigDecimal markPrice) {
        PositionRecord position = lockPosition(positionId);
        if (position == null || !"OPEN".equals(position.status()) || position.quantity().signum() == 0) {
            return;
        }
        long intervalSeconds = fundingInterval.toSeconds();
        long boundarySeconds = (Instant.now().getEpochSecond() / intervalSeconds) * intervalSeconds;
        Instant fundingBoundary = Instant.ofEpochSecond(boundarySeconds);
        if (!position.lastFundingAt().isBefore(fundingBoundary)) {
            return;
        }
        BigDecimal funding = PerpetualCalculator.notional(markPrice, position.quantity())
                .multiply(contract.fundingRate())
                .setScale(CALCULATION_SCALE, RoundingMode.HALF_UP);
        BigDecimal walletDelta = position.side() == PositionSide.LONG ? funding.negate() : funding;
        if (walletDelta.signum() < 0) {
            walletDelta = walletDelta.max(position.isolatedMargin().negate());
        }
        if (walletDelta.signum() != 0) {
            int accountUpdated = jdbcTemplate.update("""
                            update perpetual_accounts
                               set wallet_balance = wallet_balance + ?, updated_at = now()
                             where user_id = ? and wallet_balance + ? >= 0
                            """,
                    walletDelta,
                    position.userId(),
                    walletDelta
            );
            if (accountUpdated != 1) {
                throw new IllegalStateException("funding settlement would make the account negative");
            }
            jdbcTemplate.update("""
                            update perpetual_positions
                               set isolated_margin = isolated_margin + ?,
                                   last_funding_at = ?, updated_at = now()
                             where position_id = ?
                            """,
                    walletDelta,
                    fundingBoundary,
                    positionId
            );
            appendLedger(
                    position.userId(),
                    "FUNDING_FEE",
                    walletDelta,
                    "POSITION",
                    positionId + "@" + fundingBoundary
            );
        } else {
            jdbcTemplate.update(
                    "update perpetual_positions set last_funding_at = ?, updated_at = now() where position_id = ?",
                    fundingBoundary,
                    positionId
            );
        }
    }

    private void liquidateIfNecessary(long positionId, Contract contract, BigDecimal markPrice) {
        PositionRecord position = lockPosition(positionId);
        if (position == null || !"OPEN".equals(position.status()) || position.quantity().signum() == 0) {
            return;
        }
        if (!PerpetualCalculator.shouldLiquidate(
                position.side(),
                position.averageEntryPrice(),
                markPrice,
                position.quantity(),
                position.isolatedMargin(),
                contract.maintenanceMarginRate()
        )) {
            return;
        }
        List<Long> pendingCloseOrders = jdbcTemplate.query("""
                        select order_id from perpetual_orders
                        where user_id = ? and symbol = ? and position_side = ?
                          and position_action = 'CLOSE' and status = 'OPEN'
                        order by created_at
                        for update
                        """,
                (rs, rowNum) -> rs.getLong(1),
                position.userId(),
                position.symbol(),
                position.side().name()
        );
        for (Long orderId : pendingCloseOrders) {
            cancelOrder(position.userId(), orderId, "position entered liquidation");
        }
        position = lockPosition(positionId);
        BigDecimal closeable = position.quantity().subtract(position.frozenQuantity());
        if (closeable.signum() <= 0) {
            return;
        }
        jdbcTemplate.update("""
                        update perpetual_positions
                           set frozen_quantity = frozen_quantity + ?, updated_at = now()
                         where position_id = ?
                        """,
                closeable,
                positionId
        );
        Side side = position.side() == PositionSide.LONG ? Side.SELL : Side.BUY;
        Long orderId = jdbcTemplate.queryForObject("""
                        insert into perpetual_orders(
                            client_order_id, user_id, symbol, side, position_action,
                            position_side, order_type, time_in_force, quantity, leverage,
                            source, status
                        ) values (?, ?, ?, ?, 'CLOSE', ?, 'MARKET', 'IOC', ?, 1, 'LIQUIDATION', 'OPEN')
                        returning order_id
                        """,
                Long.class,
                "liquidation-" + positionId + "-" + UUID.randomUUID(),
                position.userId(),
                position.symbol(),
                side.name(),
                position.side().name(),
                closeable
        );
        fillOrder(orderId, markPrice, true);
    }

    private void fillOrder(long orderId, BigDecimal executionPrice, boolean liquidation) {
        OrderRecord order = lockOrder(orderId);
        if (order == null || !"OPEN".equals(order.status())) {
            return;
        }
        Contract contract = contract(order.symbol());
        if (order.action() == PositionAction.OPEN) {
            fillOpen(order, contract, executionPrice);
        } else {
            fillClose(order, contract, executionPrice, liquidation);
        }
    }

    private void fillOpen(OrderRecord order, Contract contract, BigDecimal executionPrice) {
        BigDecimal margin = PerpetualCalculator.initialMargin(
                executionPrice,
                order.quantity(),
                order.leverage()
        );
        BigDecimal fee = PerpetualCalculator.fee(
                executionPrice,
                order.quantity(),
                contract.takerFeeRate()
        );
        BigDecimal reservedTotal = order.reservedMargin().add(order.reservedFee());
        BigDecimal consumed = margin.add(fee);
        if (consumed.compareTo(reservedTotal) > 0) {
            throw new IllegalStateException("execution exceeds reserved perpetual margin");
        }
        BigDecimal released = reservedTotal.subtract(consumed);
        int accountUpdated = jdbcTemplate.update("""
                        update perpetual_accounts
                           set wallet_balance = wallet_balance - ?,
                               available_balance = available_balance + ?,
                               locked_margin = locked_margin - ?,
                               updated_at = now()
                         where user_id = ? and locked_margin >= ? and wallet_balance >= ?
                        """,
                fee,
                released,
                reservedTotal,
                order.userId(),
                reservedTotal,
                fee
        );
        if (accountUpdated != 1) {
            throw new IllegalStateException("perpetual account reservation is inconsistent");
        }
        addToPosition(order, executionPrice, margin);
        finishOrderAndFill(order, executionPrice, fee, BigDecimal.ZERO);
        appendLedger(order.userId(), "TRADING_FEE", fee.negate(), "ORDER", String.valueOf(order.orderId()));
    }

    private void fillClose(
            OrderRecord order,
            Contract contract,
            BigDecimal executionPrice,
            boolean liquidation
    ) {
        PositionRecord position = openPosition(order.userId(), order.symbol(), order.positionSide(), true);
        if (position == null || position.frozenQuantity().compareTo(order.quantity()) < 0) {
            throw new IllegalStateException("perpetual close quantity is no longer frozen");
        }
        BigDecimal proportionalMargin = position.isolatedMargin()
                .multiply(order.quantity())
                .divide(position.quantity(), CALCULATION_SCALE, RoundingMode.HALF_UP);
        BigDecimal rawPnl = PerpetualCalculator.realizedPnl(
                position.side(),
                position.averageEntryPrice(),
                executionPrice,
                order.quantity()
        );
        BigDecimal effectivePnl = rawPnl.max(proportionalMargin.negate());
        BigDecimal requestedFee = PerpetualCalculator.fee(
                executionPrice,
                order.quantity(),
                contract.takerFeeRate()
        );
        BigDecimal grossRelease = proportionalMargin.add(effectivePnl).max(BigDecimal.ZERO);
        BigDecimal chargedFee = requestedFee.min(grossRelease);
        BigDecimal released = grossRelease.subtract(chargedFee);
        BigDecimal walletDelta = effectivePnl.subtract(chargedFee);

        int accountUpdated = jdbcTemplate.update("""
                        update perpetual_accounts
                           set wallet_balance = wallet_balance + ?,
                               available_balance = available_balance + ?,
                               updated_at = now()
                         where user_id = ? and wallet_balance + ? >= 0
                        """,
                walletDelta,
                released,
                order.userId(),
                walletDelta
        );
        if (accountUpdated != 1) {
            throw new IllegalStateException("perpetual close would make the account negative");
        }

        BigDecimal remainingQuantity = position.quantity().subtract(order.quantity());
        BigDecimal remainingFrozen = position.frozenQuantity().subtract(order.quantity());
        BigDecimal remainingMargin = position.isolatedMargin().subtract(proportionalMargin).max(BigDecimal.ZERO);
        BigDecimal totalClosedQuantity = position.closedQuantity().add(order.quantity());
        BigDecimal averageExitPrice = position.averageExitPrice() == null
                ? executionPrice
                : position.averageExitPrice().multiply(position.closedQuantity())
                .add(executionPrice.multiply(order.quantity()))
                .divide(totalClosedQuantity, CALCULATION_SCALE, RoundingMode.HALF_UP);
        String positionStatus = remainingQuantity.signum() == 0
                ? (liquidation ? "LIQUIDATED" : "CLOSED")
                : "OPEN";
        jdbcTemplate.update("""
                        update perpetual_positions
                           set quantity = ?, frozen_quantity = ?, isolated_margin = ?,
                               realized_pnl = realized_pnl + ?, closed_quantity = ?,
                               average_exit_price = ?, status = ?,
                               closed_at = case when ? <> 'OPEN' then now() else null end,
                               updated_at = now()
                         where position_id = ?
                        """,
                remainingQuantity,
                remainingFrozen,
                remainingMargin,
                effectivePnl,
                totalClosedQuantity,
                averageExitPrice,
                positionStatus,
                positionStatus,
                position.positionId()
        );
        finishOrderAndFill(order, executionPrice, chargedFee, effectivePnl);
        String ledgerType = liquidation ? "LIQUIDATION" : "TRADE_SETTLEMENT";
        if (walletDelta.signum() != 0) {
            appendLedger(order.userId(), ledgerType, walletDelta, "ORDER", String.valueOf(order.orderId()));
        }
    }

    private void addToPosition(OrderRecord order, BigDecimal executionPrice, BigDecimal margin) {
        PositionRecord current = openPosition(order.userId(), order.symbol(), order.positionSide(), true);
        if (current == null) {
            jdbcTemplate.update("""
                            insert into perpetual_positions(
                                user_id, symbol, side, quantity, average_entry_price,
                                isolated_margin, leverage, status
                            ) values (?, ?, ?, ?, ?, ?, ?, 'OPEN')
                            """,
                    order.userId(),
                    order.symbol(),
                    order.positionSide().name(),
                    order.quantity(),
                    executionPrice,
                    margin,
                    BigDecimal.valueOf(order.leverage())
            );
            return;
        }
        BigDecimal newQuantity = current.quantity().add(order.quantity());
        BigDecimal averageEntry = current.averageEntryPrice().multiply(current.quantity())
                .add(executionPrice.multiply(order.quantity()))
                .divide(newQuantity, CALCULATION_SCALE, RoundingMode.HALF_UP);
        BigDecimal newMargin = current.isolatedMargin().add(margin);
        BigDecimal effectiveLeverage = averageEntry.multiply(newQuantity)
                .divide(newMargin, 8, RoundingMode.HALF_UP);
        jdbcTemplate.update("""
                        update perpetual_positions
                           set quantity = ?, average_entry_price = ?, isolated_margin = ?,
                               leverage = ?, updated_at = now()
                         where position_id = ?
                        """,
                newQuantity,
                averageEntry,
                newMargin,
                effectiveLeverage,
                current.positionId()
        );
    }

    private void finishOrderAndFill(
            OrderRecord order,
            BigDecimal executionPrice,
            BigDecimal fee,
            BigDecimal realizedPnl
    ) {
        jdbcTemplate.update("""
                        update perpetual_orders
                           set filled_quantity = quantity,
                               average_fill_price = ?, status = 'FILLED',
                               filled_at = now(), updated_at = now()
                         where order_id = ? and status = 'OPEN'
                        """,
                executionPrice,
                order.orderId()
        );
        jdbcTemplate.update("""
                        insert into perpetual_fills(
                            order_id, user_id, symbol, position_side,
                            execution_price, quantity, fee, realized_pnl, liquidity_role
                        ) values (?, ?, ?, ?, ?, ?, ?, ?, 'TAKER')
                        on conflict(order_id) do nothing
                        """,
                order.orderId(),
                order.userId(),
                order.symbol(),
                order.positionSide().name(),
                executionPrice,
                order.quantity(),
                fee,
                realizedPnl
        );
    }

    private void cancelOrder(long userId, long orderId, String reason) {
        OrderRecord order = lockOrder(orderId);
        if (order == null || order.userId() != userId) {
            throw new IllegalArgumentException("perpetual order not found");
        }
        if (!"OPEN".equals(order.status())) {
            return;
        }
        if (order.action() == PositionAction.OPEN) {
            BigDecimal release = order.reservedMargin().add(order.reservedFee());
            jdbcTemplate.update("""
                            update perpetual_accounts
                               set available_balance = available_balance + ?,
                                   locked_margin = locked_margin - ?, updated_at = now()
                             where user_id = ? and locked_margin >= ?
                            """,
                    release,
                    release,
                    userId,
                    release
            );
        } else {
            jdbcTemplate.update("""
                            update perpetual_positions
                               set frozen_quantity = frozen_quantity - ?, updated_at = now()
                             where user_id = ? and symbol = ? and side = ? and status = 'OPEN'
                               and frozen_quantity >= ?
                            """,
                    order.quantity(),
                    userId,
                    order.symbol(),
                    order.positionSide().name(),
                    order.quantity()
            );
        }
        jdbcTemplate.update("""
                        update perpetual_orders
                           set status = 'CANCELED', reject_reason = ?,
                               canceled_at = now(), updated_at = now()
                         where order_id = ?
                        """,
                reason,
                orderId
        );
    }

    private List<PositionView> positions(long userId, boolean includeMark) {
        List<PositionRecord> records = jdbcTemplate.query("""
                        select * from perpetual_positions
                        where user_id = ? and status = 'OPEN' and quantity > 0
                        order by opened_at
                        """,
                (rs, rowNum) -> positionRow(rs),
                userId
        );
        List<PositionView> result = new ArrayList<>();
        for (PositionRecord position : records) {
            Contract contract = contract(position.symbol());
            BigDecimal markPrice = includeMark
                    ? priceService.quote(contract.okxInstrumentId()).markPrice()
                    : position.averageEntryPrice();
            BigDecimal unrealizedPnl = PerpetualCalculator.unrealizedPnl(
                    position.side(),
                    position.averageEntryPrice(),
                    markPrice,
                    position.quantity()
            );
            result.add(new PositionView(
                    position.positionId(),
                    position.symbol(),
                    position.side(),
                    position.quantity(),
                    position.frozenQuantity(),
                    position.averageEntryPrice(),
                    markPrice,
                    position.isolatedMargin(),
                    position.leverage(),
                    unrealizedPnl,
                    position.realizedPnl(),
                    PerpetualCalculator.liquidationPrice(
                            position.side(),
                            position.averageEntryPrice(),
                            position.leverage(),
                            contract.maintenanceMarginRate()
                    ),
                    position.updatedAt()
            ));
        }
        return result;
    }

    private void ensureAccount(long userId) {
        List<Integer> inserted = jdbcTemplate.query("""
                        insert into perpetual_accounts(user_id, wallet_balance, available_balance, locked_margin)
                        values (?, ?, ?, 0)
                        on conflict(user_id) do nothing
                        returning 1
                        """,
                (rs, rowNum) -> rs.getInt(1),
                userId,
                initialDemoBalance,
                initialDemoBalance
        );
        if (!inserted.isEmpty() && initialDemoBalance.signum() > 0) {
            jdbcTemplate.update("""
                            insert into perpetual_ledger_entries(
                                user_id, entry_type, amount, wallet_balance_after,
                                reference_type, reference_id
                            ) values (?, 'DEMO_CREDIT', ?, ?, 'ACCOUNT', ?)
                            """,
                    userId,
                    initialDemoBalance,
                    initialDemoBalance,
                    String.valueOf(userId)
            );
        }
    }

    private void reserveAccount(long userId, BigDecimal amount) {
        int updated = jdbcTemplate.update("""
                        update perpetual_accounts
                           set available_balance = available_balance - ?,
                               locked_margin = locked_margin + ?, updated_at = now()
                         where user_id = ? and available_balance >= ?
                        """,
                amount,
                amount,
                userId,
                amount
        );
        if (updated != 1) {
            throw new IllegalArgumentException("insufficient perpetual USDT available balance");
        }
    }

    private void freezePosition(
            long userId,
            String symbol,
            PositionSide side,
            BigDecimal quantity
    ) {
        int updated = jdbcTemplate.update("""
                        update perpetual_positions
                           set frozen_quantity = frozen_quantity + ?, updated_at = now()
                         where user_id = ? and symbol = ? and side = ? and status = 'OPEN'
                           and quantity - frozen_quantity >= ?
                        """,
                quantity,
                userId,
                symbol,
                side.name(),
                quantity
        );
        if (updated != 1) {
            throw new IllegalArgumentException("insufficient closeable " + side + " position quantity");
        }
    }

    private void appendLedger(
            long userId,
            String entryType,
            BigDecimal amount,
            String referenceType,
            String referenceId
    ) {
        if (amount.signum() == 0) {
            return;
        }
        BigDecimal walletBalance = jdbcTemplate.queryForObject(
                "select wallet_balance from perpetual_accounts where user_id = ?",
                BigDecimal.class,
                userId
        );
        jdbcTemplate.update("""
                        insert into perpetual_ledger_entries(
                            user_id, entry_type, amount, wallet_balance_after,
                            reference_type, reference_id
                        ) values (?, ?, ?, ?, ?, ?)
                        """,
                userId,
                entryType,
                amount,
                walletBalance,
                referenceType,
                referenceId
        );
    }

    private Account lockAccount(long userId) {
        return jdbcTemplate.query("""
                        select user_id, wallet_balance, available_balance, locked_margin
                        from perpetual_accounts where user_id = ? for update
                        """,
                rs -> rs.next() ? new Account(
                        rs.getLong("user_id"),
                        rs.getBigDecimal("wallet_balance"),
                        rs.getBigDecimal("available_balance"),
                        rs.getBigDecimal("locked_margin")
                ) : null,
                userId
        );
    }

    private long requireUser(String providerUserId) {
        if (providerUserId == null || providerUserId.isBlank()) {
            throw new IllegalArgumentException("authenticated user is required");
        }
        Long userId = jdbcTemplate.query("""
                        select user_id from users
                        where provider = 'supabase' and provider_user_id = ?
                        """,
                rs -> rs.next() ? rs.getLong(1) : null,
                providerUserId
        );
        if (userId == null) {
            throw new IllegalArgumentException("authenticated user is not initialized");
        }
        return userId;
    }

    private Contract contract(String symbol) {
        List<Contract> contracts = jdbcTemplate.query("""
                        select symbol, underlying_asset, quote_asset, okx_instrument_id,
                               price_scale, quantity_scale, max_leverage,
                               maintenance_margin_rate, taker_fee_rate, funding_rate, status
                        from perpetual_contracts where symbol = ?
                        """,
                (rs, rowNum) -> contractRow(rs),
                symbol
        );
        if (contracts.isEmpty()) {
            throw new IllegalArgumentException("unsupported perpetual contract: " + symbol);
        }
        return contracts.getFirst();
    }

    private PositionRecord openPosition(
            long userId,
            String symbol,
            PositionSide side,
            boolean lock
    ) {
        return jdbcTemplate.query("""
                        select * from perpetual_positions
                        where user_id = ? and symbol = ? and side = ? and status = 'OPEN'
                        """ + (lock ? " for update" : ""),
                rs -> rs.next() ? positionRow(rs) : null,
                userId,
                symbol,
                side.name()
        );
    }

    private PositionRecord lockPosition(long positionId) {
        return jdbcTemplate.query(
                "select * from perpetual_positions where position_id = ? for update",
                rs -> rs.next() ? positionRow(rs) : null,
                positionId
        );
    }

    private OrderRecord lockOrder(long orderId) {
        return jdbcTemplate.query(
                "select * from perpetual_orders where order_id = ? for update",
                rs -> rs.next() ? orderRecordRow(rs) : null,
                orderId
        );
    }

    private OrderView findOrderByClientId(long userId, String clientOrderId) {
        List<OrderView> orders = jdbcTemplate.query(
                "select * from perpetual_orders where user_id = ? and client_order_id = ?",
                (rs, rowNum) -> orderRow(rs),
                userId,
                clientOrderId
        );
        return orders.isEmpty() ? null : orders.getFirst();
    }

    private OrderView order(long userId, long orderId) {
        List<OrderView> orders = jdbcTemplate.query(
                "select * from perpetual_orders where user_id = ? and order_id = ?",
                (rs, rowNum) -> orderRow(rs),
                userId,
                orderId
        );
        if (orders.isEmpty()) {
            throw new IllegalArgumentException("perpetual order not found");
        }
        return orders.getFirst();
    }

    private static BigDecimal executablePrice(
            NewOrder order,
            PerpetualPriceService.Quote quote
    ) {
        BigDecimal marketPrice = order.side() == Side.BUY ? quote.bestAsk() : quote.bestBid();
        if (order.type() == OrderType.MARKET) {
            return marketPrice;
        }
        boolean marketable = order.side() == Side.BUY
                ? order.price().compareTo(quote.bestAsk()) >= 0
                : order.price().compareTo(quote.bestBid()) <= 0;
        return marketable ? marketPrice : null;
    }

    private static OrderTimeInForce normalizedTimeInForce(NewOrder order) {
        if (order.type() == OrderType.MARKET) {
            return OrderTimeInForce.IOC;
        }
        return order.timeInForce() == null ? OrderTimeInForce.GTC : order.timeInForce();
    }

    private static void validate(NewOrder order) {
        if (order == null) {
            throw new IllegalArgumentException("order is required");
        }
        if (order.symbol() == null || order.symbol().isBlank()) {
            throw new IllegalArgumentException("symbol is required");
        }
        if (order.side() == null || order.action() == null || order.type() == null) {
            throw new IllegalArgumentException("side, positionAction and type are required");
        }
        positive(order.quantity(), "quantity");
        if (order.leverage() <= 0) {
            throw new IllegalArgumentException("leverage must be positive");
        }
        if (order.type() == OrderType.LIMIT) {
            positive(order.price(), "price");
            if (order.timeInForce() != null
                    && order.timeInForce() != OrderTimeInForce.GTC
                    && order.timeInForce() != OrderTimeInForce.IOC) {
                throw new IllegalArgumentException("perpetual limit orders support GTC or IOC only");
            }
        } else if (order.price() != null) {
            throw new IllegalArgumentException("market order price must be omitted");
        }
    }

    private static void ensureScale(BigDecimal value, int scale, String field) {
        if (value.stripTrailingZeros().scale() > scale) {
            throw new IllegalArgumentException(field + " supports at most " + scale + " decimal places");
        }
    }

    private static void positive(BigDecimal value, String field) {
        if (value == null || value.signum() <= 0 || value.precision() > 30) {
            throw new IllegalArgumentException(field + " must be a positive decimal");
        }
    }

    private static int boundedLimit(int limit) {
        if (limit <= 0 || limit > 200) {
            throw new IllegalArgumentException("limit must be between 1 and 200");
        }
        return limit;
    }

    private static String normalizeSymbol(String symbol) {
        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("symbol is required");
        }
        String normalized = symbol.trim().toUpperCase(Locale.ROOT).replace('_', '-');
        return normalized.endsWith("-SWAP") ? normalized : normalized + "-SWAP";
    }

    private static String conciseError(RuntimeException exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }

    private static Contract contractRow(ResultSet rs) throws SQLException {
        return new Contract(
                rs.getString("symbol"),
                rs.getString("underlying_asset"),
                rs.getString("quote_asset"),
                rs.getString("okx_instrument_id"),
                rs.getInt("price_scale"),
                rs.getInt("quantity_scale"),
                rs.getInt("max_leverage"),
                rs.getBigDecimal("maintenance_margin_rate"),
                rs.getBigDecimal("taker_fee_rate"),
                rs.getBigDecimal("funding_rate"),
                rs.getString("status")
        );
    }

    private static PositionRecord positionRow(ResultSet rs) throws SQLException {
        return new PositionRecord(
                rs.getLong("position_id"),
                rs.getLong("user_id"),
                rs.getString("symbol"),
                PositionSide.valueOf(rs.getString("side")),
                rs.getBigDecimal("quantity"),
                rs.getBigDecimal("frozen_quantity"),
                rs.getBigDecimal("average_entry_price"),
                rs.getBigDecimal("isolated_margin"),
                rs.getBigDecimal("leverage"),
                rs.getBigDecimal("realized_pnl"),
                rs.getBigDecimal("closed_quantity"),
                rs.getBigDecimal("average_exit_price"),
                rs.getString("status"),
                rs.getTimestamp("last_funding_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }

    private static OrderRecord orderRecordRow(ResultSet rs) throws SQLException {
        return new OrderRecord(
                rs.getLong("order_id"),
                rs.getString("client_order_id"),
                rs.getLong("user_id"),
                rs.getString("symbol"),
                Side.valueOf(rs.getString("side")),
                PositionAction.valueOf(rs.getString("position_action")),
                PositionSide.valueOf(rs.getString("position_side")),
                OrderType.valueOf(rs.getString("order_type")),
                rs.getBigDecimal("price"),
                rs.getBigDecimal("quantity"),
                rs.getInt("leverage"),
                rs.getBigDecimal("reserved_margin"),
                rs.getBigDecimal("reserved_fee"),
                rs.getString("source"),
                rs.getString("status")
        );
    }

    private static OrderView orderRow(ResultSet rs) throws SQLException {
        return new OrderView(
                rs.getLong("order_id"),
                rs.getString("client_order_id"),
                rs.getString("symbol"),
                Side.valueOf(rs.getString("side")),
                PositionAction.valueOf(rs.getString("position_action")),
                PositionSide.valueOf(rs.getString("position_side")),
                OrderType.valueOf(rs.getString("order_type")),
                OrderTimeInForce.valueOf(rs.getString("time_in_force")),
                rs.getBigDecimal("price"),
                rs.getBigDecimal("quantity"),
                rs.getBigDecimal("filled_quantity"),
                rs.getBigDecimal("average_fill_price"),
                rs.getInt("leverage"),
                rs.getString("source"),
                rs.getString("status"),
                rs.getString("reject_reason"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }

    public record NewOrder(
            String clientOrderId,
            String symbol,
            Side side,
            PositionAction action,
            OrderType type,
            OrderTimeInForce timeInForce,
            BigDecimal price,
            BigDecimal quantity,
            int leverage
    ) {
    }

    public record ContractMarket(
            String symbol,
            String underlyingAsset,
            String quoteAsset,
            int priceScale,
            int quantityScale,
            int maxLeverage,
            BigDecimal maintenanceMarginRate,
            BigDecimal takerFeeRate,
            BigDecimal fundingRate,
            String status,
            BigDecimal markPrice,
            BigDecimal bestBid,
            BigDecimal bestAsk,
            Instant exchangeTimestamp,
            String priceSource,
            String error
    ) {
        private static ContractMarket from(
                Contract contract,
                PerpetualPriceService.Quote quote,
                String error
        ) {
            return new ContractMarket(
                    contract.symbol(),
                    contract.underlyingAsset(),
                    contract.quoteAsset(),
                    contract.priceScale(),
                    contract.quantityScale(),
                    contract.maxLeverage(),
                    contract.maintenanceMarginRate(),
                    contract.takerFeeRate(),
                    contract.fundingRate(),
                    contract.status(),
                    quote == null ? null : quote.markPrice(),
                    quote == null ? null : quote.bestBid(),
                    quote == null ? null : quote.bestAsk(),
                    quote == null ? null : quote.exchangeTimestamp(),
                    quote == null ? null : quote.source(),
                    error
            );
        }
    }

    public record PerpetualSnapshot(
            BigDecimal walletBalance,
            BigDecimal availableBalance,
            BigDecimal lockedMargin,
            BigDecimal isolatedMargin,
            BigDecimal unrealizedPnl,
            BigDecimal equity,
            List<PositionView> positions
    ) {
    }

    public record PositionView(
            long positionId,
            String symbol,
            PositionSide side,
            BigDecimal quantity,
            BigDecimal frozenQuantity,
            BigDecimal averageEntryPrice,
            BigDecimal markPrice,
            BigDecimal isolatedMargin,
            BigDecimal leverage,
            BigDecimal unrealizedPnl,
            BigDecimal realizedPnl,
            BigDecimal liquidationPrice,
            Instant updatedAt
    ) {
    }

    public record OrderView(
            long orderId,
            String clientOrderId,
            String symbol,
            Side side,
            PositionAction positionAction,
            PositionSide positionSide,
            OrderType type,
            OrderTimeInForce timeInForce,
            BigDecimal price,
            BigDecimal quantity,
            BigDecimal filledQuantity,
            BigDecimal averageFillPrice,
            int leverage,
            String source,
            String status,
            String rejectReason,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record FillView(
            long fillId,
            long orderId,
            String symbol,
            PositionSide positionSide,
            BigDecimal executionPrice,
            BigDecimal quantity,
            BigDecimal fee,
            BigDecimal realizedPnl,
            String liquidityRole,
            Instant createdAt
    ) {
    }

    public record LedgerEntryView(
            long entryId,
            String entryType,
            BigDecimal amount,
            BigDecimal walletBalanceAfter,
            String referenceType,
            String referenceId,
            Instant createdAt
    ) {
    }

    public record PositionHistoryView(
            long positionId,
            String symbol,
            PositionSide side,
            BigDecimal averageEntryPrice,
            BigDecimal averageExitPrice,
            BigDecimal closedQuantity,
            BigDecimal realizedPnl,
            BigDecimal leverage,
            String status,
            Instant openedAt,
            Instant closedAt
    ) {
    }

    private record Contract(
            String symbol,
            String underlyingAsset,
            String quoteAsset,
            String okxInstrumentId,
            int priceScale,
            int quantityScale,
            int maxLeverage,
            BigDecimal maintenanceMarginRate,
            BigDecimal takerFeeRate,
            BigDecimal fundingRate,
            String status
    ) {
    }

    private record Account(
            long userId,
            BigDecimal walletBalance,
            BigDecimal availableBalance,
            BigDecimal lockedMargin
    ) {
    }

    private record PositionRecord(
            long positionId,
            long userId,
            String symbol,
            PositionSide side,
            BigDecimal quantity,
            BigDecimal frozenQuantity,
            BigDecimal averageEntryPrice,
            BigDecimal isolatedMargin,
            BigDecimal leverage,
            BigDecimal realizedPnl,
            BigDecimal closedQuantity,
            BigDecimal averageExitPrice,
            String status,
            Instant lastFundingAt,
            Instant updatedAt
    ) {
    }

    private record OrderRecord(
            long orderId,
            String clientOrderId,
            long userId,
            String symbol,
            Side side,
            PositionAction action,
            PositionSide positionSide,
            OrderType type,
            BigDecimal price,
            BigDecimal quantity,
            int leverage,
            BigDecimal reservedMargin,
            BigDecimal reservedFee,
            String source,
            String status
    ) {
    }
}
