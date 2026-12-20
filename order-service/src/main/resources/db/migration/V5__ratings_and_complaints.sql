-- Verified post-delivery ratings (order/store, delivery/rider, and products)
-- and structured order complaints / support tickets.

create table order_ratings (
    id bigint not null auto_increment,
    order_id int not null,
    username varchar(120) not null,
    store_id int,
    store_name varchar(120),
    rider_username varchar(120),
    store_rating int not null,
    delivery_rating int,
    comment varchar(1000),
    created_at datetime(6) not null,
    primary key (id),
    unique key uq_order_ratings_order (order_id),
    key ix_order_ratings_store (store_id, created_at),
    key ix_order_ratings_rider (rider_username, created_at)
) engine=InnoDB default charset=utf8mb4;

create table product_ratings (
    id bigint not null auto_increment,
    order_id int not null,
    product_id int not null,
    product_name varchar(255),
    store_id int,
    username varchar(120) not null,
    rating int not null,
    comment varchar(1000),
    created_at datetime(6) not null,
    primary key (id),
    unique key uq_product_ratings_order_product (order_id, product_id),
    key ix_product_ratings_product (product_id, created_at),
    key ix_product_ratings_store (store_id, created_at)
) engine=InnoDB default charset=utf8mb4;

create table order_complaints (
    id bigint not null auto_increment,
    order_id int not null,
    username varchar(120) not null,
    store_id int,
    store_name varchar(120),
    category enum('MISSING_ITEM','DAMAGED','LATE_DELIVERY','WRONG_ITEM','QUALITY','PAYMENT','OTHER') not null,
    subject varchar(160) not null,
    description varchar(2000) not null,
    status enum('OPEN','IN_PROGRESS','RESOLVED') not null,
    resolution_note varchar(1000),
    handled_by varchar(120),
    created_at datetime(6) not null,
    updated_at datetime(6) not null,
    resolved_at datetime(6),
    primary key (id),
    key ix_order_complaints_order (order_id),
    key ix_order_complaints_user (username, created_at),
    key ix_order_complaints_store (store_id, status, created_at)
) engine=InnoDB default charset=utf8mb4;
