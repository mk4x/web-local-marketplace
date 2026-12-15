create table conversations (
    id uuid primary key default gen_random_uuid(),
    listing_id uuid not null,
    buyer_id uuid not null,
    seller_id uuid not null,
    created_at timestamptz not null default now(),
    buyer_last_read_at timestamptz,
    seller_last_read_at timestamptz,
    unique (listing_id, buyer_id),
    check (buyer_id <> seller_id)
);

create table messages (
    id uuid primary key default gen_random_uuid(),
    conversation_id uuid not null references conversations (id) on delete cascade,
    sender_id uuid not null,
    body text not null check (length(body) between 1 and 2000),
    created_at timestamptz not null default now()
);

create index messages_conversation_created_idx
on messages (conversation_id, created_at desc, id desc);
