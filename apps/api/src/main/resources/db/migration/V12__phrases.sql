-- Decks of saved phrases (ADR 0026). A note holds the content, a card is one side to remember with its own schedule.
create table deck (
    id uuid primary key,
    learner uuid not null,
    parent_id uuid references deck(id) on delete cascade,
    name text not null,
    new_per_day integer not null default 20,
    reviews_per_day integer not null default 200,
    created_at timestamptz not null default now()
);
create index deck_learner on deck(learner);
create index deck_parent on deck(parent_id);

create table note (
    id uuid primary key default gen_random_uuid(),
    learner uuid not null,
    kind text not null,
    content jsonb not null,
    tags text[] not null default '{}',
    language text,
    prompt_version text,
    model text,
    -- The request that generated the note and the place of the phrase in it.
    batch uuid,
    position integer not null default 0,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    unique (learner, batch, position)
);
create index note_learner on note(learner, created_at);

-- Finished requests for cards, also those in which every phrase was refused, so that none is paid twice.
create table phrase_request (
    deck_id uuid not null references deck(id) on delete cascade,
    id uuid not null,
    primary key (deck_id, id)
);
create index phrase_request_id on phrase_request(id);

create table card (
    id uuid primary key default gen_random_uuid(),
    note_id uuid not null references note(id) on delete cascade,
    deck_id uuid not null references deck(id) on delete cascade,
    ordinal integer not null default 0,
    state text not null default 'new' check (state in ('new', 'learning', 'review', 'relearning')),
    step integer,
    stability double precision,
    difficulty double precision,
    due timestamptz,
    last_review timestamptz,
    reps integer not null default 0,
    lapses integer not null default 0,
    suspended boolean not null default false,
    unique (note_id, ordinal)
);
create index card_deck on card(deck_id, state, due);

-- The complete history: the schedule can be recalculated from it and exported.
create table card_review (
    id uuid primary key,
    card_id uuid not null references card(id) on delete cascade,
    rating smallint not null check (rating between 1 and 4),
    state text not null,
    elapsed_days integer,
    stability double precision not null,
    difficulty double precision not null,
    due timestamptz not null,
    duration_ms integer,
    reviewed_at timestamptz not null
);
create index card_review_card on card_review(card_id, reviewed_at);

create table note_audio (
    note_id uuid not null references note(id) on delete cascade,
    hash text not null,
    body bytea not null,
    created_at timestamptz not null default now(),
    primary key (note_id, hash)
);
create table speech_usage (
    month date primary key,
    characters bigint not null
);
