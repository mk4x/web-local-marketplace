create table oauth_identities (
    issuer text not null,
    subject text not null,
    user_id uuid not null references users (id),
    email_at_login email_address not null,
    created_at timestamptz not null default now(),
    last_login_at timestamptz not null default now(),
    primary key (issuer, subject),
    unique (user_id, issuer)
);

create index oauth_identities_user_idx on oauth_identities (user_id);
