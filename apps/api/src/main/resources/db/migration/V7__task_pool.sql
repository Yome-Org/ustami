-- Which tasks an attempt received. These rows tell the server what the learner has seen, in mocks and in practice together.
create table attempt_task (
    attempt_id uuid not null references attempt(id) on delete cascade,
    block integer not null,
    type text not null,
    task text not null,
    version integer,
    repeated boolean not null default false,
    assigned_at timestamptz not null default now(),
    opened_at timestamptz,
    primary key (attempt_id, type)
);

insert into attempt_task(attempt_id, block, type, task, version, assigned_at, opened_at)
select id, case mode when 'mock' then 2 else 0 end, 'writing', writing_task, case mode when 'mock' then null else content_version end, started_at,
    case when mode <> 'mock' or step >= 2 then started_at end
from attempt where writing_task is not null;

insert into attempt_task(attempt_id, block, type, task, version, assigned_at, opened_at)
select id, 0, 'drill', content_id, content_version, started_at, started_at from attempt where mode = 'drill' and content_id is not null;

alter table attempt drop column content_id, drop column content_version, drop column writing_task;
