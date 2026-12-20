-- Optional per-store delivery radius (in km). Null = no radius restriction.
alter table stores add column delivery_radius_km double;
