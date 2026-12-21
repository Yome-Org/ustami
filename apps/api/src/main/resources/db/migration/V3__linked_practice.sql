alter table attempt add column parent_id uuid references attempt(id);
alter table attempt add column skill text;
