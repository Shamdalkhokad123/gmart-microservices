-- Most orders the store delivers in one 2-hour slot. Null = no limit.
alter table stores add column slot_order_limit int null;
