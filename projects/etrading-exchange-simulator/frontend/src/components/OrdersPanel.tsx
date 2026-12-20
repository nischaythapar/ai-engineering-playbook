import { Fragment, useEffect, useRef, useState, type FormEvent } from "react";
import { ApiError, cancelOrder, fetchOrder } from "../lib/api.ts";
import { formatTicks } from "../lib/price.ts";
import type { OrderResponseDto } from "../types/api.ts";
import { OrderLifecycleInspector } from "./OrderLifecycleInspector.tsx";

export type OrderViewFilter = "OPEN" | "ALL";

interface OrdersPanelProps {
  readonly traderId: string;
  readonly tickScaleBySymbol: Readonly<Record<string, number>>;
  readonly orders: readonly OrderResponseDto[];
  readonly viewFilter: OrderViewFilter;
  readonly onViewFilterChange: (filter: OrderViewFilter) => void;
  readonly loading: boolean;
  readonly error: string | null;
  readonly nextCursor: string | null;
  readonly onRefresh: () => void;
  readonly onLoadMore: () => void;
  readonly onOrderUpdated: (order: OrderResponseDto, fromLookup?: boolean) => void;
  readonly onOrderMutated: (order: OrderResponseDto) => void;
  readonly title?: string;
}

function shortId(uuid: string): string {
  return uuid.length > 13 ? `${uuid.slice(0, 8)}…` : uuid;
}

export function OrdersPanel({
  traderId,
  tickScaleBySymbol,
  orders,
  viewFilter,
  onViewFilterChange,
  loading,
  error,
  nextCursor,
  onRefresh,
  onLoadMore,
  onOrderUpdated,
  onOrderMutated,
  title = "Orders Blotter",
}: OrdersPanelProps) {
  const [lookupId, setLookupId] = useState("");
  const [busyIds, setBusyIds] = useState<ReadonlySet<string>>(() => new Set());
  const [panelError, setPanelError] = useState<string | null>(null);

  const [inspectedOrder, setInspectedOrder] = useState<OrderResponseDto | null>(null);
  const [inspectorOpen, setInspectorOpen] = useState<boolean>(false);
  const [inspectorLoading, setInspectorLoading] = useState<boolean>(false);
  const [inspectorError, setInspectorError] = useState<string | null>(null);

  const activeTraderRef = useRef<string>(traderId);
  const inspectReqIdRef = useRef<number>(0);

  useEffect(() => {
    activeTraderRef.current = traderId;
    inspectReqIdRef.current += 1;
    setInspectorOpen(false);
    setInspectedOrder(null);
    setInspectorError(null);
    setPanelError(null);
  }, [traderId]);

  useEffect(() => {
    setPanelError(null);
  }, [viewFilter]);

  function setBusy(id: string, busy: boolean) {
    setBusyIds((prev) => {
      const next = new Set(prev);
      if (busy) {
        next.add(id);
      } else {
        next.delete(id);
      }
      return next;
    });
  }

  const traderValid = /^[a-zA-Z0-9_-]{3,64}$/.test(traderId);

  async function openInspectorForOrder(orderId: string, fromLookup = false, fallback?: OrderResponseDto) {
    const reqTrader = traderId;
    const reqId = ++inspectReqIdRef.current;
    setInspectorOpen(true);
    setInspectorError(null);
    setInspectorLoading(true);
    if (fallback) {
      setInspectedOrder(fallback);
    }
    try {
      const full = await fetchOrder(reqTrader, orderId, true);
      if (activeTraderRef.current !== reqTrader || inspectReqIdRef.current !== reqId) return;
      setInspectedOrder(full);
      onOrderUpdated(full, fromLookup);
    } catch (err) {
      if (activeTraderRef.current !== reqTrader || inspectReqIdRef.current !== reqId) return;
      setInspectorError(err instanceof ApiError ? err.message : "Failed to load order lifecycle.");
    } finally {
      if (inspectReqIdRef.current === reqId) {
        setInspectorLoading(false);
      }
    }
  }

  async function handleLookup(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const id = lookupId.trim();
    if (!id || !traderValid) return;
    setPanelError(null);
    setBusy("lookup", true);
    try {
      await openInspectorForOrder(id, true);
      setLookupId("");
    } finally {
      setBusy("lookup", false);
    }
  }

  async function handleCancel(orderId: string) {
    const reqTrader = traderId;
    setPanelError(null);
    setBusy(orderId, true);
    try {
      const updated = await cancelOrder(reqTrader, orderId);
      if (activeTraderRef.current !== reqTrader) return;
      onOrderMutated(updated);
      if (inspectedOrder?.orderId === orderId) {
        void openInspectorForOrder(orderId, false, updated);
      }
    } catch (err) {
      if (activeTraderRef.current !== reqTrader) return;
      if (err instanceof ApiError && err.status === 409) {
        try {
          const reconciled = await fetchOrder(reqTrader, orderId, true);
          if (activeTraderRef.current !== reqTrader) return;
          onOrderMutated(reconciled);
          if (inspectedOrder?.orderId === orderId) {
            setInspectedOrder(reconciled);
          }
          setPanelError(`${err.message} — refreshed status: ${reconciled.status}`);
        } catch {
          if (activeTraderRef.current !== reqTrader) return;
          setPanelError(`${err.message} (HTTP 409)`);
        }
      } else {
        setPanelError(err instanceof ApiError ? `${err.message} (HTTP ${err.status})` : "Cancel failed.");
      }
    } finally {
      setBusy(orderId, false);
    }
  }

  return (
    <section className="panel blotter-panel" aria-labelledby="orders-heading">
      <div className="panel-header blotter-toolbar">
        <div className="blotter-title-group">
          <h2 id="orders-heading">{title}</h2>
          <span className="muted mono">{orders.length} ROWS</span>
        </div>

        <div className="blotter-controls">
          <form className="blotter-lookup" onSubmit={handleLookup}>
            <input
              type="text"
              aria-label="Look up order by UUID"
              placeholder="Inspect UUID…"
              value={lookupId}
              onChange={(e) => setLookupId(e.target.value)}
            />
            <button
              type="submit"
              className="btn-ghost btn-xs"
              disabled={busyIds.has("lookup") || !traderValid || !lookupId.trim()}
            >
              Inspect
            </button>
          </form>

          <div className="segmented-control" role="group" aria-label="Order filter">
            <button
              type="button"
              className={viewFilter === "OPEN" ? "seg-btn seg-btn-active" : "seg-btn"}
              aria-pressed={viewFilter === "OPEN"}
              onClick={() => onViewFilterChange("OPEN")}
            >
              Open
            </button>
            <button
              type="button"
              className={viewFilter === "ALL" ? "seg-btn seg-btn-active" : "seg-btn"}
              aria-pressed={viewFilter === "ALL"}
              onClick={() => onViewFilterChange("ALL")}
            >
              All History
            </button>
          </div>

          <button
            type="button"
            className="btn-ghost btn-xs"
            disabled={loading || !traderValid}
            onClick={onRefresh}
          >
            {loading ? "Sync…" : "Refresh"}
          </button>
        </div>
      </div>

      {error && (
        <div className="alert alert-error" role="alert">
          {error}
        </div>
      )}
      {panelError && (
        <div className="alert alert-error" role="alert">
          {panelError}
        </div>
      )}

      {!traderValid ? (
        <p className="empty-state">No trader identity attached to this session.</p>
      ) : loading && orders.length === 0 ? (
        <p className="empty-state">Loading orders from GET /v1/orders…</p>
      ) : orders.length === 0 ? (
        <p className="empty-state">
          {viewFilter === "OPEN"
            ? "No open orders for this trader."
            : "No orders recorded yet for this trader."}
        </p>
      ) : (
        <>
          <div className="table-scroll">
            <table className="data-table blotter-table">
              <thead>
                <tr>
                  <th scope="col">Order ID</th>
                  <th scope="col">Instrument</th>
                  <th scope="col">Side</th>
                  <th scope="col">Type</th>
                  <th scope="col" className="num-right">Price</th>
                  <th scope="col" className="num-right">Orig Qty</th>
                  <th scope="col" className="num-right">Filled</th>
                  <th scope="col" className="num-right">Rem Qty</th>
                  <th scope="col">Status</th>
                  <th scope="col" className="num-right">Actions</th>
                </tr>
              </thead>
              <tbody>
                {orders.map((order) => {
                  const scale = tickScaleBySymbol[order.symbol] ?? 2;
                  const active = order.status === "NEW" || order.status === "PARTIALLY_FILLED";
                  const rowBusy = busyIds.has(order.orderId);
                  return (
                    <Fragment key={order.orderId}>
                      <tr className={inspectedOrder?.orderId === order.orderId && inspectorOpen ? "watch-row-active" : undefined}>
                        <td className="mono muted" title={order.orderId}>
                          {shortId(order.orderId)}
                        </td>
                        <td className="mono">{order.symbol}</td>
                        <td className={order.side === "BUY" ? "bid-text strong" : "ask-text strong"}>
                          {order.side}
                        </td>
                        <td className="mono muted">{order.orderType}</td>
                        <td className="mono num-right">
                          {order.priceTicks === null ? "MKT" : formatTicks(order.priceTicks, scale)}
                        </td>
                        <td className="mono num-right">{order.originalQty.toLocaleString()}</td>
                        <td className="mono num-right">{order.filledQty.toLocaleString()}</td>
                        <td className="mono num-right">{order.remainingQty.toLocaleString()}</td>
                        <td>
                          <span className={`badge status-${order.status.toLowerCase()}`}>{order.status}</span>
                        </td>
                        <td className="num-right actions-cell">
                          <button
                            type="button"
                            className="btn-link"
                            disabled={rowBusy}
                            onClick={() => void openInspectorForOrder(order.orderId, false, order)}
                          >
                            Lifecycle
                          </button>
                          {active && (
                            <button
                              type="button"
                              className="btn-danger-pill"
                              disabled={rowBusy}
                              onClick={() => void handleCancel(order.orderId)}
                            >
                              {rowBusy ? "…" : "Cancel"}
                            </button>
                          )}
                        </td>
                      </tr>
                    </Fragment>
                  );
                })}
              </tbody>
            </table>
          </div>
          {nextCursor && (
            <div className="blotter-footer">
              <button type="button" className="btn-ghost btn-xs" disabled={loading} onClick={onLoadMore}>
                {loading ? "Loading…" : "Load older orders"}
              </button>
            </div>
          )}
        </>
      )}

      {inspectorOpen && (
        <OrderLifecycleInspector
          order={inspectedOrder}
          tickScale={inspectedOrder ? (tickScaleBySymbol[inspectedOrder.symbol] ?? 2) : 2}
          loading={inspectorLoading}
          error={inspectorError}
          onRefresh={(id) => void openInspectorForOrder(id, false, inspectedOrder ?? undefined)}
          onClose={() => {
            inspectReqIdRef.current += 1;
            setInspectorOpen(false);
          }}
        />
      )}
    </section>
  );
}
