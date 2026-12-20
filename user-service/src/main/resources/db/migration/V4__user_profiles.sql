-- Per-user profile and preference fields across all roles (Customer, Rider, Store Owner/Staff, Super Admin).
create table user_profiles (
    id bigint not null auto_increment,
    cust_id bigint not null,
    bio varchar(500),
    avatar_url varchar(500),
    preferred_language varchar(20),
    date_of_birth varchar(20),
    gender varchar(20),
    email_notifications bit(1) not null default b'1',
    sms_notifications bit(1) not null default b'1',

    -- Customer preferences / choices / likes
    dietary_preference varchar(40),
    favorite_categories varchar(500),
    preferred_payment varchar(30),
    preferred_delivery_slot varchar(40),
    household_size varchar(20),
    shopping_notes varchar(500),

    -- Rider fields
    vehicle_type varchar(40),
    vehicle_number varchar(40),
    license_number varchar(60),
    service_area varchar(120),
    emergency_contact varchar(40),
    availability_status varchar(30),

    -- Store owner / staff fields
    job_title varchar(80),
    work_shift varchar(40),
    business_phone varchar(30),

    -- Super admin fields
    department varchar(80),
    support_handle varchar(80),

    updated_at datetime(6) not null,
    primary key (id),
    unique key uq_user_profiles_cust (cust_id)
) engine=InnoDB default charset=utf8mb4;
