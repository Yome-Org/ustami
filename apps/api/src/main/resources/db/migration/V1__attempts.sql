create table attempt (
    id uuid primary key,
    learner uuid not null,
    mode text not null,
    step integer not null default 0,
    deadline timestamptz,
    answers jsonb not null default '{}',
    result jsonb,
    started_at timestamptz not null default now(),
    submitted_at timestamptz,
    viewed_at timestamptz,
    practiced_at timestamptz,
    retested_at timestamptz,
    retest text
);
