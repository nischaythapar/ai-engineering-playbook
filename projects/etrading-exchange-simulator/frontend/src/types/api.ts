/**
 * Exact API contract types aligned verbatim with docs/API_SPEC.md v1.2.
 */

export type OrderSide = "BUY" | "SELL";
export type OrderType = "LIMIT" | "MARKET";
export type OrderStatus = "NEW" | "PARTIALLY_FILLED" | "FILLED" | "CANCELED" | "REJECTED";
export type InstrumentStatus = "ACTIVE" | "HALTED";
export type UserRole = "ADMIN" | "TRADER" | "VIEWER";

export interface AuthUserDto {
  readonly userId: string;
  readonly username: string;
  readonly role: UserRole;
  readonly traderId: string | null;
}

export interface AdminUserDto {
  readonly userId: string;
  readonly username: string;
  readonly role: UserRole;
  readonly traderId: string | null;
  readonly enabled: boolean;
  readonly failedLoginAttempts: number;
  readonly lockedUntil: string | null;
  readonly createdAt: string;
}

export interface CreateUserRequest {
  readonly username: string;
  readonly password: string;
  readonly role: UserRole;
  readonly traderId?: string;
}

export interface InstrumentDto {
  readonly symbol: string;
  readonly name: string;
  readonly tickScale: number;
  readonly tickSizeTicks: number;
  readonly lotSize: number;
  readonly minPriceTicks: number;
  readonly maxPriceTicks: number;
  readonly minQuantity: number;
  readonly maxQuantity: number;
  readonly status: InstrumentStatus;
}

export interface SubmitOrderRequest {
  readonly clientOrderId: string;
  readonly symbol: string;
  readonly side: OrderSide;
  readonly orderType: OrderType;
  readonly priceTicks?: number;
  readonly quantity: number;
}

export interface OrderFillDto {
  readonly tradeId: string;
  readonly engineSeq: number;
  readonly fillIndex: number;
  readonly priceTicks: number;
  readonly quantity: number;
  readonly executedAt: string;
}

export interface OrderEventDto {
  readonly instrumentId?: number;
  readonly engineSeq: number;
  readonly eventIndex: number;
  readonly orderId: string;
  readonly eventType: string;
  readonly payloadJson: string;
  readonly correlationId: string | null;
  readonly occurredAt: string;
}

export interface OrderResponseDto {
  readonly orderId: string;
  readonly clientOrderId: string;
  readonly traderId: string;
  readonly symbol: string;
  readonly side: OrderSide;
  readonly orderType: OrderType;
  readonly priceTicks: number | null;
  readonly originalQty: number;
  readonly filledQty: number;
  readonly remainingQty: number;
  readonly canceledQty: number;
  readonly status: OrderStatus;
  readonly reasonCode: string | null;
  readonly acceptedEngineSeq: number | null;
  readonly lastEngineSeq: number;
  readonly fills?: readonly OrderFillDto[];
  readonly events?: readonly OrderEventDto[];
  readonly createdAt: string;
  readonly updatedAt: string;
}

export interface OrderListResponseDto {
  readonly orders: readonly OrderResponseDto[];
  readonly nextCursor: string | null;
}

export interface BookLevelDto {
  readonly priceTicks: number;
  readonly totalQty: number;
  readonly orderCount: number;
}

export interface OrderBookResponseDto {
  readonly symbol: string;
  readonly tickScale: number;
  readonly asOfEngineSeq: number;
  readonly bestBidTicks: number | null;
  readonly bestAskTicks: number | null;
  readonly spreadTicks: number | null;
  readonly bids: readonly BookLevelDto[];
  readonly asks: readonly BookLevelDto[];
  readonly capturedAt: string;
}

export interface TradeDto {
  readonly tradeId: string;
  readonly engineSeq: number;
  readonly fillIndex: number;
  readonly aggressorSide: OrderSide;
  readonly priceTicks: number;
  readonly quantity: number;
  readonly executedAt: string;
}

export interface TradeHistoryResponseDto {
  readonly symbol: string;
  readonly trades: readonly TradeDto[];
  readonly nextCursor: string | null;
}

export interface ProblemDetailDto {
  readonly type?: string;
  readonly title?: string;
  readonly status: number;
  readonly detail?: string;
  readonly instance?: string;
  readonly errorCode?: string;
  readonly correlationId?: string;
  readonly orderId?: string;
  readonly orderStatus?: OrderStatus;
  readonly reasonCode?: string;
  readonly errors?: readonly string[];
}

export interface SubmitOrderResult {
  readonly order: OrderResponseDto;
  readonly idempotentReplay: boolean;
}
