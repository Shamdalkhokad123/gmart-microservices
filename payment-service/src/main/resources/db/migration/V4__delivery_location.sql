-- Delivery pin chosen at checkout, passed on to the order once paid.
alter table payment_transactions add column delivery_lat double;
alter table payment_transactions add column delivery_lng double;
