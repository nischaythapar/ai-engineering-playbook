import { formatTicks } from "../lib/price.ts";
import type { TradeDto } from "../types/api.ts";

interface TradeTapeProps {
  readonly trades: readonly TradeDto[];
  readonly tickScale: number;
  readonly nextCursor: string | null;
  readonly loading: boolean;
  readonly error: string | null;
  readonly onLoadMore: () => void;
}

function formatUtcTime(iso: string): string {
  const parsed = new Date(iso);
  return Number.isNaN(parsed.getTime()) ? "—" : parsed.toISOString().slice(11, 23);
}

export function TradeTape({ trades, tickScale, nextCursor, loading, error, onLoadMore }: TradeTapeProps) {
  return (
    <section className="panel" aria-labelledby="trades-heading">
      <div className="panel-header">
        <h2 id="trades-heading">Recent Executions</h2>
        <span className="muted">{trades.length} shown</span>
      </div>

      {error && (
        <div className="alert alert-error" role="alert">
          {error}
        </div>
      )}

      {trades.length === 0 && !loading && !error && (
        <p className="empty-state">No executions recorded for this instrument yet.</p>
      )}

      {trades.length > 0 && (
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Seq</th>
                <th scope="col">Side</th>
                <th scope="col" className="num-right">Price</th>
                <th scope="col" className="num-right">Qty</th>
                <th scope="col" className="num-right">Time (UTC)</th>
              </tr>
            </thead>
            <tbody>
              {trades.map((trade) => (
                <tr key={trade.tradeId}>
                  <td className="mono">
                    {trade.engineSeq}.{trade.fillIndex}
                  </td>
                  <td className={trade.aggressorSide === "BUY" ? "bid-text" : "ask-text"}>
                    {trade.aggressorSide}
                  </td>
                  <td className="mono num-right">{formatTicks(trade.priceTicks, tickScale)}</td>
                  <td className="mono num-right">{trade.quantity.toLocaleString()}</td>
                  <td className="mono num-right muted">{formatUtcTime(trade.executedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {nextCursor && (
        <button type="button" className="btn-ghost full-width" disabled={loading} onClick={onLoadMore}>
          {loading ? "Loading…" : "Load older executions"}
        </button>
      )}
    </section>
  );
}
