create type listing_interaction_type as enum (
    'view',
    'impression',
    'search'
);

create table listing_interactions (
    id bigint generated always as identity primary key,
    user_id uuid not null references users (id),
    listing_id uuid references listings (id),
    event_type listing_interaction_type not null,
    search_text text,
    search_category category_path,
    search_kind listing_kind,
    search_min_price numeric,
    search_max_price numeric,
    created_at timestamptz not null default now(),
    check (event_type = 'search' or listing_id is not null),
    check (event_type = 'search' or search_text is null),
    check (event_type = 'search' or search_category is null),
    check (event_type = 'search' or search_kind is null),
    check (event_type = 'search' or search_min_price is null),
    check (event_type = 'search' or search_max_price is null)
);

create index listing_interactions_user_created_idx
on listing_interactions (user_id, created_at desc);

create index listing_interactions_listing_idx
on listing_interactions (listing_id, created_at desc);
