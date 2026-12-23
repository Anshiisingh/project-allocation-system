create table evaluation (
    id           bigint generated always as identity primary key,
    team_id      bigint not null references team (id) on delete cascade,
    faculty_id   bigint not null references faculty (id),
    score        double precision not null,
    matched_area text   not null,
    mark         int check (mark between 0 and 100),
    comment      text,
    unique (team_id, faculty_id)
);
create index on evaluation (faculty_id);
