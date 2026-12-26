-- Browsers and phones that get alerts while GMart is closed (Web Push).
create table push_subscriptions (
    id bigint not null auto_increment,
    username varchar(120) not null,
    endpoint varchar(1000) not null,
    endpoint_hash varchar(64) not null,
    p256dh varchar(120) not null,
    auth_secret varchar(40) not null,
    created_at datetime(6) not null,
    primary key (id),
    unique key uq_push_endpoint (endpoint_hash),
    key ix_push_user (username)
) engine=InnoDB default charset=utf8mb4;
