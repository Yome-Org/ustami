-- Import and export of Anki decks (ADR 0026). An import owns the media of its notes and disappears with the last of them.
create table deck_import (
    id uuid primary key,
    learner uuid not null,
    created_at timestamptz not null default now()
);
create index deck_import_learner on deck_import(learner);

-- Fields, templates and styles of imported notes in the JSON of the older Anki format, so that an export returns them unchanged.
create table note_type (
    id uuid primary key,
    learner uuid not null,
    hash text not null,
    source jsonb not null
);
create index note_type_learner on note_type(learner, hash);

alter table note add column type_id uuid references note_type(id);
alter table note add column import_id uuid references deck_import(id);
-- The identity of a note in Anki. A second import of the same deck finds the notes that are already here.
alter table note add column guid text;
alter table note add column source_id bigint;
create index note_import on note(import_id) where import_id is not null;
create index note_type_used on note(type_id) where type_id is not null;

-- The ease of the older Anki algorithm. FSRS does not use it, an export returns it.
alter table card add column factor integer;
alter table card_review add column factor integer;

create table note_media (
    import_id uuid not null references deck_import(id) on delete cascade,
    name text not null,
    body bytea not null,
    primary key (import_id, name)
);
