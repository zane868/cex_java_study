package com.zood.cex.matching.config;

import com.zood.cex.matching.service.SpotMatchingService;
import com.zood.cex.matching.vo.OrderRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

@Configuration
public class MatchingSpringConfig {
    @Bean
    public SpotMatchingService spotMatchingService(
            @Value("${app.matching.engine.command-queue-size:100000}") int commandQueueSize,
            @Value("${app.matching.engine.command-timeout-ms:3000}") long commandTimeoutMs,
            @Value("${app.matching.engine.symbols:BTC-USDT,ETH-USDT,SOL-USDT}") String symbols
    ) {
        SpotMatchingService service = new SpotMatchingService(commandQueueSize, Duration.ofMillis(commandTimeoutMs));
        service.startSymbols(configuredSymbols(symbols));
        seedEthUsdt(service);
        return service;
    }

    @Bean
    public WebMvcConfigurer corsConfigurer() {
        return new WebMvcConfigurer() {
            @Override
            public void addCorsMappings(CorsRegistry registry) {
                registry.addMapping("/api/**")
                        .allowedOriginPatterns(
                                "http://localhost:*",
                                "http://127.0.0.1:*"
                        )
                        .allowedMethods("GET", "POST", "OPTIONS")
                        .allowedHeaders("*");
            }
        };
    }

    private static void seedEthUsdt(SpotMatchingService service) {
        service.submit(OrderRequest.limitSell("seed-ask-1", "seed-maker", "ETH-USDT", bd("3421.80"), bd("2.1284")));
        service.submit(OrderRequest.limitSell("seed-ask-2", "seed-maker", "ETH-USDT", bd("3420.10"), bd("0.8431")));
        service.submit(OrderRequest.limitSell("seed-ask-3", "seed-maker", "ETH-USDT", bd("3419.50"), bd("1.2120")));
        service.submit(OrderRequest.limitSell("seed-ask-4", "seed-maker", "ETH-USDT", bd("3419.10"), bd("0.4893")));
        service.submit(OrderRequest.limitBuy("seed-bid-1", "seed-maker", "ETH-USDT", bd("3418.42"), bd("1.1645")));
        service.submit(OrderRequest.limitBuy("seed-bid-2", "seed-maker", "ETH-USDT", bd("3417.90"), bd("2.0871")));
        service.submit(OrderRequest.limitBuy("seed-bid-3", "seed-maker", "ETH-USDT", bd("3417.20"), bd("0.4200")));
        service.submit(OrderRequest.limitBuy("seed-bid-4", "seed-maker", "ETH-USDT", bd("3416.60"), bd("4.0559")));
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static List<String> configuredSymbols(String symbols) {
        return Arrays.stream(symbols.split(","))
                .map(String::trim)
                .filter(symbol -> !symbol.isBlank())
                .map(String::toUpperCase)
                .toList();
    }
}
