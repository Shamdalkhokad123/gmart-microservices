-- Map and live tracking: store and delivery points at the time of the order, and the
-- assigned rider's last reported position (only while the order is out for delivery).
alter table order_details add column store_lat double;
alter table order_details add column store_lng double;
alter table order_details add column delivery_lat double;
alter table order_details add column delivery_lng double;
alter table order_details add column rider_username varchar(255);
alter table order_details add column rider_lat double;
alter table order_details add column rider_lng double;
alter table order_details add column rider_location_at datetime(6);
create index ix_orders_rider on order_details (rider_username, status);
