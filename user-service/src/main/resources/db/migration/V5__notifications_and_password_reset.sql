-- In-app Notification Center and hashed single-use Password Reset tokens.

create table user_notifications (
    id bigint not null auto_increment,
    recipient_username varchar(120) not null,
    type varchar(40) not null,
    title varchar(160) not null,
    message varchar(600) not null,
    link varchar(255),
    is_read bit(1) not null default b'0',
    created_at datetime(6) not null,
    primary key (id),
    key ix_user_notif_recipient (recipient_username, is_read, created_at)
) engine=InnoDB default charset=utf8mb4;

create table password_reset_tokens (
    id bigint not null auto_increment,
    username varchar(120) not null,
    email varchar(200) not null,
    token_hash varchar(64) not null,
    expires_at datetime(6) not null,
    used bit(1) not null default b'0',
    created_at datetime(6) not null,
    primary key (id),
    unique key uq_pwd_reset_hash (token_hash),
    key ix_pwd_reset_user (username, used)
) engine=InnoDB default charset=utf8mb4;
