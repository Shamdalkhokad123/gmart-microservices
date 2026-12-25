-- Refunds of single items after delivery. A row is saved as PENDING before any money moves.
create table order_refunds (
    id bigint not null auto_increment,
    order_id int not null,
    store_id int,
    complaint_id bigint,
    request_id varchar(64) not null,
    refund_key varchar(64) not null,
    method varchar(10) not null,
    status varchar(10) not null,
    amount decimal(10,2) not null,
    store_reversal decimal(10,2) not null,
    reversal_pending bit(1) not null,
    reason varchar(300),
    refunded_by varchar(120) not null,
    razorpay_refund_id varchar(64),
    attempts int not null,
    next_attempt_at datetime(6),
    last_error varchar(500),
    created_at datetime(6) not null,
    completed_at datetime(6),
    primary key (id),
    unique key uq_order_refunds_request (request_id),
    key ix_order_refunds_order (order_id),
    key ix_order_refunds_due (next_attempt_at)
) engine=InnoDB default charset=utf8mb4;

create table order_refund_items (
    id bigint not null auto_increment,
    refund_id bigint not null,
    cart_item_id int not null,
    product_name varchar(255),
    unit varchar(255),
    quantity int not null,
    price decimal(10,2) not null,
    amount decimal(10,2) not null,
    primary key (id),
    constraint fk_order_refund_items_refund foreign key (refund_id) references order_refunds (id)
) engine=InnoDB default charset=utf8mb4;

-- Totals of completed refunds, for bills and earnings
alter table order_details add column refunded_amount decimal(10,2) null;
alter table order_details add column refund_reversed_amount decimal(10,2) null;
