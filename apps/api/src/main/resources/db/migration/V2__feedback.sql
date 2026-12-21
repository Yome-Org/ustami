alter table attempt add column feedback text;
create table feedback_call (
    id bigint generated always as identity primary key,
    attempt_id uuid not null references attempt(id),
    created_at timestamptz not null default now(),
    duration_ms bigint not null,
    success boolean not null,
    input_tokens integer,
    output_tokens integer,
    model text not null
);
