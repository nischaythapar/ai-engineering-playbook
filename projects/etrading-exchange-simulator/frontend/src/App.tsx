import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { AdminUsersPanel } from "./components/AdminUsersPanel.tsx";
import { LoginScreen } from "./components/LoginScreen.tsx";
import { MarketStatsStrip } from "./components/MarketStatsStrip.tsx";
import { MarketWatchPanel, type MarketWatchEntry } from "./components/MarketWatchPanel.tsx";
import { ModulePlaceholder } from "./components/ModulePlaceholder.tsx";
import { OrderBookLadder } from "./components/OrderBookLadder.tsx";
import { OrderEntryForm } from "./components/OrderEntryForm.tsx";
import { OrdersPanel, type OrderViewFilter } from "./components/OrdersPanel.tsx";
import { TradeTape } from "./components/TradeTape.tsx";
import {
  ApiError,
  fetchCsrf,
  fetchInstruments,
  fetchMe,
  fetchOrderBook,
  fetchOrders,
  fetchTrades,
  logout,
  setUnauthorizedHandler,
} from "./lib/api.ts";
import type {
  AuthUserDto,
  InstrumentDto,
  OrderBookResponseDto,
  OrderResponseDto,
  OrderStatus,
  TradeDto,
} from "./types/api.ts";

const POLL_INTERVAL_MS = 2000;
const ORDERS_PAGE_LIMIT = 25;
const OPEN_STATUSES: readonly OrderStatus[] = ["NEW", "PARTIALLY_FILLED"];

type WorkspaceNavId =
  | "desk"
  | "orders"
  | "analytics"
  | "risk"
  | "compliance"
  | "operations";

interface NavItem {
  readonly id: WorkspaceNavId;
  readonly label: string;
  readonly badge?: string;
}

const NAV_ITEMS: readonly NavItem[] = [
  { id: "desk", label: "Trading Desk" },
  { id: "orders", label: "Orders" },
  { id: "analytics", label: "Execution Analytics", badge: "PLAN" },
  { id: "risk", label: "Risk", badge: "PLAN" },
  { id: "compliance", label: "Compliance", badge: "PLAN" },
  { id: "operations", label: "Operations" },
];

function mergeOrdersById(
  first: readonly OrderResponseDto[],
  second: readonly OrderResponseDto[],
): readonly OrderResponseDto[] {
  const seen = new Set<string>();
  const merged: OrderResponseDto[] = [];
  for (const o of first) {
    if (!seen.has(o.orderId)) {
      seen.add(o.orderId);
      merged.push(o);
    }
  }
  for (const o of second) {
    if (!seen.has(o.orderId)) {
      seen.add(o.orderId);
      merged.push(o);
    }
  }
  return merged;
}

function mergeTradesNewestFirst(
  newest: readonly TradeDto[],
  existing: readonly TradeDto[],
): readonly TradeDto[] {
  const seen = new Set<string>();
  const merged: TradeDto[] = [];
  for (const t of newest) {
    if (!seen.has(t.tradeId)) {
      seen.add(t.tradeId);
      merged.push(t);
    }
  }
  for (const t of existing) {
    if (!seen.has(t.tradeId)) {
      seen.add(t.tradeId);
      merged.push(t);
    }
  }
  return merged;
}

function summarizeWatchEntry(
  book: OrderBookResponseDto | null,
  trades: readonly TradeDto[],
): MarketWatchEntry {
  const vol = trades.length > 0 ? trades.reduce((sum, t) => sum + BigInt(t.quantity), 0n) : null;
  return {
    lastPriceTicks: trades[0]?.priceTicks ?? null,
    prevPriceTicks: trades[1]?.priceTicks ?? null,
    bestBidTicks: book?.bestBidTicks ?? null,
    bestAskTicks: book?.bestAskTicks ?? null,
    recentVolume: vol,
  };
}

export function App() {
  const [authUser, setAuthUser] = useState<AuthUserDto | null>(null);
  const [authChecking, setAuthChecking] = useState<boolean>(true);
  const [sessionExpired, setSessionExpired] = useState<boolean>(false);

  const [activeNav, setActiveNav] = useState<WorkspaceNavId>("desk");

  const [instruments, setInstruments] = useState<readonly InstrumentDto[]>([]);
  const [selectedSymbol, setSelectedSymbol] = useState<string>("");
  const [depth, setDepth] = useState<number>(10);

  const [instrumentsError, setInstrumentsError] = useState<string | null>(null);
  const [book, setBook] = useState<OrderBookResponseDto | null>(null);
  const [bookInitialLoading, setBookInitialLoading] = useState<boolean>(false);
  const [bookError, setBookError] = useState<string | null>(null);

  const [trades, setTrades] = useState<readonly TradeDto[]>([]);
  const [nextCursor, setNextCursor] = useState<string | null>(null);
  const [tradesLoadingMore, setTradesLoadingMore] = useState<boolean>(false);
  const [tradesError, setTradesError] = useState<string | null>(null);

  const [watchMap, setWatchMap] = useState<Readonly<Record<string, MarketWatchEntry | undefined>>>({});

  const [trackedOrders, setTrackedOrders] = useState<readonly OrderResponseDto[]>([]);
  const [orderViewFilter, setOrderViewFilter] = useState<OrderViewFilter>("OPEN");
  const [ordersCursor, setOrdersCursor] = useState<string | null>(null);
  const [ordersLoading, setOrdersLoading] = useState<boolean>(false);
  const [ordersError, setOrdersError] = useState<string | null>(null);

  const hasPaginatedRef = useRef<boolean>(false);
  const activeKeyRef = useRef<string>("");
  const activeOrdersKeyRef = useRef<string>("");
  const ordersReqIdRef = useRef<number>(0);
  const ordersAbortRef = useRef<AbortController | null>(null);

  const traderId = authUser?.role === "TRADER" ? (authUser.traderId ?? "") : "";

  const resetMarketAndOrders = useCallback(() => {
    ordersAbortRef.current?.abort();
    setInstruments([]);
    setSelectedSymbol("");
    setInstrumentsError(null);
    setBook(null);
    setBookError(null);
    setTrades([]);
    setNextCursor(null);
    setTradesError(null);
    setWatchMap({});
    setTrackedOrders([]);
    setOrdersCursor(null);
    setOrdersError(null);
    setOrdersLoading(false);
    setActiveNav("desk");
  }, []);

  useEffect(() => {
    setUnauthorizedHandler(() => {
      setAuthUser(null);
      setSessionExpired(true);
      resetMarketAndOrders();
    });
    return () => setUnauthorizedHandler(null);
  }, [resetMarketAndOrders]);

  useEffect(() => {
    let active = true;
    (async () => {
      try {
        await fetchCsrf();
        const me = await fetchMe();
        if (active) {
          setAuthUser(me);
        }
      } catch {
        if (active) {
          setAuthUser(null);
        }
      } finally {
        if (active) {
          setAuthChecking(false);
        }
      }
    })();
    return () => {
      active = false;
    };
  }, []);

  const selectedInstrument = useMemo(
    () => instruments.find((i) => i.symbol === selectedSymbol) ?? null,
    [instruments, selectedSymbol],
  );

  const visibleOrders = useMemo(
    () =>
      trackedOrders.filter((o) => {
        if (o.traderId !== traderId) return false;
        if (orderViewFilter === "OPEN") {
          return o.status === "NEW" || o.status === "PARTIALLY_FILLED";
        }
        return true;
      }),
    [trackedOrders, traderId, orderViewFilter],
  );

  const tickScaleBySymbol = useMemo(() => {
    const map: Record<string, number> = {};
    for (const inst of instruments) {
      map[inst.symbol] = inst.tickScale;
    }
    return map;
  }, [instruments]);

  const loadInstruments = useCallback(async () => {
    setInstrumentsError(null);
    try {
      const list = await fetchInstruments();
      setInstruments(list);
      setSelectedSymbol((prev) => prev || list[0]?.symbol || "");
    } catch (err) {
      setInstrumentsError(
        err instanceof ApiError ? err.message : "Could not load instruments from backend.",
      );
    }
  }, []);

  const refreshWatchlistOthers = useCallback(
    async (allInstruments: readonly InstrumentDto[], activeSymbol: string, signal?: AbortSignal) => {
      const others = allInstruments.filter((i) => i.symbol !== activeSymbol);
      if (others.length === 0) return;
      const updates: Record<string, MarketWatchEntry> = {};
      await Promise.all(
        others.map(async (inst) => {
          try {
            const [b, t] = await Promise.all([
              fetchOrderBook(inst.symbol, 1, signal),
              fetchTrades(inst.symbol, 25, null, signal),
            ]);
            if (!signal?.aborted) {
              updates[inst.symbol] = summarizeWatchEntry(b, t.trades);
            }
          } catch {
            // Keep prior cached entry or leave blank if instrument fetch fails.
          }
        }),
      );
      if (!signal?.aborted && Object.keys(updates).length > 0) {
        setWatchMap((prev) => ({ ...prev, ...updates }));
      }
    },
    [],
  );

  const refreshMarket = useCallback(
    async (symbol: string, bookDepth: number, isInitial: boolean, signal?: AbortSignal) => {
      const key = `${symbol}:${bookDepth}`;
      if (isInitial) {
        setBookInitialLoading(true);
      }
      try {
        const [bookRes, tradesRes] = await Promise.all([
          fetchOrderBook(symbol, bookDepth, signal),
          fetchTrades(symbol, 25, null, signal),
        ]);
        if (signal?.aborted || activeKeyRef.current !== key) {
          return;
        }
        setBook(bookRes);
        setBookError(null);
        setTrades((prev) =>
          hasPaginatedRef.current ? mergeTradesNewestFirst(tradesRes.trades, prev) : tradesRes.trades,
        );
        if (!hasPaginatedRef.current) {
          setNextCursor(tradesRes.nextCursor);
        }
        setTradesError(null);
        setWatchMap((prev) => ({
          ...prev,
          [symbol]: summarizeWatchEntry(bookRes, tradesRes.trades),
        }));
      } catch (err) {
        if (signal?.aborted || activeKeyRef.current !== key) {
          return;
        }
        const msg = err instanceof ApiError ? err.message : "Failed to refresh market data.";
        setBookError(msg);
        setTradesError(msg);
      } finally {
        if (isInitial && activeKeyRef.current === key) {
          setBookInitialLoading(false);
        }
      }
    },
    [],
  );

  useEffect(() => {
    if (!authUser) return;
    void loadInstruments();
  }, [authUser, loadInstruments]);

  useEffect(() => {
    if (!authUser || !selectedSymbol) return;
    const key = `${selectedSymbol}:${depth}`;
    activeKeyRef.current = key;
    hasPaginatedRef.current = false;
    setBook(null);
    setTrades([]);
    setNextCursor(null);

    const controller = new AbortController();
    let timerId: number | undefined;
    let cancelled = false;
    let tickCount = 0;

    const loop = async (initial: boolean) => {
      await refreshMarket(selectedSymbol, depth, initial, controller.signal);
      // Refresh secondary watchlist instruments on initial load and every 3rd poll (~6s) to avoid excessive API load.
      if (initial || tickCount % 3 === 0) {
        void refreshWatchlistOthers(instruments, selectedSymbol, controller.signal);
      }
      tickCount += 1;
      if (!cancelled) {
        timerId = window.setTimeout(() => void loop(false), POLL_INTERVAL_MS);
      }
    };
    void loop(true);

    return () => {
      cancelled = true;
      controller.abort();
      if (timerId !== undefined) {
        window.clearTimeout(timerId);
      }
    };
  }, [authUser, selectedSymbol, depth, instruments, refreshMarket, refreshWatchlistOthers]);

  const loadOrders = useCallback(async (trader: string, filter: OrderViewFilter) => {
    const key = `${trader}:${filter}`;
    if (activeOrdersKeyRef.current !== key) {
      return;
    }
    ordersAbortRef.current?.abort();
    if (!trader) {
      ordersAbortRef.current = null;
      setTrackedOrders([]);
      setOrdersCursor(null);
      setOrdersError(null);
      setOrdersLoading(false);
      return;
    }
    const controller = new AbortController();
    ordersAbortRef.current = controller;
    const reqId = ++ordersReqIdRef.current;
    setOrdersLoading(true);
    try {
      const page = await fetchOrders(
        trader,
        {
          statuses: filter === "OPEN" ? OPEN_STATUSES : undefined,
          limit: ORDERS_PAGE_LIMIT,
        },
        controller.signal,
      );
      if (controller.signal.aborted || ordersReqIdRef.current !== reqId || activeOrdersKeyRef.current !== key) {
        return;
      }
      setTrackedOrders(page.orders);
      setOrdersCursor(page.nextCursor);
      setOrdersError(null);
    } catch (err) {
      if (controller.signal.aborted || ordersReqIdRef.current !== reqId || activeOrdersKeyRef.current !== key) {
        return;
      }
      setOrdersError(err instanceof ApiError ? err.message : "Failed to load orders.");
    } finally {
      if (ordersReqIdRef.current === reqId) {
        setOrdersLoading(false);
      }
    }
  }, []);

  useEffect(() => {
    if (!traderId) return;
    const key = `${traderId}:${orderViewFilter}`;
    activeOrdersKeyRef.current = key;
    setTrackedOrders([]);
    setOrdersCursor(null);
    setOrdersError(null);
    void loadOrders(traderId, orderViewFilter);
    return () => {
      ordersAbortRef.current?.abort();
    };
  }, [traderId, orderViewFilter, loadOrders]);

  async function handleLoadMoreOrders() {
    if (!ordersCursor || !traderId) return;
    const key = activeOrdersKeyRef.current;
    const controller = new AbortController();
    ordersAbortRef.current?.abort();
    ordersAbortRef.current = controller;
    const reqId = ++ordersReqIdRef.current;
    setOrdersLoading(true);
    try {
      const page = await fetchOrders(
        traderId,
        {
          statuses: orderViewFilter === "OPEN" ? OPEN_STATUSES : undefined,
          limit: ORDERS_PAGE_LIMIT,
          cursor: ordersCursor,
        },
        controller.signal,
      );
      if (controller.signal.aborted || ordersReqIdRef.current !== reqId || activeOrdersKeyRef.current !== key) return;
      setTrackedOrders((prev) => mergeOrdersById(prev, page.orders));
      setOrdersCursor(page.nextCursor);
      setOrdersError(null);
    } catch (err) {
      if (controller.signal.aborted || ordersReqIdRef.current !== reqId || activeOrdersKeyRef.current !== key) return;
      setOrdersError(err instanceof ApiError ? err.message : "Failed to load older orders.");
    } finally {
      if (ordersReqIdRef.current === reqId) {
        setOrdersLoading(false);
      }
    }
  }

  async function handleLoadMoreTrades() {
    if (!selectedSymbol || !nextCursor) return;
    const key = activeKeyRef.current;
    setTradesLoadingMore(true);
    try {
      const page = await fetchTrades(selectedSymbol, 25, nextCursor);
      if (activeKeyRef.current !== key) return;
      hasPaginatedRef.current = true;
      setTrades((prev) => mergeTradesNewestFirst(prev, page.trades));
      setNextCursor(page.nextCursor);
    } catch (err) {
      if (activeKeyRef.current !== key) return;
      setTradesError(err instanceof ApiError ? err.message : "Failed to load older trades.");
    } finally {
      if (activeKeyRef.current === key) {
        setTradesLoadingMore(false);
      }
    }
  }

  function updateOrderInPlace(order: OrderResponseDto, fromLookup = false) {
    const isOpen = order.status === "NEW" || order.status === "PARTIALLY_FILLED";
    if (fromLookup && orderViewFilter === "OPEN" && !isOpen) {
      setOrderViewFilter("ALL");
    }
    setTrackedOrders((prev) => {
      const exists = prev.some((o) => o.orderId === order.orderId);
      if (exists) {
        return prev.map((o) => (o.orderId === order.orderId ? order : o));
      }
      return [order, ...prev];
    });
  }

  function handleOrderMutated(order: OrderResponseDto) {
    setTrackedOrders((prev) => {
      const isOpen = order.status === "NEW" || order.status === "PARTIALLY_FILLED";
      if (orderViewFilter === "OPEN" && !isOpen) {
        return prev.filter((o) => o.orderId !== order.orderId);
      }
      const exists = prev.some((o) => o.orderId === order.orderId);
      if (exists) {
        return prev.map((o) => (o.orderId === order.orderId ? order : o));
      }
      return [order, ...prev];
    });
    if (selectedSymbol) {
      void refreshMarket(selectedSymbol, depth, false);
    }
    if (traderId) {
      void loadOrders(traderId, orderViewFilter);
    }
  }

  async function handleLogout() {
    try {
      await logout();
    } catch {
      // Clear client session state even if server session already expired.
    } finally {
      setAuthUser(null);
      setSessionExpired(false);
      resetMarketAndOrders();
    }
  }

  if (authChecking) {
    return (
      <main className="loading-screen">
        <div className="mono muted">MERIDIAN · Initializing session…</div>
      </main>
    );
  }

  if (!authUser) {
    return (
      <LoginScreen
        sessionExpired={sessionExpired}
        onAuthenticated={(user) => {
          setSessionExpired(false);
          setAuthUser(user);
        }}
      />
    );
  }

  const connected = !instrumentsError && !bookError && !tradesError && instruments.length > 0;
  const sessionLabel = selectedInstrument
    ? selectedInstrument.status === "ACTIVE"
      ? "CONTINUOUS"
      : "HALTED"
    : "—";

  return (
    <div className="meridian-shell">
      <aside className="sidebar" aria-label="Workspace navigation">
        <div className="sidebar-brand">
          <div className="brand-title">MERIDIAN</div>
          <div className="brand-subtitle">INSTITUTIONAL eTRADING LAB</div>
        </div>

        <nav className="sidebar-nav">
          {NAV_ITEMS.map((item) => {
            const isActive = activeNav === item.id;
            const showAdminLiveBadge = item.id === "operations" && authUser.role === "ADMIN";
            const badge = showAdminLiveBadge ? "ADMIN" : item.id === "operations" ? "PLAN" : item.badge;
            return (
              <button
                key={item.id}
                type="button"
                className={`nav-item${isActive ? " nav-item-active" : ""}`}
                aria-current={isActive ? "page" : undefined}
                onClick={() => setActiveNav(item.id)}
              >
                <span className="nav-label">{item.label}</span>
                {badge && (
                  <span className={`nav-badge${showAdminLiveBadge ? " nav-badge-live" : ""}`}>
                    {badge}
                  </span>
                )}
              </button>
            );
          })}
        </nav>

        <div className="sidebar-footer">
          <div className="sidebar-meta mono">
            <span
              className={`status-dot ${connected ? "dot-ok" : "dot-danger"}`}
              aria-hidden="true"
            />
            <span>{connected ? "VENUE ONLINE" : "VENUE OFFLINE"}</span>
          </div>
          <div className="sidebar-disclaimer">
            Educational Simulator · Synthetic Data Only
          </div>
        </div>
      </aside>

      <div className="shell-main">
        <header className="command-bar">
          <label className="instrument-picker">
            <span className="stat-label">Instrument</span>
            <select
              className="instrument-select mono"
              aria-label="Select instrument"
              value={selectedSymbol}
              onChange={(e) => {
                setSelectedSymbol(e.target.value);
                setActiveNav("desk");
              }}
              disabled={instruments.length === 0}
            >
              {instruments.length === 0 ? (
                <option value="">Unavailable</option>
              ) : (
                instruments.map((inst) => (
                  <option key={inst.symbol} value={inst.symbol}>
                    {inst.symbol} — {inst.name}
                  </option>
                ))
              )}
            </select>
          </label>

          <div className="status-group">
            <span
              className={`status-pill mono ${connected ? "pill-ok" : "pill-danger"}`}
              role="status"
              aria-live="polite"
            >
              <span className={`status-dot ${connected ? "dot-ok" : "dot-danger"}`} aria-hidden="true" />
              {connected ? "CONNECTED" : "OFFLINE"}
            </span>

            <span
              className={`status-pill mono ${selectedInstrument?.status === "ACTIVE" ? "pill-ok" : "pill-warn"}`}
              title="Market session status"
            >
              SESSION: {sessionLabel}
            </span>

            <span className="status-pill mono user-pill" aria-label="Signed in user">
              {authUser.username} · {authUser.role}
              {authUser.traderId ? ` · ${authUser.traderId}` : ""}
            </span>

            <button type="button" className="btn-ghost btn-xs" onClick={() => void handleLogout()}>
              Logout
            </button>
          </div>
        </header>

        <main className="workspace">
          {instrumentsError && (
            <div className="alert alert-error banner" role="alert">
              <strong>Backend API unavailable:</strong> {instrumentsError}.{" "}
              <button type="button" className="btn-link" onClick={() => void loadInstruments()}>
                retry
              </button>
              .
            </div>
          )}

          {activeNav === "desk" && (
            <>
              {selectedInstrument && (
                <>
                  <MarketStatsStrip instrument={selectedInstrument} book={book} trades={trades} />

                  <div className="desk-grid">
                    <div className="desk-col-left">
                      <MarketWatchPanel
                        instruments={instruments}
                        selectedSymbol={selectedSymbol}
                        marketData={watchMap}
                        onSelectSymbol={setSelectedSymbol}
                      />
                      {authUser.role === "TRADER" ? (
                        <OrderEntryForm
                          instrument={selectedInstrument}
                          traderId={traderId}
                          onOrderAccepted={handleOrderMutated}
                        />
                      ) : (
                        <section className="panel" aria-label="Order entry permissions">
                          <div className="panel-header">
                            <h2>Order Entry</h2>
                            <span className="badge badge-warn">{authUser.role}</span>
                          </div>
                          <p className="empty-state">
                            {authUser.role === "ADMIN"
                              ? "ADMIN accounts are separated from trading. Open Operations to manage users."
                              : "VIEWER accounts have read-only market data access."}
                          </p>
                        </section>
                      )}
                    </div>

                    <OrderBookLadder
                      book={book}
                      depth={depth}
                      onDepthChange={setDepth}
                      loading={bookInitialLoading}
                      error={bookError}
                    />

                    <TradeTape
                      trades={trades}
                      tickScale={selectedInstrument.tickScale}
                      nextCursor={nextCursor}
                      loading={tradesLoadingMore}
                      error={tradesError}
                      onLoadMore={() => void handleLoadMoreTrades()}
                    />
                  </div>

                  {authUser.role === "TRADER" && (
                    <OrdersPanel
                      traderId={traderId}
                      tickScaleBySymbol={tickScaleBySymbol}
                      orders={visibleOrders}
                      viewFilter={orderViewFilter}
                      onViewFilterChange={setOrderViewFilter}
                      loading={ordersLoading}
                      error={ordersError}
                      nextCursor={ordersCursor}
                      onRefresh={() => void loadOrders(traderId, orderViewFilter)}
                      onLoadMore={() => void handleLoadMoreOrders()}
                      onOrderUpdated={updateOrderInPlace}
                      onOrderMutated={handleOrderMutated}
                    />
                  )}
                </>
              )}

              {!selectedInstrument && !instrumentsError && (
                <p className="empty-state mono">Loading instrument catalog from /v1/instruments…</p>
              )}
            </>
          )}

          {activeNav === "orders" && (
            authUser.role === "TRADER" ? (
              <OrdersPanel
                title="Orders & Execution Audit"
                traderId={traderId}
                tickScaleBySymbol={tickScaleBySymbol}
                orders={visibleOrders}
                viewFilter={orderViewFilter}
                onViewFilterChange={setOrderViewFilter}
                loading={ordersLoading}
                error={ordersError}
                nextCursor={ordersCursor}
                onRefresh={() => void loadOrders(traderId, orderViewFilter)}
                onLoadMore={() => void handleLoadMoreOrders()}
                onOrderUpdated={updateOrderInPlace}
                onOrderMutated={handleOrderMutated}
              />
            ) : (
              <section className="panel">
                <div className="panel-header">
                  <h2>Orders</h2>
                  <span className="badge badge-warn">{authUser.role}</span>
                </div>
                <p className="empty-state">
                  Private order blotter access is restricted to TRADER accounts.
                </p>
              </section>
            )
          )}

          {activeNav === "analytics" && (
            <ModulePlaceholder
              title="Execution Analytics"
              phase="M10 · Planned"
              summary="Post-trade transaction cost analysis (TCA) derived strictly from persisted executions and order lifecycle timestamps."
              plannedCapabilities={[
                "Realised VWAP and arrival-price slippage in integer ticks",
                "Fill ratio, passive vs aggressive liquidity mix, and queue-time statistics",
                "Per-instrument execution quality breakdown",
              ]}
            />
          )}

          {activeNav === "risk" && (
            <ModulePlaceholder
              title="Pre-Trade Risk & Limits"
              phase="M9 · Planned"
              summary="Synchronous pre-trade risk controls executed before an order enters the single-writer matching engine."
              plannedCapabilities={[
                "Per-trader max order quantity, notional cap, and price-collar checks",
                "Open-order exposure and intraday net position ledger",
                "Trader and instrument-level kill switches",
              ]}
            />
          )}

          {activeNav === "compliance" && (
            <ModulePlaceholder
              title="Market Surveillance & Compliance"
              phase="M11 · Planned"
              summary="Automated trade surveillance and reconstructable audit trails over append-only order_events and executions."
              plannedCapabilities={[
                "Self-trade prevention (STP) telemetry and wash-trade pattern detection",
                "Spoofing and excessive cancel-to-fill ratio alerts",
                "Immutable compliance case review and evidence export",
              ]}
            />
          )}

          {activeNav === "operations" && (
            <div className="ops-stack">
              {authUser.role === "ADMIN" && <AdminUsersPanel currentUserId={authUser.userId} />}
              <ModulePlaceholder
                title="Market Operations & Incidents"
                phase="M10 · Planned"
                summary="Operational controls for trading sessions, instrument halts, auction schedules, and recovery incidents."
                plannedCapabilities={[
                  "Scheduled trading sessions (pre-open, continuous, closing auction, halted)",
                  "Instrument halt/resume workflow with audit history",
                  "Partition lag, queue depth, and recovery incident feed",
                ]}
              />
            </div>
          )}
        </main>
      </div>
    </div>
  );
}
