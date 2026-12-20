alter table order_details add column delivery_failed_reason varchar(200) null;
alter table order_details add column delivery_failed_at timestamp null;
