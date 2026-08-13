-- Booking, releasing and listing a reservation's seats all filter on held_by,
-- which is otherwise unindexed and scans the whole seat table on every checkout.
CREATE INDEX seat_held_by_idx ON seat (held_by);
