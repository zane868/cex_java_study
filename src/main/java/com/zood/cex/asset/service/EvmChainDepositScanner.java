package com.zood.cex.asset.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
public final class EvmChainDepositScanner {
    private static final String CHAIN = "EVM";
    private static final String TRANSFER_TOPIC = "0xddf252ad1be2c89b69c2b068fc378daa952ba7f163c4a11628f55a4df523b3ef";

    private final JdbcTemplate jdbcTemplate;
    private final ChainDepositService chainDepositService;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final boolean enabled;
    private final List<EvmNetworkConfig> networks;
    private final int requiredConfirmations;
    private final long maxBlocksPerRun;
    private final long bootstrapLookbackBlocks;

    public EvmChainDepositScanner(
            JdbcTemplate jdbcTemplate,
            ChainDepositService chainDepositService,
            ObjectMapper objectMapper,
            @Value("${app.chain-scanner.enabled:false}") boolean enabled,
            @Value("${app.chain-scanner.evm-sepolia-rpc-url:}") String rpcUrl,
            @Value("${app.chain-scanner.evm-base-sepolia-rpc-url:}") String baseSepoliaRpcUrl,
            @Value("${app.chain-scanner.required-confirmations:3}") int requiredConfirmations,
            @Value("${app.chain-scanner.max-blocks-per-run:20}") long maxBlocksPerRun,
            @Value("${app.chain-scanner.bootstrap-lookback-blocks:120}") long bootstrapLookbackBlocks,
            @Value("${app.chain-scanner.evm-sepolia-usdt-contract:}") String usdtContract,
            @Value("${app.chain-scanner.evm-sepolia-usdt-decimals:6}") int usdtDecimals,
            @Value("${app.chain-scanner.evm-base-sepolia-usdt-contract:}") String baseSepoliaUsdtContract,
            @Value("${app.chain-scanner.evm-base-sepolia-usdt-decimals:6}") int baseSepoliaUsdtDecimals
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.chainDepositService = chainDepositService;
        this.objectMapper = objectMapper;
        this.enabled = enabled;
        this.networks = List.of(
                new EvmNetworkConfig("SEPOLIA", rpcUrl, normalizeAddress(usdtContract), usdtDecimals),
                new EvmNetworkConfig("BASE_SEPOLIA", baseSepoliaRpcUrl, normalizeAddress(baseSepoliaUsdtContract), baseSepoliaUsdtDecimals)
        );
        this.requiredConfirmations = requiredConfirmations;
        this.maxBlocksPerRun = maxBlocksPerRun;
        this.bootstrapLookbackBlocks = bootstrapLookbackBlocks;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .build();
    }

    @Scheduled(fixedDelayString = "${app.chain-scanner.poll-interval-ms:15000}")
    public void scanEvmDeposits() {
        if (!enabled) {
            return;
        }
        for (EvmNetworkConfig network : networks) {
            scanNetwork(network);
        }
    }

    private void scanNetwork(EvmNetworkConfig network) {
        if (network.rpcUrl() == null || network.rpcUrl().isBlank()) {
            return;
        }
        try {
            Set<String> ethAddresses = assignedAddresses("ETH", network.network());
            List<Erc20ScanTarget> erc20Targets = erc20ScanTargets(network);
            if (ethAddresses.isEmpty() && erc20Targets.isEmpty()) {
                return;
            }
            long currentBlock = hexToLong(rpc(network.rpcUrl(), "eth_blockNumber", objectMapper.createArrayNode()));
            long confirmedHead = currentBlock - Math.max(0, requiredConfirmations);
            if (confirmedHead <= 0) {
                return;
            }
            long lastScanned = cursor(network.network());
            if (lastScanned == 0) {
                lastScanned = Math.max(0, confirmedHead - bootstrapLookbackBlocks);
            }
            long fromBlock = lastScanned + 1;
            long toBlock = Math.min(confirmedHead, lastScanned + Math.max(1, maxBlocksPerRun));
            if (fromBlock > toBlock) {
                return;
            }
            scanNativeEthBlocks(network, fromBlock, toBlock, currentBlock, ethAddresses);
            for (Erc20ScanTarget target : erc20Targets) {
                scanErc20Transfers(
                        network,
                        fromBlock,
                        toBlock,
                        currentBlock,
                        target.token().asset(),
                        target.token().contractAddress(),
                        target.token().decimals(),
                        target.depositAddresses()
                );
            }
            advanceCursor(network.network(), toBlock);
        } catch (Exception exception) {
            // 扫链失败不能影响撮合和登录主流程；下一轮会从同一个 cursor 继续补扫。
        }
    }

    private void scanNativeEthBlocks(EvmNetworkConfig network, long fromBlock, long toBlock, long currentBlock, Set<String> ethAddresses) throws Exception {
        for (long block = fromBlock; block <= toBlock; block++) {
            ArrayNode params = objectMapper.createArrayNode()
                    .add(toQuantity(block))
                    .add(true);
            JsonNode result = rpc(network.rpcUrl(), "eth_getBlockByNumber", params);
            JsonNode transactions = result.path("transactions");
            if (!transactions.isArray()) {
                continue;
            }
            for (JsonNode tx : transactions) {
                String to = normalizeAddress(tx.path("to").asText(""));
                if (to.isBlank() || !ethAddresses.contains(to)) {
                    continue;
                }
                BigInteger wei = hexToBigInteger(tx.path("value").asText("0x0"));
                if (wei.signum() <= 0) {
                    continue;
                }
                chainDepositService.recordChainDeposit(new ChainDepositService.DetectedChainDeposit(
                        tx.path("hash").asText(),
                        "ETH",
                        CHAIN,
                        network.network(),
                        to,
                        scaleFromBaseUnit(wei, 18),
                        confirmations(currentBlock, block),
                        Instant.now()
                ));
            }
        }
    }

    private void scanErc20Transfers(
            EvmNetworkConfig network,
            long fromBlock,
            long toBlock,
            long currentBlock,
            String asset,
            String tokenContract,
            int decimals,
            Set<String> depositAddresses
    ) throws Exception {
        for (String address : depositAddresses) {
            ObjectNode filter = objectMapper.createObjectNode();
            filter.put("fromBlock", toQuantity(fromBlock));
            filter.put("toBlock", toQuantity(toBlock));
            filter.put("address", tokenContract);
            ArrayNode topics = objectMapper.createArrayNode();
            topics.add(TRANSFER_TOPIC);
            topics.addNull();
            topics.add(toTopicAddress(address));
            filter.set("topics", topics);
            ArrayNode params = objectMapper.createArrayNode().add(filter);
            JsonNode logs = rpc(network.rpcUrl(), "eth_getLogs", params);
            if (!logs.isArray()) {
                continue;
            }
            for (JsonNode log : logs) {
                long blockNumber = hexToLong(log.path("blockNumber").asText("0x0"));
                BigInteger rawAmount = hexToBigInteger(log.path("data").asText("0x0"));
                if (rawAmount.signum() <= 0) {
                    continue;
                }
                chainDepositService.recordChainDeposit(new ChainDepositService.DetectedChainDeposit(
                        log.path("transactionHash").asText() + ":" + log.path("logIndex").asText("0x0"),
                        asset,
                        CHAIN,
                        network.network(),
                        address,
                        scaleFromBaseUnit(rawAmount, decimals),
                        confirmations(currentBlock, blockNumber),
                        Instant.now()
                ));
            }
        }
    }

    private JsonNode rpc(String rpcUrl, String method, ArrayNode params) throws Exception {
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
            throw new IllegalStateException("EVM RPC request failed: " + body.path("error").toString());
        }
        return body.path("result");
    }

    private Set<String> assignedAddresses(String asset, String network) {
        return new HashSet<>(jdbcTemplate.query("""
                        select address
                        from hot_wallet_addresses
                        where assigned_user_id is not null
                          and asset = ?
                          and chain = ?
                          and network = ?
                        """,
                (rs, rowNum) -> normalizeAddress(rs.getString("address")),
                asset,
                CHAIN,
                network
        ));
    }

    private List<Erc20ScanTarget> erc20ScanTargets(EvmNetworkConfig network) {
        List<Erc20ScanTarget> targets = new ArrayList<>();
        for (Erc20TokenConfig token : erc20Tokens(network)) {
            Set<String> depositAddresses = assignedAddresses(token.asset(), network.network());
            if (!depositAddresses.isEmpty()) {
                targets.add(new Erc20ScanTarget(token, depositAddresses));
            }
        }
        return targets;
    }

    private List<Erc20TokenConfig> erc20Tokens(EvmNetworkConfig network) {
        List<Erc20TokenConfig> tokens = jdbcTemplate.query("""
                        select asset, contract_address, decimals
                        from chain_tokens
                        where chain = ?
                          and network = ?
                          and enabled = true
                          and contract_address is not null
                          and btrim(contract_address) <> ''
                        order by asset
                        """,
                (rs, rowNum) -> new Erc20TokenConfig(
                        normalize(rs.getString("asset")),
                        normalizeAddress(rs.getString("contract_address")),
                        rs.getInt("decimals")
                ),
                CHAIN,
                network.network()
        );
        if (!network.usdtContract().isBlank()
                && tokens.stream().noneMatch(token -> "USDT".equals(token.asset()))) {
            tokens.add(new Erc20TokenConfig("USDT", network.usdtContract(), network.usdtDecimals()));
        }
        return tokens;
    }

    private long cursor(String network) {
        jdbcTemplate.update("""
                        insert into chain_scan_cursors(chain, network, last_scanned_block)
                        values (?, ?, 0)
                        on conflict(chain, network) do nothing
                        """,
                CHAIN,
                network
        );
        BigDecimal value = jdbcTemplate.queryForObject(
                "select last_scanned_block from chain_scan_cursors where chain = ? and network = ?",
                BigDecimal.class,
                CHAIN,
                network
        );
        return value == null ? 0 : value.longValue();
    }

    private void advanceCursor(String network, long blockNumber) {
        jdbcTemplate.update("""
                        update chain_scan_cursors
                           set last_scanned_block = greatest(last_scanned_block, ?),
                               updated_at = now()
                         where chain = ? and network = ?
                        """,
                BigDecimal.valueOf(blockNumber),
                CHAIN,
                network
        );
    }

    private static int confirmations(long currentBlock, long blockNumber) {
        return Math.max(0, Math.toIntExact(currentBlock - blockNumber + 1));
    }

    private static BigDecimal scaleFromBaseUnit(BigInteger raw, int decimals) {
        return new BigDecimal(raw).divide(BigDecimal.TEN.pow(decimals), decimals, RoundingMode.DOWN);
    }

    private static String normalizeAddress(String address) {
        return address == null ? "" : address.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private static String toTopicAddress(String address) {
        String clean = address.startsWith("0x") ? address.substring(2) : address;
        return "0x" + "0".repeat(64 - clean.length()) + clean;
    }

    private static String toQuantity(long value) {
        return "0x" + Long.toHexString(value);
    }

    private static long hexToLong(JsonNode value) {
        return hexToLong(value.asText("0x0"));
    }

    private static long hexToLong(String value) {
        return hexToBigInteger(value).longValue();
    }

    private static BigInteger hexToBigInteger(String value) {
        String clean = value == null || value.isBlank() ? "0" : value.replaceFirst("^0x", "");
        if (clean.isBlank()) {
            return BigInteger.ZERO;
        }
        return new BigInteger(clean, 16);
    }

    private record EvmNetworkConfig(String network, String rpcUrl, String usdtContract, int usdtDecimals) {
    }

    private record Erc20TokenConfig(String asset, String contractAddress, int decimals) {
    }

    private record Erc20ScanTarget(Erc20TokenConfig token, Set<String> depositAddresses) {
    }
}
