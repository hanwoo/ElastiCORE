-- The change of the project's model since the last migration, for H2.
-- Written by ElastiCORE from the change of the model; yours from now on - it is never written again.

-- column ps_purchase_order.shipped_at
ALTER TABLE ps_purchase_order ADD COLUMN shipped_at TIMESTAMP;
