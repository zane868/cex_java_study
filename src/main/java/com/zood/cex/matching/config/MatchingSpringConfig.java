package com.zood.cex.matching.config;

import com.zood.cex.matching.service.SpotMatchingService;
import com.zood.cex.matching.service.SpotSettlementGateway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;

@Configuration
public class MatchingSpringConfig {
    @Bean
    public SpotMatchingService spotMatchingService(
            @Value("${app.matching.engine.command-queue-size:100000}") int commandQueueSize,
            @Value("${app.matching.engine.command-timeout-ms:3000}") long commandTimeoutMs,
            @Value("${app.matching.engine.symbols:BTC-USDT,ETH-USDT,SOL-USDT}") String symbols,
            SpotSettlementGateway settlementGateway
    ) {
        SpotMatchingService service = new SpotMatchingService(
                commandQueueSize,
                Duration.ofMillis(commandTimeoutMs),
                settlementGateway
        );
        service.startSymbols(configuredSymbols(symbols));
        return service;
    }

    private static List<String> configuredSymbols(String symbols) {
        return Arrays.stream(symbols.split(","))
                .map(String::trim)
                .filter(symbol -> !symbol.isBlank())
                .map(String::toUpperCase)
                .toList();
    }
}
