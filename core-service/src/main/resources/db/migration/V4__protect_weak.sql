-- How to match when places are tight: the best total, or giving up some of it for the worst teams.
alter table allocation_round add column protect_weak boolean not null default false;
