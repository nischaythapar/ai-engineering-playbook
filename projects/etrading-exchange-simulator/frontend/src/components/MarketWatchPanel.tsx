import { formatTicks } from "../lib/price.ts";
import type { InstrumentDto } from "../types/api.ts";

export interface MarketWatchEntry {
  readonly lastPriceTicks: number | null;
  readonly prevPriceTicks: number | null;
  readonly bestBidTicks: number | null;
  readonly bestAskTicks: number | null;
  readonly recentVolume: bigint | null;
}

interface MarketWatchPanelProps {
  readonly instruments: readonly InstrumentDto[];
  readonly selectedSymbol: string;
  readonly marketData: Readonly<Record<string, MarketWatchEntry | undefined>>;
  readonly onSelectSymbol: (symbol: string) => void;
}

function formatMove(entry: MarketWatchEntry | undefined, tickScale: number): {
  readonly text: string;
  readonly className: string;
} {
  if (!entry || entry.lastPriceTicks === null || entry.prevPriceTicks === null) {
    return { text: "—", className: "muted" };
  }
  const delta = entry.lastPriceTicks - entry.prevPriceTicks;
  if (delta > 0) {
    return { text: `+${formatTicks(delta, tickScale)}`, className: "bid-text" };
  }
  if (delta < 0) {
    return { text: formatTicks(delta, tickScale), className: "ask-text" };
  }
  return { text: formatTicks(0, tickScale), className: "muted" };
}

export function MarketWatchPanel({
  instruments,
  selectedSymbol,
  marketData,
  onSelectSymbol,
}: MarketWatchPanelProps) {
  return (
    <section className="panel market-watch-panel" aria-labelledby="market-watch-heading">
      <div className="panel-header">
        <h2 id="market-watch-heading">Market Watch</h2>
        <span className="muted mono">{instruments.length} SYM</span>
      </div>

      {instruments.length === 0 ? (
        <p className="empty-state">No instruments loaded.</p>
      ) : (
        <div className="table-scroll">
          <table className="data-table watch-table">
            <thead>
              <tr>
                <th scope="col">Symbol</th>
                <th scope="col" className="num-right">Last</th>
                <th scope="col" className="num-right">Chg</th>
                <th scope="col" className="num-right">Bid / Ask</th>
                <th scope="col" className="num-right">Vol</th>
              </tr>
            </thead>
            <tbody>
              {instruments.map((inst) => {
                const entry = marketData[inst.symbol];
                const isSelected = inst.symbol === selectedSymbol;
                const move = formatMove(entry, inst.tickScale);
                return (
                  <tr
                    key={inst.symbol}
                    className={`watch-row${isSelected ? " watch-row-active" : ""}`}
                    onClick={() => onSelectSymbol(inst.symbol)}
                    tabIndex={0}
                    role="button"
                    aria-pressed={isSelected}
                    onKeyDown={(e) => {
                      if (e.key === "Enter" || e.key === " ") {
                        e.preventDefault();
                        onSelectSymbol(inst.symbol);
                      }
                    }}
                  >
                    <td>
                      <div className="watch-symbol-cell">
                        <span
                          className={`status-dot ${inst.status === "ACTIVE" ? "dot-ok" : "dot-warn"}`}
                          title={inst.status}
                          aria-hidden="true"
                        />
                        <span className="mono watch-symbol">{inst.symbol}</span>
                      </div>
                    </td>
                    <td className="mono num-right">
                      {entry?.lastPriceTicks !== null && entry?.lastPriceTicks !== undefined
                        ? formatTicks(entry.lastPriceTicks, inst.tickScale)
                        : "—"}
                    </td>
                    <td className={`mono num-right ${move.className}`}>{move.text}</td>
                    <td className="mono num-right watch-bbo">
                      <span className="bid-text">
                        {entry?.bestBidTicks !== null && entry?.bestBidTicks !== undefined
                          ? formatTicks(entry.bestBidTicks, inst.tickScale)
                          : "—"}
                      </span>
                      <span className="muted"> / </span>
                      <span className="ask-text">
                        {entry?.bestAskTicks !== null && entry?.bestAskTicks !== undefined
                          ? formatTicks(entry.bestAskTicks, inst.tickScale)
                          : "—"}
                      </span>
                    </td>
                    <td className="mono num-right muted">
                      {entry?.recentVolume !== null && entry?.recentVolume !== undefined
                        ? entry.recentVolume.toLocaleString()
                        : "—"}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
