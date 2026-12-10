create table conversations (
    id uuid primary key default gen_random_uuid(),
    listing_id uuid not null references listings (id),
    buyer_id uuid not null references users (id),
    seller_id uuid not null references users (id),
    created_at timestamptz not null default now(),
    buyer_last_read_at timestamptz,
    seller_last_read_at timestamptz,
    unique (listing_id, buyer_id), -- one conv per buyer per listing
    check (buyer_id <> seller_id)
);

create table messages (
    id uuid primary key default gen_random_uuid(),
    conversation_id uuid not null references conversations (id),
    sender_id uuid not null references users (id),
    body text not null check (length(body) between 1 and 2000),
    created_at timestamptz not null default now()
);
create index on messages (conversation_id, created_at desc);
