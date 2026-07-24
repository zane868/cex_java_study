package com.zood.cex.asset.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

@Component
public final class LayerZeroOftProcessClient {
    private static final String RESULT_PREFIX = "YOUTIAO_BRIDGE_RESULT=";
    private static final int MAX_ERROR_LENGTH = 2_000;

    private final ObjectMapper objectMapper;
    private final Path workingDirectory;
    private final String pnpmCommand;
    private final String nodeCommand;
    private final String bundledScript;
    private final Duration timeout;

    public LayerZeroOftProcessClient(
            ObjectMapper objectMapper,
            @Value("${app.bridge.layerzero.working-directory:contracts/layerzero-oft}") String workingDirectory,
            @Value("${app.bridge.layerzero.pnpm-command:pnpm}") String pnpmCommand,
            @Value("${app.bridge.layerzero.node-command:}") String nodeCommand,
            @Value("${app.bridge.layerzero.bundled-script:runtime/youtiao-bridge-cli.cjs}") String bundledScript,
            @Value("${app.bridge.layerzero.process-timeout-seconds:120}") long timeoutSeconds
    ) {
        this.objectMapper = objectMapper;
        this.workingDirectory = Path.of(workingDirectory).toAbsolutePath().normalize();
        this.pnpmCommand = pnpmCommand;
        this.nodeCommand = nodeCommand == null ? "" : nodeCommand.trim();
        this.bundledScript = bundledScript;
        this.timeout = Duration.ofSeconds(Math.max(10, timeoutSeconds));
    }

    public BridgeExecutionResult quote(BridgeCommand command, String privateKeyMaterial) {
        return invoke(command.withAction("quote"), privateKeyMaterial);
    }

    public BridgeExecutionResult send(BridgeCommand command, String privateKeyMaterial) {
        return invoke(command.withAction("send"), privateKeyMaterial);
    }

    public BridgeExecutionResult faucet(BridgeCommand command, String privateKeyMaterial) {
        return invoke(command.withAction("faucet"), privateKeyMaterial);
    }

    private BridgeExecutionResult invoke(BridgeCommand command, String privateKeyMaterial) {
        ProcessBuilder builder = nodeCommand.isBlank()
                ? new ProcessBuilder(
                        pnpmCommand,
                        "exec",
                        "ts-node",
                        "--transpile-only",
                        "scripts/youtiao-bridge-cli.ts"
                )
                : new ProcessBuilder(nodeCommand, bundledScript);
        builder.directory(workingDirectory.toFile());
        builder.environment().put("BRIDGE_PRIVATE_KEY", privateKeyMaterial);
        Process process;
        try {
            process = builder.start();
        } catch (IOException exception) {
            throw new IllegalStateException("LayerZero signer process could not start", exception);
        }

        CompletableFuture<String> output = readAsync(process.inputReader(StandardCharsets.UTF_8));
        CompletableFuture<String> error = readAsync(process.errorReader(StandardCharsets.UTF_8));
        try {
            process.getOutputStream().write(objectMapper.writeValueAsBytes(command.toPayload()));
            process.getOutputStream().close();
            if (!process.waitFor(timeout.toSeconds(), TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException("LayerZero signer process timed out");
            }
            String stdout = output.join();
            String stderr = error.join();
            if (process.exitValue() != 0) {
                throw new IllegalStateException("LayerZero transaction rejected: " + safeError(stderr));
            }
            String json = stdout.lines()
                    .filter(line -> line.startsWith(RESULT_PREFIX))
                    .reduce((first, second) -> second)
                    .map(line -> line.substring(RESULT_PREFIX.length()))
                    .orElseThrow(() -> new IllegalStateException("LayerZero signer returned no result"));
            Map<String, Object> values = objectMapper.readValue(json, new TypeReference<>() {
            });
            return BridgeExecutionResult.from(values);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IllegalStateException("LayerZero signer process was interrupted", exception);
        } catch (IOException exception) {
            process.destroyForcibly();
            throw new IllegalStateException("LayerZero signer response was invalid", exception);
        } finally {
            builder.environment().remove("BRIDGE_PRIVATE_KEY");
        }
    }

    private static CompletableFuture<String> readAsync(java.io.Reader reader) {
        return CompletableFuture.supplyAsync(() -> {
            try (reader) {
                java.io.StringWriter writer = new java.io.StringWriter();
                reader.transferTo(writer);
                return writer.toString();
            } catch (IOException exception) {
                throw new IllegalStateException("failed to read signer process output", exception);
            }
        });
    }

    private static String safeError(String error) {
        String sanitized = error == null ? "" : error
                .replaceAll("(?i)(private[_ -]?key\\s*[=:]\\s*)\\S+", "$1[REDACTED]")
                .trim();
        if (sanitized.isEmpty()) {
            return "unknown signer error";
        }
        return sanitized.substring(0, Math.min(MAX_ERROR_LENGTH, sanitized.length()));
    }

    public record BridgeCommand(
            String action,
            String sourceChain,
            int sourceEid,
            Integer destinationEid,
            String sourceRpcUrl,
            String oftAddress,
            String oftProgramId,
            String tokenMint,
            String tokenProgram,
            String destinationAddress,
            String amount,
            String minAmount
    ) {
        public BridgeCommand withAction(String requestedAction) {
            return new BridgeCommand(
                    requestedAction,
                    sourceChain,
                    sourceEid,
                    destinationEid,
                    sourceRpcUrl,
                    oftAddress,
                    oftProgramId,
                    tokenMint,
                    tokenProgram,
                    destinationAddress,
                    amount,
                    minAmount
            );
        }

        private Map<String, Object> toPayload() {
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("action", action);
            values.put("sourceChain", sourceChain);
            values.put("sourceEid", sourceEid);
            values.put("destinationEid", destinationEid);
            values.put("sourceRpcUrl", sourceRpcUrl);
            values.put("oftAddress", oftAddress);
            values.put("oftProgramId", oftProgramId);
            values.put("tokenMint", tokenMint);
            values.put("tokenProgram", tokenProgram);
            values.put("destinationAddress", destinationAddress);
            values.put("amount", amount);
            values.put("minAmount", minAmount);
            return values;
        }
    }

    public record BridgeExecutionResult(
            String txHash,
            String guid,
            String scanLink,
            String nativeFee,
            String lzTokenFee,
            String tokenBalance,
            String nativeBalance,
            String account,
            Integer decimals
    ) {
        private static BridgeExecutionResult from(Map<String, Object> values) {
            return new BridgeExecutionResult(
                    string(values.get("txHash")),
                    string(values.get("guid")),
                    string(values.get("scanLink")),
                    string(values.get("nativeFee")),
                    string(values.get("lzTokenFee")),
                    string(values.get("tokenBalance")),
                    string(values.get("nativeBalance")),
                    string(values.get("account")),
                    integer(values.get("decimals"))
            );
        }

        private static String string(Object value) {
            return value == null ? null : value.toString();
        }

        private static Integer integer(Object value) {
            return value instanceof Number number ? number.intValue() : null;
        }
    }
}
