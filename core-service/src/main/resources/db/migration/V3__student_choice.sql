-- Students may first look for a supervisor themselves. Whoever has none at the deadline is placed
-- in a team automatically.
alter table allocation_round
    add column academic_year      text,
    add column semester           text,
    add column selection_deadline timestamptz,
    drop constraint allocation_round_status_check,
    add constraint allocation_round_status_check
        check (status in ('DRAFT', 'SELECTING', 'GROUPED', 'MATCHED', 'ACTIVE', 'CLOSED')),
    add constraint selection_has_a_deadline
        check (status <> 'SELECTING' or selection_deadline is not null);

create table project_idea (
    id          bigint generated always as identity primary key,
    round_id    bigint not null,
    student_id  bigint not null,
    title       text   not null,
    description text   not null,
    foreign key (round_id, student_id) references round_student (round_id, student_id) on delete cascade,
    unique (round_id, student_id)
);

create table supervision_request (
    id         bigint generated always as identity primary key,
    round_id   bigint not null references allocation_round (id) on delete cascade,
    student_id bigint not null references student (id),
    faculty_id bigint not null references faculty (id),
    status     text   not null
        check (status in ('PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN', 'EXPIRED')),
    reason     text,
    created_at timestamptz not null,
    decided_at timestamptz,
    foreign key (round_id, student_id) references round_student (round_id, student_id) on delete cascade
);
create index on supervision_request (faculty_id, status);
-- A student asks one supervisor at a time.
create unique index one_open_request_per_student
    on supervision_request (round_id, student_id) where status in ('PENDING', 'APPROVED');

-- A project that a student arranged with a supervisor, as opposed to a team made by the system.
alter table team add column self_chosen boolean not null default false;
-- The idea a student had when the teams were formed. Without one, their interests are used.
alter table team_member add column idea text;

alter table supervision
    drop constraint supervision_source_check,
    add constraint supervision_source_check check (source in ('MATCHED', 'MANUAL', 'REQUESTED'));

alter table faculty
    add column orcid     text,
    add column scopus_id text;

create table report_file (
    report_id bigint primary key references report (id) on delete cascade,
    name      text  not null,
    content   bytea not null
);
