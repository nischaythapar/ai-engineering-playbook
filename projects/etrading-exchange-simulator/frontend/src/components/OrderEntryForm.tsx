import { useState, type FormEvent } from "react";
import { ApiError, submitOrder } from "../lib/api.ts";
import { formatTicks, parseDecimalToTicks, parsePositiveInteger } from "../lib/price.ts";
import type {
  InstrumentDto,
  OrderResponseDto,
  OrderSide,
  OrderType,
  SubmitOrderRequest,
} from "../types/api.ts";

interface OrderEntryFormProps {
  readonly instrument: InstrumentDto;
  readonly traderId: string;
  readonly onOrderAccepted: (order: OrderResponseDto) => void;
}

function generateClientOrderId(): string {
  const rand = crypto.randomUUID().slice(0, 8);
  return `ui-${Date.now()}-${rand}`;
}

export function OrderEntryForm({ instrument, traderId, onOrderAccepted }: OrderEntryFormProps) {
  const [side, setSide] = useState<OrderSide>("BUY");
  const [orderType, setOrderType] = useState<OrderType>("LIMIT");
  const [priceInput, setPriceInput] = useState<string>("");
  const [qtyInput, setQtyInput] = useState<string>("10");
  const [clientOrderId, setClientOrderId] = useState<string>(generateClientOrderId);
  const [submitting, setSubmitting] = useState<boolean>(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [errorMeta, setErrorMeta] = useState<string | null>(null);
  const [successMsg, setSuccessMsg] = useState<string | null>(null);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setErrorMsg(null);
    setErrorMeta(null);
    setSuccessMsg(null);

    if (!/^[a-zA-Z0-9_-]{3,64}$/.test(traderId)) {
      setErrorMsg("Trader ID must be 3–64 characters matching [a-zA-Z0-9_-].");
      return;
    }
    const trimmedClientId = clientOrderId.trim();
    if (!/^[a-zA-Z0-9._:-]{1,64}$/.test(trimmedClientId)) {
      setErrorMsg("Client Order ID must be 1–64 characters matching [a-zA-Z0-9._:-].");
      return;
    }

    let quantity: number;
    let priceTicks: number | undefined;
    try {
      quantity = parsePositiveInteger(qtyInput, "Quantity");
      if (orderType === "LIMIT") {
        priceTicks = parseDecimalToTicks(priceInput, instrument.tickScale);
      }
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Invalid input.");
      return;
    }

    const body: SubmitOrderRequest =
      orderType === "LIMIT"
        ? { clientOrderId: trimmedClientId, symbol: instrument.symbol, side, orderType, priceTicks, quantity }
        : { clientOrderId: trimmedClientId, symbol: instrument.symbol, side, orderType, quantity };

    setSubmitting(true);
    try {
      const result = await submitOrder(traderId, body);
      onOrderAccepted(result.order);
      setSuccessMsg(
        `${result.order.symbol} ${result.order.side} ${result.order.orderType} ${result.order.status} (filled ${result.order.filledQty}/${result.order.originalQty})` +
          (result.idempotentReplay ? " [Idempotent Replay]" : ""),
      );
      setClientOrderId(generateClientOrderId());
    } catch (err) {
      if (err instanceof ApiError) {
        setErrorMsg(err.message);
        const parts: string[] = [`HTTP ${err.status}`];
        if (err.problem.errorCode) parts.push(err.problem.errorCode);
        if (err.problem.reasonCode) parts.push(`reason=${err.problem.reasonCode}`);
        if (err.problem.orderId) parts.push(`orderId=${err.problem.orderId}`);
        if (err.retryAfter) parts.push(`retryAfter=${err.retryAfter}s`);
        if (err.problem.correlationId) parts.push(`cid=${err.problem.correlationId}`);
        setErrorMeta(parts.join(" · "));
      } else {
        setErrorMsg(err instanceof Error ? err.message : "Order submission failed.");
      }
    } finally {
      setSubmitting(false);
    }
  }

  const halted = instrument.status === "HALTED";

  return (
    <section className="panel" aria-labelledby="order-entry-heading">
      <div className="panel-header">
        <h2 id="order-entry-heading">Order Entry</h2>
        <span className={`badge ${halted ? "badge-danger" : "badge-ok"}`}>{instrument.status}</span>
      </div>

      <form className="order-form" onSubmit={handleSubmit} noValidate>
        <div className="segmented" role="group" aria-label="Order side">
          <button
            type="button"
            className={`seg-btn ${side === "BUY" ? "active-buy" : ""}`}
            aria-pressed={side === "BUY"}
            onClick={() => setSide("BUY")}
          >
            BUY
          </button>
          <button
            type="button"
            className={`seg-btn ${side === "SELL" ? "active-sell" : ""}`}
            aria-pressed={side === "SELL"}
            onClick={() => setSide("SELL")}
          >
            SELL
          </button>
        </div>

        <label className="field">
          <span>Order Type</span>
          <select value={orderType} onChange={(e) => setOrderType(e.target.value as OrderType)}>
            <option value="LIMIT">LIMIT (GTC)</option>
            <option value="MARKET">MARKET (IOC)</option>
          </select>
        </label>

        {orderType === "LIMIT" ? (
          <label className="field">
            <span>
              Price ({formatTicks(instrument.minPriceTicks, instrument.tickScale)}–
              {formatTicks(instrument.maxPriceTicks, instrument.tickScale)}, tick{" "}
              {formatTicks(instrument.tickSizeTicks, instrument.tickScale)})
            </span>
            <input
              type="text"
              inputMode="decimal"
              placeholder={formatTicks(instrument.minPriceTicks, instrument.tickScale)}
              value={priceInput}
              onChange={(e) => setPriceInput(e.target.value)}
              required
            />
          </label>
        ) : (
          <p className="hint-box">MARKET orders execute immediately (IOC) and never rest on the book.</p>
        )}

        <label className="field">
          <span>
            Quantity (lot {instrument.lotSize}, min {instrument.minQuantity}, max{" "}
            {instrument.maxQuantity.toLocaleString()})
          </span>
          <input
            type="text"
            inputMode="numeric"
            value={qtyInput}
            onChange={(e) => setQtyInput(e.target.value)}
            required
          />
        </label>

        <label className="field">
          <span>Client Order ID (idempotency key)</span>
          <div className="inline-row">
            <input
              type="text"
              value={clientOrderId}
              onChange={(e) => setClientOrderId(e.target.value)}
              maxLength={64}
              required
            />
            <button
              type="button"
              className="btn-ghost"
              onClick={() => setClientOrderId(generateClientOrderId())}
              aria-label="Regenerate client order ID"
            >
              New
            </button>
          </div>
        </label>

        <button
          type="submit"
          className={`btn-submit ${side === "BUY" ? "btn-buy" : "btn-sell"}`}
          disabled={submitting || halted}
        >
          {submitting ? "Submitting…" : `${side} ${instrument.symbol} (${orderType})`}
        </button>

        {errorMsg && (
          <div className="alert alert-error" role="alert">
            <strong>{errorMsg}</strong>
            {errorMeta && <div className="alert-meta">{errorMeta}</div>}
          </div>
        )}
        {successMsg && (
          <div className="alert alert-success" role="status">
            {successMsg}
          </div>
        )}
      </form>
    </section>
  );
}
