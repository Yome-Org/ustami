-- Names one profile for a request to delete it. A later profile with the same address gets another number, so a repeated
-- deletion cannot reach it. Unlike the learner it never was a key to the history and may appear in an email.
alter table account add column id uuid not null default gen_random_uuid() unique;
