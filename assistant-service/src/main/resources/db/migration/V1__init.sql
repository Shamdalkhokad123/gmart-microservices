-- assistant-service initial schema (MySQL 8)

create table assistant_conversations (
    id bigint not null auto_increment,
    username varchar(255) not null,
    role varchar(40) not null,
    store_id integer,
    title varchar(160) not null,
    created_at datetime(6) not null,
    updated_at datetime(6) not null,
    primary key (id)
) engine=InnoDB;
create index ix_asst_conv_user_updated on assistant_conversations (username, updated_at desc);

create table assistant_messages (
    id bigint not null auto_increment,
    conversation_id bigint not null,
    sender enum ('USER','ASSISTANT') not null,
    content text not null,
    mode varchar(30),
    provider varchar(40),
    metadata_json text,
    created_at datetime(6) not null,
    primary key (id),
    constraint fk_asst_msg_conv foreign key (conversation_id) references assistant_conversations (id) on delete cascade
) engine=InnoDB;
create index ix_asst_msg_conv on assistant_messages (conversation_id, created_at asc);

create table assistant_audit_logs (
    id bigint not null auto_increment,
    username varchar(255) not null,
    role varchar(40) not null,
    store_id integer,
    conversation_id bigint,
    intent varchar(40),
    topics varchar(255),
    tools_used varchar(500),
    provider varchar(40),
    latency_ms integer not null,
    success bit not null,
    error_message varchar(500),
    created_at datetime(6) not null,
    primary key (id)
) engine=InnoDB;
create index ix_asst_audit_user on assistant_audit_logs (username, created_at desc);
create index ix_asst_audit_created on assistant_audit_logs (created_at desc);
