package com.zood.cex.asset.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Component
public final class SolanaChainDepositScanner {
    private static final Logger LOGGER = LoggerFactory.getLogger(SolanaChainDepositScanner.class);
    private static final String CHAIN = "SOLANA";
    private static final String NETWORK = "DEVNET";
    private static final String ASSET = "SOL";
    private static final int SOL_DECIMALS = 9;

    private final JdbcTemplate jdbcTemplate;
    private final ChainDepositService chainDepositService;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final boolean enabled;
    private final String rpcUrl;
    private final int pageLimit;
    private final int maxPagesPerAddress;

    public SolanaChainDepositScanner(
            JdbcTemplate jdbcTemplate,
            ChainDepositService chainDepositService,
            ObjectMapper objectMapper,
            @Value("${app.chain-scanner.enabled:false}") boolean enabled,
            @Value("${app.chain-scanner.solana-devnet-rpc-url:https://api.devnet.solana.com}") String rpcUrl,
            @Value("${app.chain-scanner.solana-signature-page-limit:50}") int pageLimit,
            @Value("${app.chain-scanner.solana-max-pages-per-address:5}") int maxPagesPerAddress
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.chainDepositService = chainDepositService;
        this.objectMapper = objectMapper;
        this.enabled = enabled;
        this.rpcUrl = rpcUrl;
        this.pageLimit = Math.max(1, Math.min(1000, pageLimit));
        this.maxPagesPerAddress = Math.max(1, maxPagesPerAddress);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .build();
    }

    @Scheduled(fixedDelayString = "${app.chain-scanner.poll-interval-ms:15000}")
    public void scanSolanaDeposits() {
        if (!enabled || rpcUrl == null || rpcUrl.isBlank()) {
            return;
        }
        try {
            long currentSlot = currentSlot();
            for (String address : assignedAddresses()) {
                scanAddress(address, currentSlot);
            }
        } catch (Exception exception) {
            // 失败时不推进 cursor，下一轮会继续补扫。记录原因避免 RPC 故障被静默吞掉。
            LOGGER.warn("Solana deposit scan paused: network={}, reason={}", NETWORK, rootCause(exception));
        }
    }

    private static String rootCause(Exception exception) {
        Throwable cause = exception;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        return cause.getClass().getSimpleName() + (message == null || message.isBlank() ? "" : ": " + message);
    }

    private void scanAddress(String address, long currentSlot) throws Exception {
        AddressCursor cursor = cursor(address);
        List<SolanaSignature> signatures = newSignatures(address, cursor.lastSignature());
        if (signatures.isEmpty()) {
            return;
        }
        List<SolanaSignature> chronological = new ArrayList<>(signatures);
        Collections.reverse(chronological);
        for (SolanaSignature signature : chronological) {
            if (signature.failed()) {
                continue;
            }
            JsonNode transaction = transaction(signature.signature());
            BigInteger lamports = nativeLamportDelta(transaction, address);
            if (lamports.signum() <= 0) {
                continue;
            }
            chainDepositService.recordChainDeposit(new ChainDepositService.DetectedChainDeposit(
                    signature.signature(),
                    ASSET,
                    CHAIN,
                    NETWORK,
                    address,
                    scaleLamports(lamports),
                    confirmations(currentSlot, transaction.path("slot").asLong(signature.slot())),
                    detectedAt(transaction)
            ));
        }
        SolanaSignature newest = signatures.get(0);
        advanceCursor(address, newest.signature(), newest.slot());
    }

    private List<SolanaSignature> newSignatures(String address, String lastSignature) throws Exception {
        List<SolanaSignature> signatures = new ArrayList<>();
        String before = null;
        for (int page = 0; page < maxPagesPerAddress; page++) {
            ObjectNode config = objectMapper.createObjectNode();
            config.put("commitment", "confirmed");
            config.put("limit", pageLimit);
            if (before != null && !before.isBlank()) {
                config.put("before", before);
            }
            ArrayNode params = objectMapper.createArrayNode()
                    .add(address)
                    .add(config);
            JsonNode result = rpc("getSignaturesForAddress", params);
            if (!result.isArray() || result.isEmpty()) {
                break;
            }
            boolean reachedCursor = false;
            for (JsonNode item : result) {
                String signature = item.path("signature").asText("");
                if (signature.isBlank()) {
                    continue;
                }
                if (signature.equals(lastSignature)) {
                    reachedCursor = true;
                    break;
                }
                signatures.add(new SolanaSignature(
                        signature,
                        item.path("slot").asLong(0),
                        !item.path("err").isMissingNode() && !item.path("err").isNull()
                ));
            }
            if (reachedCursor || result.size() < pageLimit) {
                break;
            }
            before = result.get(result.size() - 1).path("signature").asText("");
        }
        return signatures;
    }

    private JsonNode transaction(String signature) throws Exception {
        ObjectNode config = objectMapper.createObjectNode();
        config.put("commitment", "confirmed");
        config.put("encoding", "json");
        config.put("maxSupportedTransactionVersion", 0);
        ArrayNode params = objectMapper.createArrayNode()
                .add(signature)
                .add(config);
        JsonNode result = rpc("getTransaction", params);
        if (result == null || result.isNull()) {
            throw new IllegalStateException("Solana transaction is not available yet: " + signature);
        }
        return result;
    }

    private long currentSlot() throws Exception {
        ObjectNode config = objectMapper.createObjectNode();
        config.put("commitment", "confirmed");
        return rpc("getSlot", objectMapper.createArrayNode().add(config)).asLong();
    }

    private JsonNode rpc(String method, ArrayNode params) throws Exception {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("jsonrpc", "2.0");
        payload.put("id", 1);
        payload.put("method", method);
        payload.set("params", params);
        HttpRequest request = HttpRequest.newBuilder(URI.create(rpcUrl))
                .timeout(Duration.ofSeconds(12))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)))
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        JsonNode body = objectMapper.readTree(response.body());
        if (response.statusCode() >= 400 || body.hasNonNull("error")) {
            throw new IllegalStateException("Solana RPC request failed: " + body.path("error").toString());
        }
        return body.path("result");
    }

    private List<String> assignedAddresses() {
        return jdbcTemplate.query("""
                        select address
                        from hot_wallet_addresses
                        where assigned_user_id is not null
                          and asset = ?
                          and chain = ?
                          and network = ?
                          and wallet_scheme = 'SOLANA_ED25519_CUSTODIAL'
                        order by assigned_at asc
                        """,
                (rs, rowNum) -> rs.getString("address"),
                ASSET,
                CHAIN,
                NETWORK
        );
    }

    private AddressCursor cursor(String address) {
        jdbcTemplate.update("""
                        insert into chain_scan_address_cursors(chain, network, address)
                        values (?, ?, ?)
                        on conflict(chain, network, address) do nothing
                        """,
                CHAIN,
                NETWORK,
                address
        );
        return jdbcTemplate.query("""
                        select last_signature, last_slot
                        from chain_scan_address_cursors
                        where chain = ? and network = ? and address = ?
                        """,
                rs -> rs.next()
                        ? new AddressCursor(
                        rs.getString("last_signature"),
                        rs.getBigDecimal("last_slot")
                )
                        : new AddressCursor(null, null),
                CHAIN,
                NETWORK,
                address
        );
    }

    private void advanceCursor(String address, String signature, long slot) {
        jdbcTemplate.update("""
                        update chain_scan_address_cursors
                           set last_signature = ?,
                               last_slot = greatest(coalesce(last_slot, 0), ?),
                               updated_at = now()
                         where chain = ? and network = ? and address = ?
                        """,
                signature,
                BigDecimal.valueOf(slot),
                CHAIN,
                NETWORK,
                address
        );
    }

    static BigInteger nativeLamportDelta(JsonNode transaction, String address) {
        JsonNode accountKeys = transaction.path("transaction").path("message").path("accountKeys");
        JsonNode preBalances = transaction.path("meta").path("preBalances");
        JsonNode postBalances = transaction.path("meta").path("postBalances");
        if (!accountKeys.isArray() || !preBalances.isArray() || !postBalances.isArray()) {
            return BigInteger.ZERO;
        }
        int length = Math.min(accountKeys.size(), Math.min(preBalances.size(), postBalances.size()));
        BigInteger total = BigInteger.ZERO;
        for (int index = 0; index < length; index++) {
            if (!address.equals(accountKey(accountKeys.get(index)))) {
                continue;
            }
            BigInteger pre = jsonInteger(preBalances.get(index));
            BigInteger post = jsonInteger(postBalances.get(index));
            BigInteger delta = post.subtract(pre);
            if (delta.signum() > 0) {
                total = total.add(delta);
            }
        }
        return total;
    }

    static BigDecimal scaleLamports(BigInteger lamports) {
        return new BigDecimal(lamports).divide(BigDecimal.TEN.pow(SOL_DECIMALS), SOL_DECIMALS, RoundingMode.DOWN);
    }

    static int confirmations(long currentSlot, long transactionSlot) {
        long confirmations = Math.max(0, currentSlot - transactionSlot + 1);
        return confirmations > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) confirmations;
    }

    private static Instant detectedAt(JsonNode transaction) {
        long blockTime = transaction.path("blockTime").asLong(0);
        return blockTime > 0 ? Instant.ofEpochSecond(blockTime) : Instant.now();
    }

    private static String accountKey(JsonNode node) {
        if (node.isTextual()) {
            return node.asText("");
        }
        return node.path("pubkey").asText("");
    }

    private static BigInteger jsonInteger(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return BigInteger.ZERO;
        }
        if (node.isIntegralNumber()) {
            return node.bigIntegerValue();
        }
        String value = node.asText("0");
        return value.isBlank() ? BigInteger.ZERO : new BigInteger(value);
    }

    private record AddressCursor(String lastSignature, BigDecimal lastSlot) {
    }

    private record SolanaSignature(String signature, long slot, boolean failed) {
    }
}
