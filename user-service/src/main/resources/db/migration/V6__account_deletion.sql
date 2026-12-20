alter table user_details add column is_deleted boolean not null default false;
alter table user_details add column deleted_at timestamp null;
