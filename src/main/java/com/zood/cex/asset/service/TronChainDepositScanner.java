package com.zood.cex.asset.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Component
public final class TronChainDepositScanner {
    private static final Logger LOGGER = LoggerFactory.getLogger(TronChainDepositScanner.class);
    private static final String CHAIN = "TRON";
    private static final String NETWORK = "NILE";
    private static final String ASSET = "TRX";
    private static final int TRX_DECIMALS = 6;

    private final JdbcTemplate jdbcTemplate;
    private final ChainDepositService chainDepositService;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final boolean enabled;
    private final String apiUrl;
    private final String apiKey;
    private final int pageLimit;
    private final int maxPagesPerAddress;
    private final int maxAttempts;

    public TronChainDepositScanner(
            JdbcTemplate jdbcTemplate,
            ChainDepositService chainDepositService,
            ObjectMapper objectMapper,
            @Value("${app.chain-scanner.enabled:false}") boolean enabled,
            @Value("${app.chain-scanner.tron-nile-api-url:https://nile.trongrid.io}") String apiUrl,
            @Value("${app.chain-scanner.tron-api-key:}") String apiKey,
            @Value("${app.chain-scanner.tron-transaction-page-limit:50}") int pageLimit,
            @Value("${app.chain-scanner.tron-max-pages-per-address:5}") int maxPagesPerAddress,
            @Value("${app.chain-scanner.tron-rpc-max-attempts:2}") int maxAttempts
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.chainDepositService = chainDepositService;
        this.objectMapper = objectMapper;
        this.enabled = enabled;
        this.apiUrl = stripTrailingSlash(apiUrl);
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.pageLimit = Math.max(1, Math.min(200, pageLimit));
        this.maxPagesPerAddress = Math.max(1, maxPagesPerAddress);
        this.maxAttempts = Math.max(1, maxAttempts);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .build();
    }

    @Scheduled(fixedDelayString = "${app.chain-scanner.poll-interval-ms:15000}")
    public void scanTronDeposits() {
        if (!enabled || apiUrl == null || apiUrl.isBlank()) {
            return;
        }
        try {
            long currentBlock = currentSolidBlock();
            for (String address : assignedAddresses()) {
                try {
                    scanAddress(address, currentBlock);
                } catch (Exception exception) {
                    LOGGER.warn(
                            "Tron deposit address scan paused: network={}, address={}, reason={}",
                            NETWORK,
                            address,
                            rootCauseSummary(exception)
                    );
                }
            }
        } catch (Exception exception) {
            // TronGrid 故障时不推进 cursor；下一轮继续从上次位置补扫。
            LOGGER.warn("Tron deposit scan paused: network={}, reason={}", NETWORK, rootCauseSummary(exception));
        }
    }

    private void scanAddress(String address, long currentBlock) throws Exception {
        AddressCursor cursor = cursor(address);
        List<TronTransaction> transactions = newTransactions(address, cursor.lastSignature());
        if (transactions.isEmpty()) {
            return;
        }
        List<TronTransaction> chronological = new ArrayList<>(transactions);
        Collections.reverse(chronological);
        for (TronTransaction transaction : chronological) {
            BigInteger sun = nativeSunDelta(transaction.payload(), address);
            if (sun.signum() <= 0) {
                continue;
            }
            chainDepositService.recordChainDeposit(new ChainDepositService.DetectedChainDeposit(
                    transaction.txId(),
                    ASSET,
                    CHAIN,
                    NETWORK,
                    address,
                    scaleSun(sun),
                    confirmations(currentBlock, transaction.blockNumber()),
                    detectedAt(transaction.payload())
            ));
        }
        TronTransaction newest = transactions.get(0);
        advanceCursor(address, newest.txId(), newest.blockNumber());
    }

    private List<TronTransaction> newTransactions(String address, String lastTxId) throws Exception {
        List<TronTransaction> transactions = new ArrayList<>();
        String fingerprint = null;
        for (int page = 0; page < maxPagesPerAddress; page++) {
            JsonNode body = accountTransactions(address, fingerprint);
            JsonNode data = body.path("data");
            if (!data.isArray() || data.isEmpty()) {
                break;
            }
            boolean reachedCursor = false;
            for (JsonNode item : data) {
                String txId = item.path("txID").asText("");
                if (txId.isBlank()) {
                    continue;
                }
                if (txId.equals(lastTxId)) {
                    reachedCursor = true;
                    break;
                }
                transactions.add(new TronTransaction(txId, item.path("blockNumber").asLong(0), item));
            }
            if (reachedCursor || data.size() < pageLimit) {
                break;
            }
            fingerprint = body.path("meta").path("fingerprint").asText("");
            if (fingerprint.isBlank()) {
                break;
            }
        }
        return transactions;
    }

    private JsonNode accountTransactions(String address, String fingerprint) throws Exception {
        StringBuilder url = new StringBuilder(apiUrl)
                .append("/v1/accounts/")
                .append(address)
                .append("/transactions?only_confirmed=true&only_to=true&order_by=block_timestamp,desc&limit=")
                .append(pageLimit);
        if (fingerprint != null && !fingerprint.isBlank()) {
            url.append("&fingerprint=").append(URLEncoder.encode(fingerprint, StandardCharsets.UTF_8));
        }
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url.toString()))
                .timeout(Duration.ofSeconds(12))
                .GET();
        addTronGridApiKey(builder);
        HttpResponse<String> response = sendWithRetry("account-transactions", builder.build());
        JsonNode body = objectMapper.readTree(response.body());
        if (response.statusCode() >= 400 || body.path("success").asBoolean(true) == false) {
            throw new IllegalStateException("TronGrid account transaction request failed: " + body);
        }
        return body;
    }

    private long currentSolidBlock() throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(apiUrl + "/walletsolidity/getnowblock"))
                .timeout(Duration.ofSeconds(12))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}"));
        addTronGridApiKey(builder);
        HttpResponse<String> response = sendWithRetry("solid-block", builder.build());
        JsonNode body = objectMapper.readTree(response.body());
        if (response.statusCode() >= 400 || body.hasNonNull("Error")) {
            throw new IllegalStateException("Tron solid block request failed: " + body);
        }
        return body.path("block_header").path("raw_data").path("number").asLong(0);
    }

    private HttpResponse<String> sendWithRetry(String operation, HttpRequest request) throws Exception {
        IOException lastIoException = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                if (isTransientStatus(response.statusCode()) && attempt < maxAttempts) {
                    LOGGER.warn(
                            "Retrying TronGrid request after transient response: operation={}, status={}, attempt={}/{}",
                            operation,
                            response.statusCode(),
                            attempt,
                            maxAttempts
                    );
                    continue;
                }
                return response;
            } catch (IOException exception) {
                lastIoException = exception;
                if (attempt < maxAttempts) {
                    LOGGER.warn(
                            "Retrying TronGrid request after transient I/O failure: operation={}, attempt={}/{}, reason={}",
                            operation,
                            attempt,
                            maxAttempts,
                            exception.getClass().getSimpleName()
                    );
                }
            }
        }
        throw lastIoException == null ? new IOException("TronGrid request failed") : lastIoException;
    }

    private static boolean isTransientStatus(int statusCode) {
        return statusCode == 429 || statusCode == 502 || statusCode == 503 || statusCode == 504;
    }

    private void addTronGridApiKey(HttpRequest.Builder builder) {
        if (!apiKey.isBlank()) {
            builder.header("TRON-PRO-API-KEY", apiKey);
        }
    }

    private List<String> assignedAddresses() {
        return jdbcTemplate.query("""
                        select address
                        from hot_wallet_addresses
                        where assigned_user_id is not null
                          and asset = ?
                          and chain = ?
                          and network = ?
                          and wallet_scheme = 'TRON_SECP256K1_CUSTODIAL'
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

    private void advanceCursor(String address, String txId, long blockNumber) {
        jdbcTemplate.update("""
                        update chain_scan_address_cursors
                           set last_signature = ?,
                               last_slot = greatest(coalesce(last_slot, 0), ?),
                               updated_at = now()
                         where chain = ? and network = ? and address = ?
                        """,
                txId,
                BigDecimal.valueOf(blockNumber),
                CHAIN,
                NETWORK,
                address
        );
    }

    static BigInteger nativeSunDelta(JsonNode transaction, String address) {
        if (!successful(transaction)) {
            return BigInteger.ZERO;
        }
        JsonNode contracts = transaction.path("raw_data").path("contract");
        if (!contracts.isArray()) {
            return BigInteger.ZERO;
        }
        BigInteger total = BigInteger.ZERO;
        for (JsonNode contract : contracts) {
            if (!"TransferContract".equals(contract.path("type").asText(""))) {
                continue;
            }
            JsonNode value = contract.path("parameter").path("value");
            String toAddress = normalizeTronAddress(value.path("to_address").asText(""));
            if (!address.equals(toAddress)) {
                continue;
            }
            BigInteger amount = jsonInteger(value.path("amount"));
            if (amount.signum() > 0) {
                total = total.add(amount);
            }
        }
        return total;
    }

    static BigDecimal scaleSun(BigInteger sun) {
        return new BigDecimal(sun).divide(BigDecimal.TEN.pow(TRX_DECIMALS), TRX_DECIMALS, RoundingMode.DOWN);
    }

    static int confirmations(long currentBlock, long transactionBlock) {
        long confirmations = Math.max(0, currentBlock - transactionBlock + 1);
        return confirmations > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) confirmations;
    }

    private static boolean successful(JsonNode transaction) {
        JsonNode ret = transaction.path("ret");
        if (!ret.isArray() || ret.isEmpty()) {
            return true;
        }
        for (JsonNode item : ret) {
            String result = item.path("contractRet").asText("SUCCESS");
            if (!"SUCCESS".equalsIgnoreCase(result)) {
                return false;
            }
        }
        return true;
    }

    private static Instant detectedAt(JsonNode transaction) {
        long timestampMillis = transaction.path("block_timestamp").asLong(0);
        return timestampMillis > 0 ? Instant.ofEpochMilli(timestampMillis) : Instant.now();
    }

    private static String normalizeTronAddress(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String clean = value.trim();
        if (clean.startsWith("T")) {
            return clean;
        }
        return TronKeyUtils.addressFromHex(clean);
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

    private static String stripTrailingSlash(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    private static String rootCauseSummary(Throwable throwable) {
        Throwable root = throwable;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        String message = root.getMessage();
        return root.getClass().getSimpleName() + (message == null || message.isBlank() ? "" : ": " + message);
    }

    private record AddressCursor(String lastSignature, BigDecimal lastSlot) {
    }

    private record TronTransaction(String txId, long blockNumber, JsonNode payload) {
    }
}
