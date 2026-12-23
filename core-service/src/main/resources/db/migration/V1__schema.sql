create table student (
    id         bigint generated always as identity primary key,
    name       text not null,
    email      text not null unique,
    interests  text not null
);

create table student_skill (
    student_id bigint not null references student (id) on delete cascade,
    skill      text   not null,
    primary key (student_id, skill)
);

create table faculty (
    id         bigint generated always as identity primary key,
    name       text not null,
    email      text not null unique,
    department text not null,
    expertise  text not null,
    capacity   int  not null check (capacity >= 0)
);

create table account (
    id            bigint generated always as identity primary key,
    email         text not null unique,
    password_hash text not null,
    role          text not null check (role in ('COORDINATOR', 'FACULTY', 'STUDENT')),
    student_id    bigint unique references student (id),
    faculty_id    bigint unique references faculty (id),
    check ((role = 'STUDENT') = (student_id is not null)),
    check ((role = 'FACULTY') = (faculty_id is not null))
);

create table allocation_round (
    id           bigint generated always as identity primary key,
    name         text not null unique,
    team_size    int  not null check (team_size between 2 and 10),
    skill_weight double precision not null check (skill_weight between 0 and 2),
    status       text not null check (status in ('DRAFT', 'GROUPED', 'MATCHED', 'ACTIVE', 'CLOSED')),
    created_at   timestamptz not null
);

create table round_student (
    round_id   bigint not null references allocation_round (id) on delete cascade,
    student_id bigint not null references student (id),
    primary key (round_id, student_id)
);

create table team (
    id              bigint generated always as identity primary key,
    round_id        bigint not null references allocation_round (id) on delete cascade,
    number          int    not null,
    keywords        text   not null,
    cohesion        double precision,
    skill_diversity double precision,
    topic_title     text,
    topic_abstract  text,
    unique (round_id, number),
    unique (id, round_id)
);

-- round_id is repeated here so the database itself can guarantee one team per student per round.
create table team_member (
    id         bigint generated always as identity primary key,
    round_id   bigint not null,
    team_id    bigint not null,
    student_id bigint not null,
    foreign key (team_id, round_id) references team (id, round_id) on delete cascade,
    foreign key (round_id, student_id) references round_student (round_id, student_id),
    unique (round_id, student_id)
);
create index on team_member (team_id);
create index on team_member (student_id);

create table supervision (
    id           bigint generated always as identity primary key,
    team_id      bigint not null references team (id) on delete cascade,
    faculty_id   bigint not null references faculty (id),
    status       text   not null check (status in ('PROPOSED', 'ACCEPTED', 'DECLINED', 'REPLACED')),
    source       text   not null check (source in ('MATCHED', 'MANUAL')),
    score        double precision,
    match_rank   int,
    matched_area text,
    note         text,
    created_at   timestamptz not null
);
create index on supervision (faculty_id);
-- At most one supervisor at a time.
create unique index one_live_supervision_per_team
    on supervision (team_id) where status in ('PROPOSED', 'ACCEPTED');

create table supervision_candidate (
    supervision_id bigint not null references supervision (id) on delete cascade,
    position       int    not null,
    faculty_id     bigint not null references faculty (id),
    score          double precision not null,
    matched_area   text   not null,
    primary key (supervision_id, position)
);

create table report (
    id             bigint generated always as identity primary key,
    team_id        bigint not null references team (id) on delete cascade,
    stage          text   not null check (stage in ('PROPOSAL', 'MIDTERM', 'FINAL')),
    content        text   not null,
    submitted_at   timestamptz not null,
    review         text   not null check (review in ('PENDING', 'APPROVED', 'CHANGES_REQUESTED')),
    review_comment text,
    summary_status text   not null check (summary_status in ('PENDING', 'READY', 'FAILED')),
    summary        text,
    summary_method text,
    summary_model  text
);
create index on report (team_id, stage);

create table report_summary_sentence (
    report_id           bigint not null references report (id) on delete cascade,
    position            int    not null,
    sentence            text   not null,
    source              text   not null,
    support             double precision not null,
    unsupported_numbers text   not null,
    primary key (report_id, position)
);

create table audit_event (
    id       bigint generated always as identity primary key,
    round_id bigint not null references allocation_round (id) on delete cascade,
    at       timestamptz not null,
    actor    text not null,
    action   text not null,
    detail   text not null
);
create index on audit_event (round_id, id);
