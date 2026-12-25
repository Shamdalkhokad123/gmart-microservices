-- 2-hour delivery slot the customer chose at checkout (null: as soon as possible)
alter table order_details add column delivery_slot_start datetime(6) null;
alter table order_details add column delivery_slot_end datetime(6) null;
