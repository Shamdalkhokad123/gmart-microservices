-- Optional daily operating hours (24-hour HH:mm, IST) for automatic open/closed display.
alter table stores add column opening_time varchar(5);
alter table stores add column closing_time varchar(5);
