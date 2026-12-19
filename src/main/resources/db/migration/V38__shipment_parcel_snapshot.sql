-- Preserve submitted parcel details separately from the immutable checkout quote.
-- V37 was already applied before this addition; keep its original checksum unchanged.
ALTER TABLE shipments ADD COLUMN parcel_snapshot JSONB;
