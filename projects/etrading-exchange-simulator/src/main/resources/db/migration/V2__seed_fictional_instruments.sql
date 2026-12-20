-- V2: Seed fictional instruments for educational simulation ONLY (no real securities).
-- Source of truth: docs/DOMAIN_MODEL.md

INSERT INTO instruments (
    symbol, name, tick_scale, tick_size_ticks, lot_size,
    min_price_ticks, max_price_ticks, min_quantity, max_quantity, status
) VALUES
    ('ACME', 'Acme Robotics Sim Corp', 2, 1, 1,  100,  1000000, 1,  100000,  'ACTIVE'),
    ('NOVA', 'Nova Grid Energy Sim',   2, 5, 1,  500,   500000, 1,  100000,  'ACTIVE'),
    ('KITE', 'Kite Transit Sim Ltd',   3, 1, 10, 1000, 5000000, 10, 1000000, 'ACTIVE');
