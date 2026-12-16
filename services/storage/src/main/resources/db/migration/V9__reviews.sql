create table conversation_reviews (
    conversation_id uuid not null references conversations(id),
    reviewer_id     uuid not null references users(id),
    thumbs_up       boolean not null,
    created_at      timestamptz not null default now(),
    primary key (conversation_id, reviewer_id)
);