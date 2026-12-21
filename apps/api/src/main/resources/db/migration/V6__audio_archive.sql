create table audio_asset (
    hash text primary key,
    body bytea not null
);

create table audio_alias (
    exam text not null,
    name text not null,
    hash text not null references audio_asset(hash),
    primary key (exam, name)
);
