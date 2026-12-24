-- A learner can delete attempts. Linked attempts and paid call records stay and lose the link.
alter table attempt drop constraint attempt_parent_id_fkey,
    add constraint attempt_parent_id_fkey foreign key (parent_id) references attempt(id) on delete set null;

alter table ai_call alter column attempt_id drop not null;
alter table ai_call drop constraint feedback_call_attempt_id_fkey,
    add constraint ai_call_attempt_id_fkey foreign key (attempt_id) references attempt(id) on delete set null;
