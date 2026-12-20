-- Phase 2: AI Action Agent pending actions & confirmation tracking (MySQL 8)

create table assistant_pending_actions (
    id bigint not null auto_increment,
    action_token varchar(64) not null,
    username varchar(255) not null,
    role varchar(40) not null,
    store_id integer,
    conversation_id bigint,
    action_type varchar(40) not null,
    title varchar(160) not null,
    summary varchar(500) not null,
    target_label varchar(160),
    payload_json text not null,
    status enum ('PENDING','EXECUTED','CANCELLED','FAILED','EXPIRED') not null,
    tone enum ('PRIMARY','WARNING','DANGER') not null,
    result_message varchar(500),
    expires_at datetime(6) not null,
    created_at datetime(6) not null,
    executed_at datetime(6),
    primary key (id),
    constraint ux_asst_action_token unique (action_token)
) engine=InnoDB;
create index ix_asst_action_user_status on assistant_pending_actions (username, status);
