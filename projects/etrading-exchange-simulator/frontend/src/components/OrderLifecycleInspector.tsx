import { useEffect } from "react";
import { formatTicks } from "../lib/price.ts";
import type { OrderEventDto, OrderResponseDto } from "../types/api.ts";

interface OrderLifecycleInspectorProps {
  readonly order: OrderResponseDto | null;
  readonly tickScale: number;
  readonly loading: boolean;
  readonly error: string | null;
  readonly onRefresh: (orderId: string) => void;
  readonly onClose: () => void;
}

function formatUtcTimestamp(iso: string): string {
  const parsed = new Date(iso);
  return Number.isNaN(parsed.getTime()) ? "—" : parsed.toISOString().replace("T", " ").slice(0, 23) + " UTC";
}

function shortId(uuid: string): string {
  return uuid.length > 13 ? `${uuid.slice(0, 8)}…` : uuid;
}

function eventToneClass(eventType: string): string {
  switch (eventType) {
    case "ORDER_ACCEPTED":
      return "tl-dot-accent";
    case "ORDER_PARTIALLY_FILLED":
      return "tl-dot-warn";
    case "ORDER_FILLED":
      return "tl-dot-bid";
    case "ORDER_CANCELED":
    case "ORDER_REJECTED":
      return "tl-dot-ask";
    default:
      return "tl-dot-muted";
  }
}

function summarizePayload(ev: OrderEventDto): string {
  try {
    const parsed = JSON.parse(ev.payloadJson) as Record<string, unknown>;
    const parts: string[] = [];
    if (typeof parsed.side === "string") parts.push(parsed.side);
    if (typeof parsed.type === "string") parts.push(parsed.type);
    if (typeof parsed.qty === "number") parts.push(`qty=${parsed.qty}`);
    if (typeof parsed.fillQty === "number") parts.push(`fill=${parsed.fillQty}`);
    if (typeof parsed.filledQty === "number") parts.push(`filled=${parsed.filledQty}`);
    if (typeof parsed.remainingQty === "number") parts.push(`rem=${parsed.remainingQty}`);
    if (typeof parsed.canceledQty === "number") parts.push(`canceled=${parsed.canceledQty}`);
    if (typeof parsed.reasonCode === "string") parts.push(`reason=${parsed.reasonCode}`);
    if (typeof parsed.reason === "string") parts.push(`reason=${parsed.reason}`);
    if (typeof parsed.schemaVersion === "number") parts.push(`v${parsed.schemaVersion}`);
    return parts.length > 0 ? parts.join(" · ") : "Lifecycle event recorded";
  } catch {
    return "Unparsed payload";
  }
}

export function OrderLifecycleInspector({
  order,
  tickScale,
  loading,
  error,
  onRefresh,
  onClose,
}: OrderLifecycleInspectorProps) {
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        onClose();
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [onClose]);

  const orig = order?.originalQty ?? 0;
  const filledPct = orig > 0 && order ? Math.round((order.filledQty / orig) * 100) : 0;
  const canceledPct = orig > 0 && order ? Math.round((order.canceledQty / orig) * 100) : 0;
  const remainingPct = orig > 0 ? Math.max(0, 100 - filledPct - canceledPct) : 0;

  const sortedEvents = order?.events
    ? [...order.events].sort((a, b) =>
        a.engineSeq !== b.engineSeq ? a.engineSeq - b.engineSeq : a.eventIndex - b.eventIndex,
      )
    : [];

  const sortedFills = order?.fills
    ? [...order.fills].sort((a, b) =>
        a.engineSeq !== b.engineSeq ? a.engineSeq - b.engineSeq : a.fillIndex - b.fillIndex,
      )
    : [];

  return (
    <div className="inspector-backdrop" role="presentation" onClick={onClose}>
      <aside
        className="inspector-drawer"
        role="dialog"
        aria-modal="true"
        aria-labelledby="inspector-title"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="inspector-header">
          <div className="inspector-title-group">
            <h2 id="inspector-title">Order Lifecycle Inspector</h2>
            {order && (
              <div className="inspector-badges">
                <span className="mono strong">{order.symbol}</span>
                <span className={`badge ${order.side === "BUY" ? "badge-ok" : "badge-danger"}`}>
                  {order.side}
                </span>
                <span className="badge">{order.orderType}</span>
                <span className={`badge status-${order.status.toLowerCase()}`}>{order.status}</span>
              </div>
            )}
          </div>
          <div className="inspector-actions">
            {order && (
              <button
                type="button"
                className="btn-ghost btn-xs"
                disabled={loading}
                onClick={() => onRefresh(order.orderId)}
              >
                {loading ? "Sync…" : "Refresh"}
              </button>
            )}
            <button
              type="button"
              className="btn-ghost btn-xs"
              aria-label="Close inspector"
              onClick={onClose}
            >
              Close
            </button>
          </div>
        </div>

        <div className="inspector-body">
          {error && (
            <div className="alert alert-error" role="alert">
              {error}
            </div>
          )}

          {loading && !order && (
            <p className="empty-state mono">Loading persisted order lifecycle…</p>
          )}

          {order && (
            <>
              {order.reasonCode && (
                <div className="alert alert-error" role="status">
                  <strong>Reason Code:</strong> <span className="mono">{order.reasonCode}</span>
                </div>
              )}

              <section className="inspector-section" aria-label="Order summary">
                <div className="inspector-grid">
                  <div className="kv-cell kv-span-2">
                    <span className="stat-label">Order ID</span>
                    <span className="mono kv-val">{order.orderId}</span>
                  </div>
                  <div className="kv-cell kv-span-2">
                    <span className="stat-label">Client Order ID</span>
                    <span className="mono kv-val">{order.clientOrderId}</span>
                  </div>
                  <div className="kv-cell">
                    <span className="stat-label">Price</span>
                    <span className="mono kv-val">
                      {order.priceTicks === null ? "MKT" : formatTicks(order.priceTicks, tickScale)}
                    </span>
                  </div>
                  <div className="kv-cell">
                    <span className="stat-label">Accepted Seq</span>
                    <span className="mono kv-val">
                      {order.acceptedEngineSeq === null ? "—" : `#${order.acceptedEngineSeq}`}
                    </span>
                  </div>
                  <div className="kv-cell">
                    <span className="stat-label">Last Seq</span>
                    <span className="mono kv-val">#{order.lastEngineSeq}</span>
                  </div>
                  <div className="kv-cell">
                    <span className="stat-label">Trader</span>
                    <span className="mono kv-val">{order.traderId}</span>
                  </div>
                  <div className="kv-cell kv-span-2">
                    <span className="stat-label">Created</span>
                    <span className="mono kv-val muted">{formatUtcTimestamp(order.createdAt)}</span>
                  </div>
                  <div className="kv-cell kv-span-2">
                    <span className="stat-label">Updated</span>
                    <span className="mono kv-val muted">{formatUtcTimestamp(order.updatedAt)}</span>
                  </div>
                </div>

                <div className="qty-conservation">
                  <div className="qty-bar" aria-label="Quantity conservation breakdown">
                    {filledPct > 0 && (
                      <span className="qty-seg qty-seg-filled" style={{ width: `${filledPct}%` }} />
                    )}
                    {remainingPct > 0 && (
                      <span className="qty-seg qty-seg-open" style={{ width: `${remainingPct}%` }} />
                    )}
                    {canceledPct > 0 && (
                      <span className="qty-seg qty-seg-canceled" style={{ width: `${canceledPct}%` }} />
                    )}
                  </div>
                  <div className="qty-legend mono">
                    <span>Orig: <strong>{order.originalQty.toLocaleString()}</strong></span>
                    <span className="bid-text">Filled: <strong>{order.filledQty.toLocaleString()}</strong></span>
                    <span className="warn-text">Rem: <strong>{order.remainingQty.toLocaleString()}</strong></span>
                    <span className="ask-text">Canceled: <strong>{order.canceledQty.toLocaleString()}</strong></span>
                  </div>
                </div>
              </section>

              <section className="inspector-section" aria-labelledby="inspector-fills-heading">
                <div className="inspector-sec-head">
                  <h3 id="inspector-fills-heading">Executions</h3>
                  <span className="mono muted">{sortedFills.length}</span>
                </div>
                {sortedFills.length === 0 ? (
                  <p className="empty-inline">No executions recorded for this order.</p>
                ) : (
                  <div className="table-scroll">
                    <table className="data-table">
                      <thead>
                        <tr>
                          <th scope="col">Seq</th>
                          <th scope="col">Trade ID</th>
                          <th scope="col" className="num-right">Price</th>
                          <th scope="col" className="num-right">Qty</th>
                          <th scope="col" className="num-right">Time (UTC)</th>
                        </tr>
                      </thead>
                      <tbody>
                        {sortedFills.map((f) => (
                          <tr key={f.tradeId}>
                            <td className="mono">
                              #{f.engineSeq}.{f.fillIndex}
                            </td>
                            <td className="mono muted" title={f.tradeId}>
                              {shortId(f.tradeId)}
                            </td>
                            <td className="mono num-right">{formatTicks(f.priceTicks, tickScale)}</td>
                            <td className="mono num-right">{f.quantity.toLocaleString()}</td>
                            <td className="mono num-right muted">
                              {new Date(f.executedAt).toISOString().slice(11, 23)}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </section>

              <section className="inspector-section" aria-labelledby="inspector-timeline-heading">
                <div className="inspector-sec-head">
                  <h3 id="inspector-timeline-heading">Lifecycle Timeline</h3>
                  <span className="mono muted">{sortedEvents.length} EVENTS</span>
                </div>
                {sortedEvents.length === 0 ? (
                  <p className="empty-inline">No persisted lifecycle events returned for this order.</p>
                ) : (
                  <ol className="timeline">
                    {sortedEvents.map((ev) => (
                      <li key={`${ev.engineSeq}-${ev.eventIndex}`} className="timeline-item">
                        <span className={`tl-dot ${eventToneClass(ev.eventType)}`} aria-hidden="true" />
                        <div className="timeline-content">
                          <div className="timeline-top">
                            <span className="mono strong">{ev.eventType}</span>
                            <span className="mono muted">#{ev.engineSeq}.{ev.eventIndex}</span>
                          </div>
                          <div className="mono timeline-summary">{summarizePayload(ev)}</div>
                          <div className="mono timeline-meta muted">
                            <span>{formatUtcTimestamp(ev.occurredAt)}</span>
                            {ev.correlationId && <span>cid={ev.correlationId}</span>}
                          </div>
                          <details className="timeline-raw">
                            <summary className="mono">Raw payload</summary>
                            <pre className="mono">{ev.payloadJson}</pre>
                          </details>
                        </div>
                      </li>
                    ))}
                  </ol>
                )}
              </section>
            </>
          )}
        </div>
      </aside>
    </div>
  );
}
