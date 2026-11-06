-- Map pin for delivery addresses (WGS84 degrees). Optional: older addresses have none.
alter table addresses add column latitude double;
alter table addresses add column longitude double;
