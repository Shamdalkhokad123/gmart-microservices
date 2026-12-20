-- Dynamic coupons and platform fee settings managed by Super Admin (/admin/coupons).

create table coupons (
    id bigint not null auto_increment,
    code varchar(40) not null,
    title varchar(120) not null,
    description varchar(300),
    type enum('FLAT','PERCENT','FREE_DELIVERY') not null,
    value decimal(10,2) not null default 0.00,
    max_discount decimal(10,2) not null default 0.00,
    min_order decimal(10,2) not null default 0.00,
    first_order_only bit(1) not null default b'0',
    active bit(1) not null default b'1',
    expires_at datetime(6),
    usage_limit int,
    used_count int not null default 0,
    created_at datetime(6) not null,
    primary key (id),
    unique key uq_coupons_code (code)
) engine=InnoDB default charset=utf8mb4;

create table pricing_settings (
    id int not null,
    free_delivery_threshold decimal(10,2) not null,
    delivery_fee decimal(10,2) not null,
    handling_fee decimal(10,2) not null,
    updated_at datetime(6) not null,
    updated_by varchar(120),
    primary key (id)
) engine=InnoDB default charset=utf8mb4;

-- Seed default fee settings (matching previous hardcoded constants)
insert into pricing_settings (id, free_delivery_threshold, delivery_fee, handling_fee, updated_at, updated_by)
values (1, 199.00, 30.00, 5.00, current_timestamp(6), 'system');

-- Seed existing 4 default coupons
insert into coupons (code, title, description, type, value, max_discount, min_order, first_order_only, active, used_count, created_at) values
('WELCOME100', '₹100 off your first order', 'On orders above ₹399. New customers only.', 'FLAT', 100.00, 100.00, 399.00, b'1', b'1', 0, current_timestamp(6)),
('GMART50', 'Flat ₹50 off', 'On orders above ₹299.', 'FLAT', 50.00, 50.00, 299.00, b'0', b'1', 0, current_timestamp(6)),
('SAVE20', '20% off up to ₹120', 'On orders above ₹499.', 'PERCENT', 20.00, 120.00, 499.00, b'0', b'1', 0, current_timestamp(6)),
('FREEDEL', 'Free delivery', 'No minimum order value.', 'FREE_DELIVERY', 0.00, 0.00, 0.00, b'0', b'1', 0, current_timestamp(6));
