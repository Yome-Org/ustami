-- The numbers of guests whose history has joined a profile. A backup from before the sign-in still has them as guests of their
-- own, so a deletion of the profile has to be repeated for them as well after a restore.
create table joined_guest (
    learner uuid not null references account(learner) on delete cascade,
    number uuid not null,
    primary key (learner, number)
);
