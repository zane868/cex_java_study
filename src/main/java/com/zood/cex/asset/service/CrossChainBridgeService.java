package com.zood.cex.asset.service;

import com.zood.cex.auth.security.SupabaseUserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CrossChainBridgeService {
    private static final int MAX_HISTORY_ROWS = 100;
    private static final int MAX_STATUS_POLLS_PER_RUN = 20;

    private final JdbcTemplate jdbcTemplate;
    private final Aes256PrivateKeyCipher privateKeyCipher;
    private final LayerZeroOftProcessClient layerZeroClient;
    private final LayerZeroScanClient layerZeroScanClient;

    @Value("${app.chain-scanner.evm-sepolia-rpc-url}")
    private String sepoliaRpcUrl;

    @Value("${app.chain-scanner.evm-base-sepolia-rpc-url}")
    private String baseSepoliaRpcUrl;

    @Value("${app.chain-scanner.solana-devnet-rpc-url}")
    private String solanaDevnetRpcUrl;

    @Value("${app.bridge.layerzero.tron-shasta-rpc-url}")
    private String tronShastaRpcUrl;

    public List<BridgeRoute> routes() {
        return jdbcTemplate.query("""
                        select route_id, asset, source_chain, source_network,
                               destination_chain, destination_network,
                               minimum_amount, maximum_amount, fixed_fee, fee_rate,
                               estimated_seconds, status, protocol,
                               source_endpoint_id, destination_endpoint_id
                        from cross_chain_bridge_routes
                        where protocol = 'LAYERZERO_V2_OFT'
                          and status in ('PENDING', 'ACTIVE')
                        order by source_endpoint_id, destination_endpoint_id
                        """,
                (rs, rowNum) -> route(rs)
        );
    }

    public List<ProtocolDeployment> deployments() {
        return jdbcTemplate.query("""
                        select protocol, asset, chain, network, endpoint_id,
                               contract_address, program_id, token_mint, oft_store,
                               explorer_base_url, status, deployed_tx_hash
                        from bridge_protocol_deployments
                        where protocol = 'LAYERZERO_V2_OFT'
                        order by endpoint_id
                        """,
                (rs, rowNum) -> deployment(rs)
        );
    }

    public List<BridgeTransfer> transfers(SupabaseUserPrincipal principal, int limit) {
        long userId = ensureUser(principal);
        int boundedLimit = Math.max(1, Math.min(MAX_HISTORY_ROWS, limit));
        return jdbcTemplate.query(transferSelect() + """
                        where user_id = ?
                        order by created_at desc
                        limit ?
                        """,
                (rs, rowNum) -> transfer(rs),
                userId,
                boundedLimit
        );
    }

    public BridgeQuote quote(SupabaseUserPrincipal principal, BridgeRequest request) {
        long userId = ensureUser(principal);
        PreparedBridge prepared = prepare(userId, normalize(request), false);
        return prepared.quote();
    }

    public FaucetClaim claimSepoliaTestTokens(SupabaseUserPrincipal principal) {
        long userId = ensureUser(principal);
        ProtocolDeployment deployment = activeDeployment("EVM", "SEPOLIA");
        CustodialWallet wallet = requireWallet(userId, "EVM");
        String privateKey = privateKeyCipher.decrypt(new Aes256PrivateKeyCipher.EncryptedSecret(
                wallet.encryptedPrivateKey(),
                wallet.encryptionIv(),
                wallet.encryptionKeyVersion()
        ));
        LayerZeroOftProcessClient.BridgeCommand command = new LayerZeroOftProcessClient.BridgeCommand(
                null,
                "EVM",
                deployment.endpointId(),
                null,
                rpcUrl("EVM", "SEPOLIA"),
                deployment.onChainAddress(),
                null,
                null,
                null,
                null,
                null,
                null
        );
        LayerZeroOftProcessClient.BridgeExecutionResult result = layerZeroClient.faucet(command, privateKey);
        return new FaucetClaim(wallet.address(), result.txHash(), new BigDecimal("1000.000000"));
    }

    public BridgeTransfer transfer(SupabaseUserPrincipal principal, BridgeRequest request) {
        long userId = ensureUser(principal);
        NormalizedRequest normalized = normalize(request);
        BridgeTransfer existing = transferByClientId(userId, normalized.clientTransferId());
        if (existing != null) {
            return existing;
        }

        PreparedBridge prepared = prepare(userId, normalized, true);
        String transferId = "lz-" + UUID.randomUUID();
        List<String> inserted = jdbcTemplate.query("""
                        insert into cross_chain_bridge_transfers(
                            transfer_id, client_transfer_id, user_id, route_id, asset,
                            source_chain, source_network, destination_chain, destination_network,
                            amount, fee_amount, receive_amount, status, protocol,
                            source_endpoint_id, destination_endpoint_id,
                            source_contract_address, destination_contract_address,
                            source_wallet_address, destination_wallet_address,
                            protocol_fee_native, protocol_status
                        )
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'CREATED', 'LAYERZERO_V2_OFT',
                                ?, ?, ?, ?, ?, ?, ?, 'CREATED')
                        on conflict(user_id, client_transfer_id) do nothing
                        returning transfer_id
                        """,
                (rs, rowNum) -> rs.getString(1),
                transferId,
                normalized.clientTransferId(),
                userId,
                prepared.route().routeId(),
                normalized.asset(),
                normalized.sourceChain(),
                normalized.sourceNetwork(),
                normalized.destinationChain(),
                normalized.destinationNetwork(),
                prepared.quote().amount(),
                prepared.quote().feeAmount(),
                prepared.quote().receiveAmount(),
                prepared.route().sourceEndpointId(),
                prepared.route().destinationEndpointId(),
                prepared.sourceDeployment().onChainAddress(),
                prepared.destinationDeployment().onChainAddress(),
                prepared.sourceWallet().address(),
                prepared.destinationWallet().address(),
                decimalInteger(prepared.executionQuote().nativeFee())
        );
        if (inserted.isEmpty()) {
            BridgeTransfer concurrent = transferByClientId(userId, normalized.clientTransferId());
            if (concurrent == null) {
                throw new IllegalStateException("bridge transfer idempotency conflict");
            }
            return concurrent;
        }

        try {
            LayerZeroOftProcessClient.BridgeExecutionResult result = layerZeroClient.send(
                    prepared.command(),
                    prepared.privateKeyMaterial()
            );
            if (result.txHash() == null || result.txHash().isBlank()) {
                throw new IllegalStateException("LayerZero source transaction hash is missing");
            }
            jdbcTemplate.update("""
                            update cross_chain_bridge_transfers
                               set status = 'SOURCE_SUBMITTED',
                                   protocol_status = 'INFLIGHT',
                                   source_tx_hash = ?,
                                   message_guid = ?,
                                   protocol_fee_native = coalesce(?, protocol_fee_native),
                                   last_status_check_at = now()
                             where transfer_id = ?
                            """,
                    result.txHash(),
                    result.guid(),
                    decimalInteger(result.nativeFee()),
                    transferId
            );
            return transferById(transferId, userId);
        } catch (RuntimeException exception) {
            jdbcTemplate.update("""
                            update cross_chain_bridge_transfers
                               set status = 'FAILED',
                                   protocol_status = 'SOURCE_REJECTED',
                                   failure_reason = ?,
                                   completed_at = now()
                             where transfer_id = ?
                            """,
                    safeFailure(exception.getMessage()),
                    transferId
            );
            throw exception;
        }
    }

    @Scheduled(fixedDelayString = "${app.bridge.layerzero.status-poll-interval-ms:15000}")
    public void refreshOnChainStatuses() {
        List<StatusPollRow> rows = jdbcTemplate.query("""
                        select transfer_id, source_tx_hash
                        from cross_chain_bridge_transfers
                        where protocol = 'LAYERZERO_V2_OFT'
                          and source_tx_hash is not null
                          and status in ('SOURCE_SUBMITTED', 'SOURCE_CONFIRMED', 'DVN_VERIFIED', 'BLOCKED')
                          and (
                                last_status_check_at is null
                                or last_status_check_at < now() - interval '10 seconds'
                          )
                        order by coalesce(last_status_check_at, created_at)
                        limit ?
                        """,
                (rs, rowNum) -> new StatusPollRow(
                        rs.getString("transfer_id"),
                        rs.getString("source_tx_hash")
                ),
                MAX_STATUS_POLLS_PER_RUN
        );
        for (StatusPollRow row : rows) {
            try {
                refreshStatus(row);
            } catch (RuntimeException ignored) {
                jdbcTemplate.update("""
                                update cross_chain_bridge_transfers
                                   set last_status_check_at = now()
                                 where transfer_id = ?
                                """,
                        row.transferId()
                );
            }
        }
    }

    private void refreshStatus(StatusPollRow row) {
        LayerZeroScanClient.MessageStatus status = layerZeroScanClient.bySourceTransaction(row.sourceTransactionHash());
        if (status == null) {
            jdbcTemplate.update("""
                            update cross_chain_bridge_transfers
                               set last_status_check_at = now()
                             where transfer_id = ?
                            """,
                    row.transferId()
            );
            return;
        }
        String state = mapState(status);
        boolean terminal = "DELIVERED".equals(state) || "FAILED".equals(state);
        jdbcTemplate.update("""
                        update cross_chain_bridge_transfers
                           set status = ?,
                               protocol_status = ?,
                               message_guid = coalesce(message_guid, ?),
                               destination_tx_hash = coalesce(?, destination_tx_hash),
                               source_confirmed_at = case
                                   when ? in ('SOURCE_CONFIRMED', 'DVN_VERIFIED', 'DELIVERED')
                                   then coalesce(source_confirmed_at, now())
                                   else source_confirmed_at
                               end,
                               delivered_at = case when ? = 'DELIVERED' then coalesce(delivered_at, now()) else delivered_at end,
                               completed_at = case when ? then coalesce(completed_at, now()) else completed_at end,
                               last_status_check_at = now()
                         where transfer_id = ?
                        """,
                state,
                status.messageStatus(),
                status.guid(),
                status.destinationTransactionHash(),
                state,
                state,
                terminal,
                row.transferId()
        );
    }

    private PreparedBridge prepare(long userId, NormalizedRequest normalized, boolean requireFunds) {
        BridgeRoute route = activeRoute(normalized);
        CrossChainBridgeCalculator.Quote calculated = calculate(route, normalized.amount());
        ProtocolDeployment sourceDeployment = activeDeployment(normalized.sourceChain(), normalized.sourceNetwork());
        ProtocolDeployment destinationDeployment = activeDeployment(
                normalized.destinationChain(),
                normalized.destinationNetwork()
        );
        CustodialWallet sourceWallet = requireWallet(userId, normalized.sourceChain());
        CustodialWallet destinationWallet = requireWallet(userId, normalized.destinationChain());
        String privateKey = privateKeyCipher.decrypt(new Aes256PrivateKeyCipher.EncryptedSecret(
                sourceWallet.encryptedPrivateKey(),
                sourceWallet.encryptionIv(),
                sourceWallet.encryptionKeyVersion()
        ));
        LayerZeroOftProcessClient.BridgeCommand command = new LayerZeroOftProcessClient.BridgeCommand(
                null,
                normalized.sourceChain(),
                route.sourceEndpointId(),
                route.destinationEndpointId(),
                rpcUrl(normalized.sourceChain(), normalized.sourceNetwork()),
                sourceDeployment.onChainAddress(),
                sourceDeployment.programId(),
                sourceDeployment.tokenMint(),
                null,
                destinationWallet.address(),
                calculated.amount().toPlainString(),
                calculated.receiveAmount().toPlainString()
        );
        LayerZeroOftProcessClient.BridgeExecutionResult protocolQuote = layerZeroClient.quote(command, privateKey);
        int decimals = protocolQuote.decimals() == null ? 6 : protocolQuote.decimals();
        BigDecimal onChainBalance = decimalUnits(protocolQuote.tokenBalance(), decimals);
        if (requireFunds && onChainBalance.compareTo(calculated.amount()) < 0) {
            throw new IllegalArgumentException("insufficient on-chain ytUSDT balance");
        }
        BigInteger nativeBalance = integer(protocolQuote.nativeBalance());
        BigInteger nativeFee = integer(protocolQuote.nativeFee());
        if (requireFunds && nativeBalance.compareTo(nativeFee) < 0) {
            throw new IllegalArgumentException("insufficient source-chain native gas balance");
        }
        BridgeQuote quote = new BridgeQuote(
                route,
                calculated.amount(),
                calculated.feeAmount(),
                calculated.receiveAmount(),
                onChainBalance,
                protocolQuote.nativeFee(),
                protocolQuote.nativeBalance(),
                sourceWallet.address(),
                destinationWallet.address()
        );
        return new PreparedBridge(
                route,
                sourceDeployment,
                destinationDeployment,
                sourceWallet,
                destinationWallet,
                privateKey,
                command,
                protocolQuote,
                quote
        );
    }

    private CrossChainBridgeCalculator.Quote calculate(BridgeRoute route, BigDecimal amount) {
        if (amount == null || amount.compareTo(route.minimumAmount()) < 0 || amount.compareTo(route.maximumAmount()) > 0) {
            throw new IllegalArgumentException(
                    "amount must be between "
                            + route.minimumAmount().toPlainString()
                            + " and "
                            + route.maximumAmount().toPlainString()
            );
        }
        return CrossChainBridgeCalculator.quote(amount, route.fixedFee(), route.feeRate());
    }

    private BridgeRoute activeRoute(NormalizedRequest request) {
        List<BridgeRoute> routes = jdbcTemplate.query("""
                        select route_id, asset, source_chain, source_network,
                               destination_chain, destination_network,
                               minimum_amount, maximum_amount, fixed_fee, fee_rate,
                               estimated_seconds, status, protocol,
                               source_endpoint_id, destination_endpoint_id
                        from cross_chain_bridge_routes
                        where asset = ?
                          and source_chain = ?
                          and source_network = ?
                          and destination_chain = ?
                          and destination_network = ?
                          and protocol = 'LAYERZERO_V2_OFT'
                          and status = 'ACTIVE'
                        """,
                (rs, rowNum) -> route(rs),
                request.asset(),
                request.sourceChain(),
                request.sourceNetwork(),
                request.destinationChain(),
                request.destinationNetwork()
        );
        if (routes.isEmpty()) {
            throw new IllegalStateException("LayerZero route is not active or has not been wired");
        }
        return routes.getFirst();
    }

    private ProtocolDeployment activeDeployment(String chain, String network) {
        List<ProtocolDeployment> rows = jdbcTemplate.query("""
                        select protocol, asset, chain, network, endpoint_id,
                               contract_address, program_id, token_mint, oft_store,
                               explorer_base_url, status, deployed_tx_hash
                        from bridge_protocol_deployments
                        where protocol = 'LAYERZERO_V2_OFT'
                          and asset = 'YTUSDT'
                          and chain = ?
                          and network = ?
                          and status = 'ACTIVE'
                        """,
                (rs, rowNum) -> deployment(rs),
                chain,
                network
        );
        if (rows.isEmpty() || rows.getFirst().onChainAddress() == null) {
            throw new IllegalStateException("LayerZero deployment is not active for " + chain + ":" + network);
        }
        return rows.getFirst();
    }

    private CustodialWallet requireWallet(long userId, String chain) {
        List<CustodialWallet> rows = jdbcTemplate.query("""
                        select address, encrypted_private_key, encryption_iv,
                               encryption_key_version, wallet_scheme
                        from hot_wallet_addresses
                        where assigned_user_id = ?
                          and chain = ?
                          and encrypted_private_key is not null
                          and encryption_iv is not null
                        order by assigned_at
                        limit 1
                        """,
                (rs, rowNum) -> new CustodialWallet(
                        rs.getString("address"),
                        rs.getString("encrypted_private_key"),
                        rs.getString("encryption_iv"),
                        rs.getString("encryption_key_version"),
                        rs.getString("wallet_scheme")
                ),
                userId,
                chain
        );
        if (rows.isEmpty()) {
            throw new IllegalStateException("custodial wallet is not initialized for " + chain);
        }
        return rows.getFirst();
    }

    private long ensureUser(SupabaseUserPrincipal principal) {
        if (principal == null || principal.userId() == null || principal.userId().isBlank()) {
            throw new IllegalStateException("Supabase login required");
        }
        jdbcTemplate.update("""
                        insert into users(provider, provider_user_id, email, display_name, status)
                        values ('supabase', ?, ?, coalesce(?, ?), 'ACTIVE')
                        on conflict(provider, provider_user_id)
                        do update set email = excluded.email, display_name = excluded.display_name
                        """,
                principal.userId(),
                principal.email(),
                principal.email(),
                principal.userId()
        );
        return jdbcTemplate.queryForObject(
                "select user_id from users where provider = 'supabase' and provider_user_id = ?",
                Long.class,
                principal.userId()
        );
    }

    private BridgeTransfer transferByClientId(long userId, String clientTransferId) {
        List<BridgeTransfer> rows = jdbcTemplate.query(transferSelect() + """
                        where user_id = ? and client_transfer_id = ?
                        """,
                (rs, rowNum) -> transfer(rs),
                userId,
                clientTransferId
        );
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private BridgeTransfer transferById(String transferId, long userId) {
        return jdbcTemplate.queryForObject(transferSelect() + """
                        where transfer_id = ? and user_id = ?
                        """,
                (rs, rowNum) -> transfer(rs),
                transferId,
                userId
        );
    }

    private static String transferSelect() {
        return """
                select transfer_id, client_transfer_id, asset,
                       source_chain, source_network, destination_chain, destination_network,
                       amount, fee_amount, receive_amount,
                       source_balance_after, destination_balance_after,
                       status, failure_reason, created_at, completed_at,
                       protocol, source_endpoint_id, destination_endpoint_id,
                       source_contract_address, destination_contract_address,
                       source_wallet_address, destination_wallet_address,
                       source_tx_hash, message_guid, destination_tx_hash,
                       protocol_status, protocol_fee_native,
                       source_confirmed_at, delivered_at
                from cross_chain_bridge_transfers
                """;
    }

    private String rpcUrl(String chain, String network) {
        return switch (chain + ":" + network) {
            case "EVM:SEPOLIA" -> sepoliaRpcUrl;
            case "EVM:BASE_SEPOLIA" -> baseSepoliaRpcUrl;
            case "SOLANA:DEVNET" -> solanaDevnetRpcUrl;
            case "TRON:SHASTA" -> tronShastaRpcUrl;
            default -> throw new IllegalArgumentException("unsupported LayerZero source network");
        };
    }

    private static NormalizedRequest normalize(BridgeRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("bridge request is required");
        }
        String clientTransferId = request.clientTransferId() == null ? "" : request.clientTransferId().trim();
        if (!clientTransferId.matches("[A-Za-z0-9._:-]{8,100}")) {
            throw new IllegalArgumentException("clientTransferId format is invalid");
        }
        String asset = normalizeValue(request.asset());
        if (!"YTUSDT".equals(asset)) {
            throw new IllegalArgumentException("only LayerZero test token ytUSDT is supported");
        }
        String sourceChain = normalizeValue(request.sourceChain());
        String sourceNetwork = normalizeValue(request.sourceNetwork());
        String destinationChain = normalizeValue(request.destinationChain());
        String destinationNetwork = normalizeValue(request.destinationNetwork());
        if (sourceChain.equals(destinationChain) && sourceNetwork.equals(destinationNetwork)) {
            throw new IllegalArgumentException("source and destination networks must be different");
        }
        return new NormalizedRequest(
                clientTransferId,
                asset,
                sourceChain,
                sourceNetwork,
                destinationChain,
                destinationNetwork,
                request.amount()
        );
    }

    private static String normalizeValue(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private static BridgeRoute route(ResultSet rs) throws SQLException {
        return new BridgeRoute(
                rs.getLong("route_id"),
                rs.getString("asset"),
                rs.getString("source_chain"),
                rs.getString("source_network"),
                rs.getString("destination_chain"),
                rs.getString("destination_network"),
                rs.getBigDecimal("minimum_amount"),
                rs.getBigDecimal("maximum_amount"),
                rs.getBigDecimal("fixed_fee"),
                rs.getBigDecimal("fee_rate"),
                rs.getInt("estimated_seconds"),
                rs.getString("status"),
                rs.getString("protocol"),
                rs.getInt("source_endpoint_id"),
                rs.getInt("destination_endpoint_id")
        );
    }

    private static ProtocolDeployment deployment(ResultSet rs) throws SQLException {
        return new ProtocolDeployment(
                rs.getString("protocol"),
                rs.getString("asset"),
                rs.getString("chain"),
                rs.getString("network"),
                rs.getInt("endpoint_id"),
                rs.getString("contract_address"),
                rs.getString("program_id"),
                rs.getString("token_mint"),
                rs.getString("oft_store"),
                rs.getString("explorer_base_url"),
                rs.getString("status"),
                rs.getString("deployed_tx_hash")
        );
    }

    private static BridgeTransfer transfer(ResultSet rs) throws SQLException {
        return new BridgeTransfer(
                rs.getString("transfer_id"),
                rs.getString("client_transfer_id"),
                rs.getString("asset"),
                rs.getString("source_chain"),
                rs.getString("source_network"),
                rs.getString("destination_chain"),
                rs.getString("destination_network"),
                rs.getBigDecimal("amount"),
                rs.getBigDecimal("fee_amount"),
                rs.getBigDecimal("receive_amount"),
                rs.getBigDecimal("source_balance_after"),
                rs.getBigDecimal("destination_balance_after"),
                rs.getString("status"),
                rs.getString("failure_reason"),
                instant(rs, "created_at"),
                instant(rs, "completed_at"),
                rs.getString("protocol"),
                integerObject(rs, "source_endpoint_id"),
                integerObject(rs, "destination_endpoint_id"),
                rs.getString("source_contract_address"),
                rs.getString("destination_contract_address"),
                rs.getString("source_wallet_address"),
                rs.getString("destination_wallet_address"),
                rs.getString("source_tx_hash"),
                rs.getString("message_guid"),
                rs.getString("destination_tx_hash"),
                rs.getString("protocol_status"),
                rs.getBigDecimal("protocol_fee_native"),
                instant(rs, "source_confirmed_at"),
                instant(rs, "delivered_at")
        );
    }

    static String mapState(LayerZeroScanClient.MessageStatus status) {
        if ("DELIVERED".equals(status.messageStatus()) || "SUCCEEDED".equals(status.destinationStatus())) {
            return "DELIVERED";
        }
        if ("FAILED".equals(status.messageStatus()) || "FAILED".equals(status.destinationStatus())) {
            return "FAILED";
        }
        if ("BLOCKED".equals(status.messageStatus()) || "PAYLOAD_STORED".equals(status.messageStatus())) {
            return "BLOCKED";
        }
        if ("SUCCEEDED".equals(status.dvnStatus()) || "QUORUM_REACHED".equals(status.dvnStatus())) {
            return "DVN_VERIFIED";
        }
        if ("SUCCEEDED".equals(status.sourceStatus())) {
            return "SOURCE_CONFIRMED";
        }
        return "SOURCE_SUBMITTED";
    }

    private static BigDecimal decimalUnits(String value, int decimals) {
        if (value == null || value.isBlank()) {
            return BigDecimal.ZERO;
        }
        return new BigDecimal(new BigInteger(value), decimals).setScale(decimals, RoundingMode.DOWN);
    }

    private static BigInteger integer(String value) {
        return value == null || value.isBlank() ? BigInteger.ZERO : new BigInteger(value);
    }

    private static BigDecimal decimalInteger(String value) {
        return value == null || value.isBlank() ? null : new BigDecimal(new BigInteger(value));
    }

    private static Integer integerObject(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static String safeFailure(String message) {
        String value = message == null || message.isBlank() ? "LayerZero transaction failed" : message;
        return value.substring(0, Math.min(500, value.length()));
    }

    public record BridgeRequest(
            String clientTransferId,
            String asset,
            String sourceChain,
            String sourceNetwork,
            String destinationChain,
            String destinationNetwork,
            BigDecimal amount
    ) {
    }

    public record BridgeRoute(
            long routeId,
            String asset,
            String sourceChain,
            String sourceNetwork,
            String destinationChain,
            String destinationNetwork,
            BigDecimal minimumAmount,
            BigDecimal maximumAmount,
            BigDecimal fixedFee,
            BigDecimal feeRate,
            int estimatedSeconds,
            String status,
            String protocol,
            int sourceEndpointId,
            int destinationEndpointId
    ) {
    }

    public record ProtocolDeployment(
            String protocol,
            String asset,
            String chain,
            String network,
            int endpointId,
            String contractAddress,
            String programId,
            String tokenMint,
            String oftStore,
            String explorerBaseUrl,
            String status,
            String deployedTransactionHash
    ) {
        public String onChainAddress() {
            return "SOLANA".equals(chain) ? oftStore : contractAddress;
        }
    }

    public record BridgeQuote(
            BridgeRoute route,
            BigDecimal amount,
            BigDecimal feeAmount,
            BigDecimal receiveAmount,
            BigDecimal sourceAvailable,
            String protocolFeeNative,
            String sourceNativeBalance,
            String sourceWalletAddress,
            String destinationWalletAddress
    ) {
    }

    public record FaucetClaim(
            String walletAddress,
            String sourceTransactionHash,
            BigDecimal amount
    ) {
    }

    public record BridgeTransfer(
            String transferId,
            String clientTransferId,
            String asset,
            String sourceChain,
            String sourceNetwork,
            String destinationChain,
            String destinationNetwork,
            BigDecimal amount,
            BigDecimal feeAmount,
            BigDecimal receiveAmount,
            BigDecimal sourceBalanceAfter,
            BigDecimal destinationBalanceAfter,
            String status,
            String failureReason,
            Instant createdAt,
            Instant completedAt,
            String protocol,
            Integer sourceEndpointId,
            Integer destinationEndpointId,
            String sourceContractAddress,
            String destinationContractAddress,
            String sourceWalletAddress,
            String destinationWalletAddress,
            String sourceTransactionHash,
            String messageGuid,
            String destinationTransactionHash,
            String protocolStatus,
            BigDecimal protocolFeeNative,
            Instant sourceConfirmedAt,
            Instant deliveredAt
    ) {
    }

    private record NormalizedRequest(
            String clientTransferId,
            String asset,
            String sourceChain,
            String sourceNetwork,
            String destinationChain,
            String destinationNetwork,
            BigDecimal amount
    ) {
    }

    private record CustodialWallet(
            String address,
            String encryptedPrivateKey,
            String encryptionIv,
            String encryptionKeyVersion,
            String walletScheme
    ) {
    }

    private record PreparedBridge(
            BridgeRoute route,
            ProtocolDeployment sourceDeployment,
            ProtocolDeployment destinationDeployment,
            CustodialWallet sourceWallet,
            CustodialWallet destinationWallet,
            String privateKeyMaterial,
            LayerZeroOftProcessClient.BridgeCommand command,
            LayerZeroOftProcessClient.BridgeExecutionResult executionQuote,
            BridgeQuote quote
    ) {
    }

    private record StatusPollRow(String transferId, String sourceTransactionHash) {
    }
}
