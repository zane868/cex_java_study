package com.zood.cex.matching.controller;

import com.zood.cex.matching.service.PublicMarketTickerService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/market")
public final class PublicMarketTickerController {
    private final PublicMarketTickerService tickerService;

    public PublicMarketTickerController(PublicMarketTickerService tickerService) {
        this.tickerService = tickerService;
    }

    @GetMapping("/tickers")
    public List<PublicMarketTickerService.TickerView> tickers(
            @RequestParam(name = "symbols") String symbols
    ) {
        return tickerService.tickers(symbols);
    }
}
