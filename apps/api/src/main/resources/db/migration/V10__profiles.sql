-- A profile gives the history of a learner an email address to sign in with. Guests have no row here.
create table account (
    learner uuid primary key,
    email text not null unique,
    created_at timestamptz not null default now()
);
create index learner_session_learner on learner_session(learner);

-- Email accounting for the daily limit. It contains neither the address nor the code.
create table mail_delivery (
    id bigint generated always as identity primary key,
    template text not null,
    language text not null,
    day date not null,
    status text not null,
    error text,
    created_at timestamptz not null default now()
);
create index mail_delivery_day on mail_delivery(day);
