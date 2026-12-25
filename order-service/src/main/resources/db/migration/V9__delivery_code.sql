-- 4-digit code the customer gives the rider to prove the order was handed over
alter table order_details add column delivery_code varchar(4) null;
alter table order_details add column delivery_code_attempts int not null default 0;
-- null: delivered before codes existed
alter table order_details add column delivered_with_code bit(1) null;
