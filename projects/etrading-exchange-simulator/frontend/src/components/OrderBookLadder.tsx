import { formatTicks } from "../lib/price.ts";
import type { BookLevelDto, OrderBookResponseDto } from "../types/api.ts";

interface OrderBookLadderProps {
  readonly book: OrderBookResponseDto | null;
  readonly depth: number;
  readonly onDepthChange: (depth: number) => void;
  readonly loading: boolean;
  readonly error: string | null;
}

function LevelRows({
  levels,
  tickScale,
  maxQty,
  sideClass,
}: {
  readonly levels: readonly BookLevelDto[];
  readonly tickScale: number;
  readonly maxQty: number;
  readonly sideClass: "bid" | "ask";
}) {
  if (levels.length === 0) {
    return (
      <tr>
        <td colSpan={3} className="empty-cell">
          No resting {sideClass}s
        </td>
      </tr>
    );
  }
  return (
    <>
      {levels.map((level) => {
        const pct = maxQty > 0 ? Math.max(4, Math.round((level.totalQty / maxQty) * 100)) : 0;
        return (
          <tr key={`${sideClass}-${level.priceTicks}`} className="book-row">
            <td className={`mono ${sideClass}-text`}>{formatTicks(level.priceTicks, tickScale)}</td>
            <td className="mono num-right depth-cell">
              <span className={`depth-bar depth-${sideClass}`} style={{ width: `${pct}%` }} aria-hidden="true" />
              <span className="depth-text">{level.totalQty.toLocaleString()}</span>
            </td>
            <td className="mono num-right">{level.orderCount}</td>
          </tr>
        );
      })}
    </>
  );
}

export function OrderBookLadder({ book, depth, onDepthChange, loading, error }: OrderBookLadderProps) {
  const maxQty = book
    ? Math.max(1, ...book.bids.map((b) => b.totalQty), ...book.asks.map((a) => a.totalQty))
    : 1;

  // Display asks high-to-low above spread so best ask sits right next to best bid.
  const asksDisplay = book ? [...book.asks].reverse() : [];

  return (
    <section className="panel" aria-labelledby="order-book-heading">
      <div className="panel-header">
        <h2 id="order-book-heading">Order Book</h2>
        <label className="depth-select">
          <span>Depth</span>
          <select value={depth} onChange={(e) => onDepthChange(Number(e.target.value))}>
            <option value={5}>5</option>
            <option value={10}>10</option>
            <option value={20}>20</option>
            <option value={50}>50</option>
          </select>
        </label>
      </div>

      {error && (
        <div className="alert alert-error" role="alert">
          {error}
        </div>
      )}

      {!book && loading && <p className="empty-state">Loading order book snapshot…</p>}

      {book && (
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">Price</th>
                <th scope="col" className="num-right">Qty</th>
                <th scope="col" className="num-right">Orders</th>
              </tr>
            </thead>
            <tbody>
              <LevelRows levels={asksDisplay} tickScale={book.tickScale} maxQty={maxQty} sideClass="ask" />
              <tr className="spread-row">
                <td colSpan={3} className="mono">
                  Spread: {formatTicks(book.spreadTicks, book.tickScale)} · Seq #{book.asOfEngineSeq}
                </td>
              </tr>
              <LevelRows levels={book.bids} tickScale={book.tickScale} maxQty={maxQty} sideClass="bid" />
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
