-- Places in delivery slots kept for customers who are paying online (one per customer)
create table slot_holds (
    username varchar(255) not null,
    store_id int not null,
    slot_start datetime(6) not null,
    expires_at datetime(6) not null,
    primary key (username),
    key ix_slot_holds_store (store_id, slot_start)
) engine=InnoDB default charset=utf8mb4;

-- One row per store, locked while the places of its slots are counted and given out
create table slot_locks (
    store_id int not null,
    primary key (store_id)
) engine=InnoDB default charset=utf8mb4;

create index ix_order_details_store_slot on order_details (store_id, delivery_slot_start);
