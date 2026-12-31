-- Short practice from the exercise bank. V12 belongs to a parallel branch, see ADR 0028.
alter table attempt add column practice text check (practice in ('skill', 'mixed', 'mistakes'));
alter table attempt add column level text;

-- Which exercises an attempt received and whether the first answer was right. passed stays empty until the attempt is submitted.
create table attempt_exercise (
    attempt_id uuid not null references attempt(id) on delete cascade,
    position integer not null,
    exercise text not null,
    format text not null,
    passed boolean,
    -- The learner got it wrong before. The answer then says little about the level.
    repeated boolean not null default false,
    primary key (attempt_id, position)
);

-- The level of each skill in short practice. A learner without rows has not chosen where to start.
create table skill_level (
    learner uuid not null,
    exam text not null,
    skill text not null,
    level text not null check (level in ('A1', 'A2', 'B1', 'B2', 'C1', 'C2')),
    -- The learner's own guess and not yet moved by answers.
    chosen boolean not null,
    changed_at timestamptz not null default now(),
    primary key (learner, exam, skill)
);
