package com.nischay.exchange.api;

import com.nischay.exchange.api.ApiDtos.InstrumentDto;
import com.nischay.exchange.api.ApiDtos.OrderBookResponseDto;
import com.nischay.exchange.api.ApiDtos.TradeHistoryResponseDto;
import com.nischay.exchange.config.ExchangeProperties;
import com.nischay.exchange.domain.Symbol;
import com.nischay.exchange.service.ExchangeService;
import com.nischay.exchange.service.ExchangeService.TradePage;
import com.nischay.exchange.service.TradeCursor;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thin REST controller for public market data endpoints ({@code API_SPEC.md §3.4–3.6}).
 */
@RestController
@RequestMapping("/v1/instruments")
public class MarketDataController {

    private final ExchangeService exchangeService;
    private final ExchangeProperties properties;

    public MarketDataController(ExchangeService exchangeService, ExchangeProperties properties) {
        this.exchangeService = exchangeService;
        this.properties = properties;
    }

    @GetMapping
    public ResponseEntity<List<InstrumentDto>> listInstruments() {
        List<InstrumentDto> list = exchangeService.listInstruments().stream()
                .map(ApiMapper::toInstrumentDto)
                .toList();
        return ResponseEntity.ok(list);
    }

    @GetMapping("/{symbol}")
    public ResponseEntity<InstrumentDto> getInstrument(@PathVariable String symbol) {
        Symbol parsed = parseSymbol(symbol);
        return ResponseEntity.ok(ApiMapper.toInstrumentDto(exchangeService.getInstrument(parsed)));
    }

    @GetMapping("/{symbol}/order-book")
    public ResponseEntity<OrderBookResponseDto> getOrderBook(
            @PathVariable String symbol,
            @RequestParam(required = false) Integer depth
    ) {
        Symbol parsed = parseSymbol(symbol);
        int effectiveDepth = depth == null ? properties.defaultBookDepth() : depth;
        if (effectiveDepth < 1 || effectiveDepth > properties.maxBookDepth()) {
            throw new ApiValidationException(
                    "Query parameter 'depth' must be between 1 and " + properties.maxBookDepth());
        }
        return ResponseEntity.ok(
                ApiMapper.toOrderBookResponse(exchangeService.getOrderBookSnapshot(parsed, effectiveDepth)));
    }

    @GetMapping("/{symbol}/trades")
    public ResponseEntity<TradeHistoryResponseDto> getTrades(
            @PathVariable String symbol,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor
    ) {
        Symbol parsed = parseSymbol(symbol);
        int effectiveLimit = limit == null ? properties.defaultTradePageSize() : limit;
        if (effectiveLimit < 1 || effectiveLimit > properties.maxTradePageSize()) {
            throw new ApiValidationException(
                    "Query parameter 'limit' must be between 1 and " + properties.maxTradePageSize());
        }
        if (cursor != null) {
            if (cursor.isBlank()) {
                throw new ApiValidationException("Query parameter 'cursor' must not be blank");
            }
            try {
                TradeCursor.decode(cursor);
            } catch (IllegalArgumentException ex) {
                throw new ApiValidationException("Invalid cursor parameter");
            }
        }
        TradePage page = exchangeService.getTrades(parsed, cursor, effectiveLimit);
        return ResponseEntity.ok(new TradeHistoryResponseDto(
                page.symbol().value(),
                page.trades().stream().map(ApiMapper::toTradeDto).toList(),
                page.nextCursor()
        ));
    }

    private static Symbol parseSymbol(String raw) {
        try {
            return Symbol.of(raw);
        } catch (IllegalArgumentException e) {
            throw new ApiValidationException("Invalid symbol format");
        }
    }
}
