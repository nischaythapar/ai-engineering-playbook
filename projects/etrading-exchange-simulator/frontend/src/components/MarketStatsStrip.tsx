import { formatTicks } from "../lib/price.ts";
import type { InstrumentDto, OrderBookResponseDto, TradeDto } from "../types/api.ts";

interface MarketStatsStripProps {
  readonly instrument: InstrumentDto;
  readonly book: OrderBookResponseDto | null;
  readonly trades: readonly TradeDto[];
}

export function MarketStatsStrip({ instrument, book, trades }: MarketStatsStripProps) {
  const lastTrade = trades[0] ?? null;
  const loadedVolume = trades.reduce((sum, t) => sum + BigInt(t.quantity), 0n);

  return (
    <section className="instrument-overview" aria-label="Instrument overview and market statistics">
      <div className="overview-identity">
        <div className="overview-symbol-line">
          <span className="overview-symbol mono">{instrument.symbol}</span>
          <span className={`badge ${instrument.status === "ACTIVE" ? "badge-ok" : "badge-warn"}`}>
            {instrument.status}
          </span>
        </div>
        <div className="overview-meta muted mono">
          {instrument.name} · Tick 10<sup>-{instrument.tickScale}</sup> · Lot {instrument.lotSize}
        </div>
      </div>

      <div className="overview-metrics">
        <div className="metric-cell">
          <span className="stat-label">Best Bid</span>
          <span className="stat-value mono bid-text">
            {book ? formatTicks(book.bestBidTicks, instrument.tickScale) : "—"}
          </span>
        </div>
        <div className="metric-cell">
          <span className="stat-label">Best Ask</span>
          <span className="stat-value mono ask-text">
            {book ? formatTicks(book.bestAskTicks, instrument.tickScale) : "—"}
          </span>
        </div>
        <div className="metric-cell">
          <span className="stat-label">Spread</span>
          <span className="stat-value mono">
            {book ? formatTicks(book.spreadTicks, instrument.tickScale) : "—"}
          </span>
        </div>
        <div className="metric-cell">
          <span className="stat-label">Last Trade</span>
          <span className="stat-value mono">
            {lastTrade ? formatTicks(lastTrade.priceTicks, instrument.tickScale) : "—"}
          </span>
        </div>
        <div className="metric-cell">
          <span className="stat-label">Recent Vol ({trades.length})</span>
          <span className="stat-value mono">
            {trades.length > 0 ? loadedVolume.toLocaleString() : "—"}
          </span>
        </div>
        <div className="metric-cell">
          <span className="stat-label">Engine Seq</span>
          <span className="stat-value mono muted">
            {book ? `#${book.asOfEngineSeq}` : "—"}
          </span>
        </div>
      </div>
    </section>
  );
}
