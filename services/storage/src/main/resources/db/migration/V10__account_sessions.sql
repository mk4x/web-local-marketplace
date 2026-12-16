create table account_sessions (
    token_hash text primary key,
    user_id uuid not null references users (id) on delete cascade,
    created_at timestamptz not null default now(),
    expires_at timestamptz not null,
    revoked_at timestamptz
);

create index account_sessions_user_idx on account_sessions (user_id);
create index account_sessions_expiry_idx on account_sessions (expires_at)
where revoked_at is null;
