-- Delivery slot chosen at checkout, passed on to the order once paid (null: as soon as possible)
alter table payment_transactions add column delivery_slot_start datetime(6) null;
