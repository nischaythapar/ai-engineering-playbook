package com.nischay.exchange.api;

import com.nischay.exchange.api.ApiDtos.OrderListResponseDto;
import com.nischay.exchange.api.ApiDtos.OrderResponseDto;
import com.nischay.exchange.api.ApiDtos.SubmitOrderRequest;
import com.nischay.exchange.auth.ExchangeUserPrincipal;
import com.nischay.exchange.domain.Order;
import com.nischay.exchange.domain.OrderId;
import com.nischay.exchange.domain.OrderStatus;
import com.nischay.exchange.domain.OrderType;
import com.nischay.exchange.domain.Symbol;
import com.nischay.exchange.domain.TimeInForce;
import com.nischay.exchange.service.ExchangeService;
import com.nischay.exchange.service.ExchangeService.OrderDetail;
import com.nischay.exchange.service.ExchangeService.OrderPage;
import com.nischay.exchange.service.OrderCursor;
import com.nischay.exchange.service.SubmitOutcome;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thin REST controller for order lifecycle operations ({@code API_SPEC.md v1.3 §3.1–3.3b}).
 *
 * <p>Trader identity is derived <strong>exclusively</strong> from the authenticated
 * {@link ExchangeUserPrincipal}; any client-supplied {@code X-Trader-Id} header is ignored.
 */
@RestController
@RequestMapping("/v1/orders")
public class OrderController {

    private static final int DEFAULT_LIST_LIMIT = 50;
    private static final int MAX_LIST_LIMIT = 200;

    private final ExchangeService exchangeService;

    public OrderController(ExchangeService exchangeService) {
        this.exchangeService = exchangeService;
    }

    @PostMapping
    public ResponseEntity<?> submitOrder(
            @AuthenticationPrincipal ExchangeUserPrincipal principal,
            @Valid @RequestBody SubmitOrderRequest request,
            HttpServletRequest httpRequest
    ) {
        String traderId = requireTraderId(principal);
        Symbol symbol = parseSymbol(request.symbol());
        TimeInForce tif = request.timeInForce() != null
                ? request.timeInForce()
                : (request.orderType() == OrderType.LIMIT ? TimeInForce.GTC : TimeInForce.IOC);
        String correlationId = GlobalExceptionHandler.currentCorrelationId(httpRequest);

        SubmitOutcome outcome = exchangeService.submitOrder(
                traderId,
                request.clientOrderId(),
                symbol,
                request.side(),
                request.orderType(),
                tif,
                request.priceTicks(),
                request.quantity(),
                correlationId
        );

        Order order = outcome.order();
        if (outcome.rejected()) {
            String reasonCode = order.rejectReason() == null ? "ORDER_REJECTED" : order.rejectReason().name();
            ProblemDetail problem = GlobalExceptionHandler.createProblemDetail(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "Order Rejected",
                    "Order rejected by exchange validation: " + reasonCode,
                    reasonCode,
                    List.of(),
                    httpRequest
            );
            problem.setProperty("orderId", order.orderId().toString());
            problem.setProperty("orderStatus", order.status().name());
            problem.setProperty("reasonCode", reasonCode);

            ResponseEntity.BodyBuilder builder = ResponseEntity.unprocessableEntity()
                    .contentType(GlobalExceptionHandler.PROBLEM_JSON);
            if (outcome.idempotentReplay()) {
                builder.header("Idempotent-Replay", "true");
            }
            return builder.body(problem);
        }

        OrderResponseDto dto = ApiMapper.toOrderResponse(order, symbol.value(), outcome.fills(), null);
        if (outcome.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("Idempotent-Replay", "true")
                    .body(dto);
        }
        return ResponseEntity.created(URI.create("/v1/orders/" + order.orderId()))
                .body(dto);
    }

    @PostMapping("/{orderId}/cancel")
    public ResponseEntity<OrderResponseDto> cancelOrder(
            @AuthenticationPrincipal ExchangeUserPrincipal principal,
            @PathVariable String orderId,
            HttpServletRequest httpRequest
    ) {
        String traderId = requireTraderId(principal);
        OrderId id = parseOrderId(orderId);
        String correlationId = GlobalExceptionHandler.currentCorrelationId(httpRequest);
        Order canceled = exchangeService.cancelOrder(id, traderId, correlationId);
        String symbol = exchangeService.getSymbolByInstrumentId(canceled.instrumentId()).value();
        return ResponseEntity.ok(ApiMapper.toOrderResponse(canceled, symbol, null, null));
    }

    @GetMapping
    public ResponseEntity<OrderListResponseDto> listOrders(
            @AuthenticationPrincipal ExchangeUserPrincipal principal,
            @RequestParam(required = false) String symbol,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "" + DEFAULT_LIST_LIMIT) int limit,
            @RequestParam(required = false) String cursor
    ) {
        String traderId = requireTraderId(principal);
        if (limit < 1 || limit > MAX_LIST_LIMIT) {
            throw new ApiValidationException(
                    "Query parameter 'limit' must be between 1 and " + MAX_LIST_LIMIT);
        }
        Symbol parsedSymbol = null;
        if (symbol != null) {
            if (symbol.isBlank()) {
                throw new ApiValidationException("Query parameter 'symbol' must not be blank");
            }
            parsedSymbol = parseSymbol(symbol);
        }
        List<OrderStatus> statuses = parseStatuses(status);
        if (cursor != null) {
            if (cursor.isBlank()) {
                throw new ApiValidationException("Query parameter 'cursor' must not be blank");
            }
            try {
                OrderCursor.decode(cursor);
            } catch (IllegalArgumentException ex) {
                throw new ApiValidationException("Invalid cursor parameter");
            }
        }
        OrderPage page = exchangeService.listOrders(traderId, parsedSymbol, statuses, cursor, limit);
        List<OrderResponseDto> dtos = page.orders().stream()
                .map(o -> ApiMapper.toOrderResponse(
                        o, exchangeService.getSymbolByInstrumentId(o.instrumentId()).value(), null, null))
                .toList();
        return ResponseEntity.ok(new OrderListResponseDto(dtos, page.nextCursor()));
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<OrderResponseDto> getOrder(
            @AuthenticationPrincipal ExchangeUserPrincipal principal,
            @PathVariable String orderId,
            @RequestParam(defaultValue = "false") boolean includeEvents
    ) {
        String traderId = requireTraderId(principal);
        OrderId id = parseOrderId(orderId);
        OrderDetail detail = exchangeService.getOrder(id, traderId, includeEvents);
        String symbol = exchangeService.getSymbolByInstrumentId(detail.order().instrumentId()).value();
        return ResponseEntity.ok(ApiMapper.toOrderResponse(
                detail.order(),
                symbol,
                null,
                includeEvents ? detail.events() : null
        ));
    }

    private static String requireTraderId(ExchangeUserPrincipal principal) {
        if (principal == null || principal.traderId() == null || principal.traderId().isBlank()) {
            throw new IllegalStateException("Authenticated TRADER principal missing server-assigned traderId");
        }
        return principal.traderId();
    }

    private static OrderId parseOrderId(String raw) {
        try {
            return OrderId.of(UUID.fromString(raw));
        } catch (IllegalArgumentException e) {
            throw new ApiValidationException("Path parameter 'orderId' must be a valid UUID");
        }
    }

    private static Symbol parseSymbol(String raw) {
        try {
            return Symbol.of(raw);
        } catch (IllegalArgumentException e) {
            throw new ApiValidationException("Invalid symbol format");
        }
    }

    private static List<OrderStatus> parseStatuses(String raw) {
        if (raw == null) {
            return List.of();
        }
        if (raw.isBlank()) {
            throw new ApiValidationException("Query parameter 'status' must not be blank");
        }
        List<OrderStatus> parsed = new ArrayList<>();
        for (String part : raw.split(",", -1)) {
            String token = part.trim();
            if (token.isEmpty()) {
                throw new ApiValidationException("Query parameter 'status' contains an empty value");
            }
            try {
                parsed.add(OrderStatus.valueOf(token));
            } catch (IllegalArgumentException e) {
                throw new ApiValidationException("Invalid order status filter");
            }
        }
        return parsed;
    }
}
