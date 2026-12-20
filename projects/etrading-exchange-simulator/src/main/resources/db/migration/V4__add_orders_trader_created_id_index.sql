-- V4: Align trader order-list index with keyset cursor pagination (created_at DESC, order_id DESC)
-- Supports GET /v1/orders (GAP-04) without OFFSET or sort-tie scan overhead.
CREATE INDEX idx_orders_trader_created_id
    ON orders (trader_id, created_at DESC, order_id DESC);
