create table site_settings (
    id int not null primary key,
    config_json text not null,
    updated_at timestamp null,
    updated_by varchar(100) null
);
