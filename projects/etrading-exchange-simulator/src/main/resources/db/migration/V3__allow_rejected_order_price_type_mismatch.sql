-- V3: Allow REJECTED orders to persist mismatched price_ticks / order_type (resolves GAP-07).
-- Never edits V1__initial_schema.sql (Flyway immutability rule).
-- Accepted orders (status <> 'REJECTED') continue to enforce strict price_ticks rules.

ALTER TABLE orders DROP CONSTRAINT ck_orders_price_by_type;

ALTER TABLE orders ADD CONSTRAINT ck_orders_price_by_type CHECK (
    status = 'REJECTED' OR
    (order_type = 'LIMIT'  AND price_ticks IS NOT NULL AND price_ticks > 0) OR
    (order_type = 'MARKET' AND price_ticks IS NULL)
);
