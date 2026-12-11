create table user_credentials (
    user_id uuid primary key references users (id) on delete cascade,
    username citext not null unique,
    password_hash text not null,
    created_at timestamptz not null default now(),
    constraint username_format
    check (username ~ '^[a-zA-Z0-9_][a-zA-Z0-9_.-]{2,31}$')
);
