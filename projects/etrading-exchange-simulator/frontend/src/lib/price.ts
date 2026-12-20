/**
 * Exact integer tick <-> decimal string conversion using pure string/BigInt arithmetic.
 * Zero floating-point math (ADR-0002, F-03).
 */

const DECIMAL_PATTERN = /^\d+(?:\.(\d+))?$/;

export function formatTicks(ticks: number | null | undefined, tickScale: number): string {
  if (ticks === null || ticks === undefined) {
    return "—";
  }
  const negative = ticks < 0;
  const raw = Math.abs(Math.trunc(ticks)).toString();
  if (tickScale <= 0) {
    return negative ? `-${raw}` : raw;
  }
  const padded = raw.padStart(tickScale + 1, "0");
  const whole = padded.slice(0, padded.length - tickScale);
  const frac = padded.slice(padded.length - tickScale);
  return `${negative ? "-" : ""}${whole}.${frac}`;
}

/**
 * Parses a decimal display price into exact positive integer ticks within JS safe-integer range.
 * Rejects sub-tick fractional digits rather than rounding silently.
 */
export function parseDecimalToTicks(input: string, tickScale: number): number {
  const trimmed = input.trim();
  const match = DECIMAL_PATTERN.exec(trimmed);
  if (!match) {
    throw new Error("Enter a positive decimal price (digits and optional decimal point).");
  }
  const frac = match[1] ?? "";
  if (frac.length > tickScale) {
    throw new Error(`Price has more than ${tickScale} decimal place(s) for this instrument.`);
  }
  const parts = trimmed.split(".");
  const wholePart = parts[0] ?? "0";
  const fracPart = (parts[1] ?? "").padEnd(tickScale, "0");
  const big = BigInt(wholePart + fracPart);
  if (big <= 0n) {
    throw new Error("Price must be greater than zero.");
  }
  if (big > BigInt(Number.MAX_SAFE_INTEGER)) {
    throw new Error("Price exceeds JavaScript safe-integer range supported by v1 API.");
  }
  return Number(big);
}

export function parsePositiveInteger(input: string, label: string): number {
  const trimmed = input.trim();
  if (!/^\d+$/.test(trimmed)) {
    throw new Error(`${label} must be a positive whole number.`);
  }
  const big = BigInt(trimmed);
  if (big <= 0n) {
    throw new Error(`${label} must be greater than zero.`);
  }
  if (big > BigInt(Number.MAX_SAFE_INTEGER)) {
    throw new Error(`${label} exceeds JavaScript safe-integer range.`);
  }
  return Number(big);
}
