package com.nischay.exchange.api;

import com.nischay.exchange.api.ApiDtos.BookLevelDto;
import com.nischay.exchange.api.ApiDtos.InstrumentDto;
import com.nischay.exchange.api.ApiDtos.OrderBookResponseDto;
import com.nischay.exchange.api.ApiDtos.OrderEventDto;
import com.nischay.exchange.api.ApiDtos.OrderFillDto;
import com.nischay.exchange.api.ApiDtos.OrderResponseDto;
import com.nischay.exchange.api.ApiDtos.TradeDto;
import com.nischay.exchange.domain.BookLevelSnapshot;
import com.nischay.exchange.domain.Execution;
import com.nischay.exchange.domain.Instrument;
import com.nischay.exchange.domain.Order;
import com.nischay.exchange.domain.OrderBookSnapshot;
import com.nischay.exchange.engine.EngineEvent;
import java.util.List;

/**
 * Pure static mappers converting domain/engine records to API DTOs.
 */
final class ApiMapper {

    private ApiMapper() {
    }

    static InstrumentDto toInstrumentDto(Instrument inst) {
        return new InstrumentDto(
                inst.symbol().value(),
                inst.name(),
                inst.tickScale(),
                inst.tickSizeTicks(),
                inst.lotSize(),
                inst.minPriceTicks(),
                inst.maxPriceTicks(),
                inst.minQuantity(),
                inst.maxQuantity(),
                inst.status().name()
        );
    }

    static OrderResponseDto toOrderResponse(
            Order order,
            String symbol,
            List<Execution> fills,
            List<EngineEvent> events
    ) {
        String reasonCode = null;
        if (order.rejectReason() != null) {
            reasonCode = order.rejectReason().name();
        } else if (order.cancelReason() != null) {
            reasonCode = order.cancelReason().name();
        }
        List<OrderFillDto> fillDtos = fills == null ? null
                : fills.stream().map(ApiMapper::toFillDto).toList();
        List<OrderEventDto> eventDtos = events == null ? null
                : events.stream().map(ApiMapper::toEventDto).toList();

        return new OrderResponseDto(
                order.orderId().toString(),
                order.clientOrderId(),
                order.traderId(),
                symbol,
                order.side().name(),
                order.orderType().name(),
                order.priceTicks() == null ? null : order.priceTicks().value(),
                order.originalQty(),
                order.filledQty(),
                order.remainingQty(),
                order.canceledQty(),
                order.status().name(),
                reasonCode,
                order.acceptedEngineSeq(),
                order.lastEngineSeq(),
                fillDtos,
                eventDtos,
                order.createdAt(),
                order.updatedAt()
        );
    }

    static OrderFillDto toFillDto(Execution ex) {
        return new OrderFillDto(
                ex.tradeId().toString(),
                ex.engineSeq(),
                ex.fillIndex(),
                ex.priceTicks().value(),
                ex.quantity().value(),
                ex.executedAt()
        );
    }

    static OrderEventDto toEventDto(EngineEvent ev) {
        return new OrderEventDto(
                ev.instrumentId(),
                ev.engineSeq(),
                ev.eventIndex(),
                ev.orderId().toString(),
                ev.eventType().name(),
                ev.payloadJson(),
                ev.correlationId(),
                ev.occurredAt()
        );
    }

    static OrderBookResponseDto toOrderBookResponse(OrderBookSnapshot snapshot) {
        return new OrderBookResponseDto(
                snapshot.symbol().value(),
                snapshot.tickScale(),
                snapshot.asOfEngineSeq(),
                snapshot.bestBidTicks() == null ? null : snapshot.bestBidTicks().value(),
                snapshot.bestAskTicks() == null ? null : snapshot.bestAskTicks().value(),
                snapshot.spreadTicks(),
                snapshot.bids().stream().map(ApiMapper::toLevelDto).toList(),
                snapshot.asks().stream().map(ApiMapper::toLevelDto).toList(),
                snapshot.capturedAt()
        );
    }

    private static BookLevelDto toLevelDto(BookLevelSnapshot lvl) {
        return new BookLevelDto(lvl.priceTicks().value(), lvl.totalQty().value(), lvl.orderCount());
    }

    static TradeDto toTradeDto(Execution ex) {
        return new TradeDto(
                ex.tradeId().toString(),
                ex.engineSeq(),
                ex.fillIndex(),
                ex.aggressorSide().name(),
                ex.priceTicks().value(),
                ex.quantity().value(),
                ex.executedAt()
        );
    }
}
