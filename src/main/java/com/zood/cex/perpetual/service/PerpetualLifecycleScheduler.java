package com.zood.cex.perpetual.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        prefix = "app.perpetual.lifecycle",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class PerpetualLifecycleScheduler {
    private static final Logger LOGGER = LoggerFactory.getLogger(PerpetualLifecycleScheduler.class);
    private final PerpetualTradingService tradingService;

    public PerpetualLifecycleScheduler(PerpetualTradingService tradingService) {
        this.tradingService = tradingService;
    }

    @Scheduled(
            fixedDelayString = "${app.perpetual.lifecycle.interval-ms:2000}",
            initialDelayString = "${app.perpetual.lifecycle.initial-delay-ms:5000}"
    )
    public void processOrdersAndRisk() {
        tradingService.activeSymbols().parallelStream().forEach(symbol -> {
            try {
                tradingService.processContract(symbol);
            } catch (RuntimeException exception) {
                LOGGER.warn("Perpetual lifecycle failed for {}: {}", symbol, conciseError(exception));
            }
        });
    }

    private static String conciseError(RuntimeException exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }
}
