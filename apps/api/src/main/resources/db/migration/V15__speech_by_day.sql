-- Speech synthesis by UTC day for the admin panel. The monthly limit stays in speech_usage.
create table speech_day (
    day date primary key,
    characters bigint not null default 0,
    recordings bigint not null default 0,
    failures bigint not null default 0,
    refusals bigint not null default 0
);
