-- Items the store took off or replaced while packing. The order itself already shows the result.
create table order_item_changes (
    id bigint not null auto_increment,
    order_id int not null,
    request_id varchar(64) not null,
    product_id int,
    product_name varchar(255),
    unit varchar(255),
    quantity int not null,
    new_product_name varchar(255),
    new_unit varchar(255),
    new_quantity int,
    amount decimal(10,2) not null,
    refund_id bigint,
    changed_by varchar(120) not null,
    created_at datetime(6) not null,
    primary key (id),
    unique key uq_order_item_changes_request (request_id),
    key ix_order_item_changes_order (order_id)
) engine=InnoDB default charset=utf8mb4;

alter table order_details add column items_changed_at datetime(6) null;

-- DELIVERED: items refunded after delivery. PACKING: the difference after a change while packing.
-- CANCELLED: the rest of a changed order that was cancelled.
alter table order_refunds add column kind varchar(10) not null default 'DELIVERED';
