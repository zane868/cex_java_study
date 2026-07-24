package com.zood.cex.asset.service;

import com.zood.cex.auth.security.SupabaseUserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class ChainDepositService {
    private static final int REQUIRED_CONFIRMATIONS = 3;
    private final JdbcTemplate jdbcTemplate;
    private final CustodialWalletService custodialWalletService;

    @Transactional
    public WalletOverview walletOverview(SupabaseUserPrincipal principal) {
        long userId = ensureUser(principal);
        List<SupportedDepositAsset> supportedAssets = supportedAssets();
        for (SupportedDepositAsset asset : supportedAssets) {
            ensureAssetAccount(userId, asset);
            ensureDepositAddress(userId, asset);
        }
        List<WalletAsset> assets = jdbcTemplate.query("""
                        select
                            account.asset,
                            account.chain,
                            account.network,
                            account.available,
                            account.frozen,
                            coalesce(address.address, '') as address
                        from user_asset_accounts account
                        left join lateral (
                            select wallet.address
                            from hot_wallet_addresses wallet
                            where wallet.assigned_user_id = account.user_id
                              and wallet.chain = account.chain
                              and wallet.encrypted_private_key is not null
                            order by wallet.assigned_at asc
                            limit 1
                        ) address on true
                        where account.user_id = ?
                        order by account.asset, account.chain, account.network
                        """,
                (rs, rowNum) -> new WalletAsset(
                        rs.getString("asset"),
                        rs.getString("chain"),
                        rs.getString("network"),
                        rs.getBigDecimal("available").toPlainString(),
                        rs.getBigDecimal("frozen").toPlainString(),
                        rs.getString("address"),
                        networkLabel(rs.getString("chain"), rs.getString("network"))
                ),
                userId
        );
        List<ChainWallet> chainWallets = jdbcTemplate.query("""
                        select chain, network, address, wallet_scheme
                        from hot_wallet_addresses
                        where assigned_user_id = ?
                          and encrypted_private_key is not null
                        order by case chain when 'EVM' then 1 when 'SOLANA' then 2 when 'TRON' then 3 else 4 end
                        """,
                (rs, rowNum) -> new ChainWallet(
                        rs.getString("chain"),
                        rs.getString("network"),
                        rs.getString("address"),
                        rs.getString("wallet_scheme")
                ),
                userId
        );
        BigDecimal volume30dUsd = jdbcTemplate.queryForObject("""
                        select coalesce(sum(abs(quote_delta)), 0)
                        from spot_asset_settlements
                        where user_id = ?
                          and created_at >= now() - interval '30 days'
                        """,
                BigDecimal.class,
                userId
        );
        return new WalletOverview(
                userId,
                assets,
                chainWallets,
                volume30dUsd == null ? "0" : volume30dUsd.toPlainString()
        );
    }

    @Transactional
    public ChainDeposit simulateDeposit(SupabaseUserPrincipal principal, SimulateDepositRequest request) {
        if (request.txHash() == null || request.txHash().isBlank()) {
            throw new IllegalArgumentException("txHash is required");
        }
        BigDecimal amount = request.amount();
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        long userId = ensureUser(principal);
        SupportedDepositAsset asset = supportedAsset(request.asset(), request.chain(), request.network());
        ensureAssetAccount(userId, asset);
        String address = ensureDepositAddress(userId, asset);
        int confirmations = Math.max(0, request.confirmations() == null ? REQUIRED_CONFIRMATIONS : request.confirmations());
        String status = confirmations >= REQUIRED_CONFIRMATIONS ? "CONFIRMED" : "CONFIRMING";

        jdbcTemplate.update("""
                        insert into chain_deposits(
                            tx_hash,
                            user_id,
                            asset,
                            chain,
                            network,
                            deposit_address,
                            amount,
                            confirmations,
                            required_confirmations,
                            status,
                            confirmed_at
                        )
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, case when ? = 'CONFIRMED' then now() else null end)
                        on conflict(tx_hash)
                        do update set
                            confirmations = greatest(chain_deposits.confirmations, excluded.confirmations),
                            status = case
                                when chain_deposits.credited_at is not null then 'CREDITED'
                                when greatest(chain_deposits.confirmations, excluded.confirmations) >= chain_deposits.required_confirmations then 'CONFIRMED'
                                else 'CONFIRMING'
                            end,
                            confirmed_at = case
                                when greatest(chain_deposits.confirmations, excluded.confirmations) >= chain_deposits.required_confirmations
                                then coalesce(chain_deposits.confirmed_at, now())
                                else chain_deposits.confirmed_at
                            end,
                            updated_at = now()
                        """,
                request.txHash().trim(),
                userId,
                asset.asset(),
                asset.chain(),
                asset.network(),
                address,
                amount,
                confirmations,
                REQUIRED_CONFIRMATIONS,
                status,
                status
        );
        creditConfirmedDeposit(request.txHash().trim());
        return depositByTxHash(request.txHash().trim(), userId);
    }

    @Transactional
    public ChainDeposit recordChainDeposit(DetectedChainDeposit deposit) {
        long userId = jdbcTemplate.queryForObject("""
                        select assigned_user_id
                        from hot_wallet_addresses
                        where lower(address) = lower(?)
                          and chain = ?
                          and assigned_user_id is not null
                        """,
                Long.class,
                deposit.depositAddress(),
                normalize(deposit.chain())
        );
        ensureAssetAccount(userId, supportedAsset(deposit.asset(), deposit.chain(), deposit.network()));
        int confirmations = Math.max(0, deposit.confirmations());
        String status = confirmations >= REQUIRED_CONFIRMATIONS ? "CONFIRMED" : "CONFIRMING";
        jdbcTemplate.update("""
                        insert into chain_deposits(
                            tx_hash,
                            user_id,
                            asset,
                            chain,
                            network,
                            deposit_address,
                            amount,
                            confirmations,
                            required_confirmations,
                            status,
                            detected_at,
                            confirmed_at
                        )
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, coalesce(?, now()), case when ? = 'CONFIRMED' then now() else null end)
                        on conflict(tx_hash)
                        do update set
                            confirmations = greatest(chain_deposits.confirmations, excluded.confirmations),
                            status = case
                                when chain_deposits.credited_at is not null then 'CREDITED'
                                when greatest(chain_deposits.confirmations, excluded.confirmations) >= chain_deposits.required_confirmations then 'CONFIRMED'
                                else 'CONFIRMING'
                            end,
                            confirmed_at = case
                                when greatest(chain_deposits.confirmations, excluded.confirmations) >= chain_deposits.required_confirmations
                                then coalesce(chain_deposits.confirmed_at, now())
                                else chain_deposits.confirmed_at
                            end,
                            updated_at = now()
                        """,
                deposit.txHash().trim(),
                userId,
                normalize(deposit.asset()),
                normalize(deposit.chain()),
                normalize(deposit.network()),
                deposit.depositAddress(),
                deposit.amount(),
                confirmations,
                REQUIRED_CONFIRMATIONS,
                status,
                deposit.detectedAt() == null ? null : Timestamp.from(deposit.detectedAt()),
                status
        );
        creditConfirmedDeposit(deposit.txHash().trim());
        return depositByTxHash(deposit.txHash().trim(), userId);
    }

    public List<ChainDeposit> deposits(SupabaseUserPrincipal principal) {
        long userId = ensureUser(principal);
        return jdbcTemplate.query("""
                        select id, tx_hash, asset, chain, network, deposit_address, amount, confirmations,
                               required_confirmations, status, detected_at, confirmed_at, credited_at
                        from chain_deposits
                        where user_id = ?
                        order by created_at desc
                        limit 50
                        """,
                (rs, rowNum) -> new ChainDeposit(
                        rs.getLong("id"),
                        rs.getString("tx_hash"),
                        rs.getString("asset"),
                        rs.getString("chain"),
                        rs.getString("network"),
                        rs.getString("deposit_address"),
                        rs.getBigDecimal("amount").toPlainString(),
                        rs.getInt("confirmations"),
                        rs.getInt("required_confirmations"),
                        rs.getString("status"),
                        instant(rs, "detected_at"),
                        instant(rs, "confirmed_at"),
                        instant(rs, "credited_at")
                ),
                userId
        );
    }

    private void creditConfirmedDeposit(String txHash) {
        List<Integer> credited = jdbcTemplate.query("""
                        update user_asset_accounts account
                           set available = account.available + deposit.amount,
                               updated_at = now()
                          from chain_deposits deposit
                         where deposit.tx_hash = ?
                           and deposit.status = 'CONFIRMED'
                           and deposit.credited_at is null
                           and account.user_id = deposit.user_id
                           and account.asset = deposit.asset
                           and account.chain = deposit.chain
                           and account.network = deposit.network
                        returning 1
                        """,
                (rs, rowNum) -> rs.getInt(1),
                txHash
        );
        if (!credited.isEmpty()) {
            jdbcTemplate.update("""
                    update chain_deposits
                       set status = 'CREDITED',
                           credited_at = now(),
                           updated_at = now()
                     where tx_hash = ?
                    """, txHash);
        }
    }

    private ChainDeposit depositByTxHash(String txHash, long userId) {
        return jdbcTemplate.queryForObject("""
                        select id, tx_hash, asset, chain, network, deposit_address, amount, confirmations,
                               required_confirmations, status, detected_at, confirmed_at, credited_at
                        from chain_deposits
                        where tx_hash = ? and user_id = ?
                        """,
                (rs, rowNum) -> new ChainDeposit(
                        rs.getLong("id"),
                        rs.getString("tx_hash"),
                        rs.getString("asset"),
                        rs.getString("chain"),
                        rs.getString("network"),
                        rs.getString("deposit_address"),
                        rs.getBigDecimal("amount").toPlainString(),
                        rs.getInt("confirmations"),
                        rs.getInt("required_confirmations"),
                        rs.getString("status"),
                        instant(rs, "detected_at"),
                        instant(rs, "confirmed_at"),
                        instant(rs, "credited_at")
                ),
                txHash,
                userId
        );
    }

    private static Instant instant(ResultSet resultSet, String column) throws SQLException {
        Timestamp value = resultSet.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private long ensureUser(SupabaseUserPrincipal principal) {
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

    private void ensureAssetAccount(long userId, SupportedDepositAsset asset) {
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

    private String ensureDepositAddress(long userId, SupportedDepositAsset asset) {
        ChainWalletSpec walletSpec = chainWalletSpec(asset.chain());
        WalletAddressRow existing = jdbcTemplate.query("""
                        select address, encrypted_private_key, wallet_scheme
                        from hot_wallet_addresses
                        where assigned_user_id = ?
                          and chain = ?
                          and encrypted_private_key is not null
                        limit 1
                        """,
                rs -> rs.next()
                        ? new WalletAddressRow(
                        rs.getString("address"),
                        rs.getString("encrypted_private_key"),
                        rs.getString("wallet_scheme")
                )
                        : null,
                userId,
                walletSpec.chain()
        );
        if (existing != null && isUsableWalletRow(walletSpec, existing)) {
            return existing.address();
        }
        if (existing != null) {
            throw new IllegalStateException("existing custodial wallet has an incompatible key scheme");
        }
        for (int attempt = 0; attempt < 3; attempt++) {
            CustodialWalletService.GeneratedWallet generated = custodialWalletService.generate(
                    walletSpec.asset(),
                    walletSpec.chain(),
                    walletSpec.network()
            );
            List<String> inserted = jdbcTemplate.query("""
                        insert into hot_wallet_addresses(
                            asset,
                            chain,
                            network,
                            address,
                            encrypted_private_key,
                            encryption_iv,
                            encryption_key_version,
                            wallet_scheme,
                            assigned_user_id,
                            assigned_at
                        )
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, now())
                        on conflict do nothing
                        returning address
                        """,
                    (rs, rowNum) -> rs.getString("address"),
                    generated.asset(),
                    generated.chain(),
                    generated.network(),
                    generated.address(),
                    generated.encryptedPrivateKey(),
                    generated.encryptionIv(),
                    generated.encryptionKeyVersion(),
                    generated.walletScheme(),
                    userId
            );
            if (!inserted.isEmpty()) {
                return inserted.getFirst();
            }
            String winner = existingChainWalletAddress(userId, walletSpec);
            if (winner != null) {
                return winner;
            }
        }
        throw new IllegalStateException("failed to create a unique custodial wallet address");
    }

    private String existingChainWalletAddress(long userId, ChainWalletSpec walletSpec) {
        return jdbcTemplate.query("""
                        select address
                        from hot_wallet_addresses
                        where assigned_user_id = ?
                          and chain = ?
                          and encrypted_private_key is not null
                          and wallet_scheme = ?
                        limit 1
                        """,
                rs -> rs.next() ? rs.getString("address") : null,
                userId,
                walletSpec.chain(),
                walletSpec.walletScheme()
        );
    }

    private static List<SupportedDepositAsset> supportedAssets() {
        return List.of(
                new SupportedDepositAsset("ETH", "EVM", "SEPOLIA"),
                new SupportedDepositAsset("ETH", "EVM", "BASE_SEPOLIA"),
                new SupportedDepositAsset("USDT", "EVM", "SEPOLIA"),
                new SupportedDepositAsset("USDT", "EVM", "BASE_SEPOLIA"),
                new SupportedDepositAsset("SOL", "SOLANA", "DEVNET"),
                new SupportedDepositAsset("USDT", "SOLANA", "DEVNET"),
                new SupportedDepositAsset("TRX", "TRON", "NILE"),
                new SupportedDepositAsset("USDT", "TRON", "NILE")
        );
    }

    private static SupportedDepositAsset supportedAsset(String asset, String chain, String network) {
        String normalizedAsset = normalize(asset);
        String normalizedChain = normalize(chain);
        String normalizedNetwork = normalize(network);
        return supportedAssets().stream()
                .filter(item -> item.asset().equals(normalizedAsset)
                        && item.chain().equals(normalizedChain)
                        && item.network().equals(normalizedNetwork))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unsupported deposit asset/network"));
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private static String networkLabel(String chain, String network) {
        if ("EVM".equals(chain) && "SEPOLIA".equals(network)) {
            return "Sepolia";
        }
        if ("EVM".equals(chain) && "BASE_SEPOLIA".equals(network)) {
            return "Base Sepolia";
        }
        if ("SOLANA".equals(chain) && "DEVNET".equals(network)) {
            return "Solana Devnet";
        }
        if ("TRON".equals(chain) && "NILE".equals(network)) {
            return "Tron Nile";
        }
        return chain + " " + network;
    }

    private static boolean isUsableWalletRow(ChainWalletSpec walletSpec, WalletAddressRow existing) {
        if (existing.encryptedPrivateKey() == null || existing.encryptedPrivateKey().isBlank()) {
            return false;
        }
        return walletSpec.walletScheme().equals(existing.walletScheme());
    }

    private static ChainWalletSpec chainWalletSpec(String chain) {
        return switch (chain) {
            case "EVM" -> new ChainWalletSpec("ETH", "EVM", "SEPOLIA", "EVM_SECP256K1_CUSTODIAL");
            case "SOLANA" -> new ChainWalletSpec("SOL", "SOLANA", "DEVNET", "SOLANA_ED25519_CUSTODIAL");
            case "TRON" -> new ChainWalletSpec("TRX", "TRON", "NILE", "TRON_SECP256K1_CUSTODIAL");
            default -> throw new IllegalArgumentException("unsupported custodial wallet chain: " + chain);
        };
    }

    public record SupportedDepositAsset(String asset, String chain, String network) {
    }

    public record WalletOverview(
            long userId,
            List<WalletAsset> assets,
            List<ChainWallet> chainWallets,
            String volume30dUsd
    ) {
    }

    public record ChainWallet(String chain, String network, String address, String walletScheme) {
    }

    public record WalletAsset(
            String asset,
            String chain,
            String network,
            String available,
            String frozen,
            String address,
            String label
    ) {
    }

    public record SimulateDepositRequest(
            String asset,
            String chain,
            String network,
            String txHash,
            BigDecimal amount,
            Integer confirmations
    ) {
    }

    public record ChainDeposit(
            long id,
            String txHash,
            String asset,
            String chain,
            String network,
            String depositAddress,
            String amount,
            int confirmations,
            int requiredConfirmations,
            String status,
            Instant detectedAt,
            Instant confirmedAt,
            Instant creditedAt
    ) {
    }

    public record DetectedChainDeposit(
            String txHash,
            String asset,
            String chain,
            String network,
            String depositAddress,
            BigDecimal amount,
            int confirmations,
            Instant detectedAt
    ) {
    }

    private record WalletAddressRow(String address, String encryptedPrivateKey, String walletScheme) {
    }

    private record ChainWalletSpec(String asset, String chain, String network, String walletScheme) {
    }
}
