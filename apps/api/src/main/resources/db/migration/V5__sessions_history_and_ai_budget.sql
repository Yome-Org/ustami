-- Sessions: the server stores only the token hash. Earlier tokens keep working.
create table learner_session (
    token_hash text primary key,
    learner uuid not null,
    created_at timestamptz not null default now(),
    expires_at timestamptz not null,
    revoked_at timestamptz
);
insert into learner_session(token_hash, learner, created_at, expires_at)
select encode(sha256(convert_to(learner::text, 'UTF8')), 'hex'), learner, min(started_at), now() + interval '180 days'
from attempt group by learner;

-- An attempt remembers the exact edition of the task it was started with.
create table content_snapshot (
    hash text primary key,
    body jsonb not null
);
alter table attempt add column exam text not null default 'telc-b1';
alter table attempt add column content_hash text references content_snapshot(hash);
alter table attempt add column content_id text;
alter table attempt add column content_version integer;
alter table attempt add column writing_task text;
alter table attempt add column focus_skill text;
alter table attempt add column review jsonb;
create index attempt_learner on attempt(learner, started_at desc);
create index attempt_parent on attempt(parent_id);

update attempt set mode = case when parent_id is null then 'sprachbausteine' else 'drill' end where mode = 'practice';
update attempt set review = jsonb_build_object('summary', feedback, 'points', '[]'::jsonb, 'errors', '[]'::jsonb, 'focus', null)
where feedback is not null;
alter table attempt drop column feedback;

-- A repeated letter becomes an ordinary letter linked to the original one.
insert into attempt(id, learner, mode, answers, result, started_at, submitted_at, parent_id, focus_skill, writing_task)
select gen_random_uuid(), learner, 'schreiben',
       jsonb_build_object('0', jsonb_build_object('answers', '{}'::jsonb, 'writing', retest, 'overdue', false)),
       '{"sections": [], "writingSubmitted": true, "overdue": false}'::jsonb,
       retested_at, retested_at, id, skill, 'treffen-im-park'
from attempt where retest is not null;
alter table attempt drop column retest;

-- Paid call accounting: a reserve before the call, the actual cost after it.
alter table feedback_call rename to ai_call;
alter table ai_call add column learner uuid;
alter table ai_call add column day date;
alter table ai_call add column op_key text;
alter table ai_call add column status text;
alter table ai_call add column error text;
alter table ai_call add column tariff text;
alter table ai_call add column reserved_micros bigint not null default 0;
alter table ai_call add column cost_micros bigint;
update ai_call set status = case when success then 'done' else 'failed' end,
    day = (created_at at time zone 'UTC')::date, op_key = 'legacy',
    learner = (select learner from attempt where attempt.id = attempt_id);
alter table ai_call alter column day set not null;
alter table ai_call alter column op_key set not null;
alter table ai_call alter column status set not null;
alter table ai_call alter column duration_ms drop not null;
alter table ai_call drop column success;
create unique index ai_call_running on ai_call(op_key) where status = 'running';
create index ai_call_learner on ai_call(learner, day);

create table ai_budget (
    day date primary key,
    spent_micros bigint not null default 0,
    reserved_micros bigint not null default 0,
    refusals bigint not null default 0
);
create table admin_alert (
    kind text not null,
    day date not null,
    body text not null,
    created_at timestamptz not null default now(),
    attempts integer not null default 0,
    sent_at timestamptz,
    primary key (kind, day)
);
