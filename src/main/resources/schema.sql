create table if not exists assemblies (
  id bigint generated always as identity primary key,
  name text not null,
  created_at timestamptz not null default now()
);
create unique index if not exists assemblies_name on assemblies (lower(name));

-- One row per member, with the same columns in the same order as the member sheet.
create table if not exists members (
  id uuid primary key,
  assembly_id bigint not null references assemblies(id),
  title text,
  first_name text not null,
  middle_name text,
  last_name text not null,
  gender text not null,
  date_of_birth date not null,
  place_of_birth text,
  phone text,
  email text,
  member_type text not null,
  marital_status text,
  address_line_1 text,
  gps_address text,
  hometown text,
  street_name text,
  city text,
  holy_ghost_baptism text,
  holy_spirit_baptism_date date,
  water_baptism text,
  baptism_date date,
  conversion_date date,
  joined_date date,
  baptism_place text,
  baptism_minister text,
  baptism_minister_church text,
  communicant text,
  occupation text,
  level_of_education text,
  dedicated text,
  dedication_date date,
  dedication_minister text,
  dedication_church text,
  created_at timestamptz not null default now()
);
create index if not exists members_assembly on members (assembly_id, created_at);

-- Goes up by one on every update, so a collector can't overwrite a change they haven't seen.
alter table members add column if not exists version integer not null default 1;

-- Pairs that look like duplicates but that the admin chose to keep, so they aren't reported again.
create table if not exists separate_people (
  member_a uuid not null references members(id) on delete cascade,
  member_b uuid not null references members(id) on delete cascade,
  primary key (member_a, member_b),
  check (member_a < member_b)
);
create index if not exists separate_people_b on separate_people (member_b);

-- A copy of each duplicate the admin removed, so that a mistake can be undone.
create table if not exists removed_members (
  id uuid not null,
  record jsonb not null,
  removed_at timestamptz not null default now()
);

-- Who is logged in as the admin. Spring Session reads and writes these two, so their names and columns are fixed.
create table if not exists spring_session (
  primary_id char(36) primary key,
  session_id char(36) not null,
  creation_time bigint not null,
  last_access_time bigint not null,
  max_inactive_interval int not null,
  expiry_time bigint not null,
  principal_name varchar(100)
);
create unique index if not exists spring_session_ix1 on spring_session (session_id);
create index if not exists spring_session_ix2 on spring_session (expiry_time);
create index if not exists spring_session_ix3 on spring_session (principal_name);
create table if not exists spring_session_attributes (
  session_primary_id char(36) not null references spring_session(primary_id) on delete cascade,
  attribute_name varchar(200) not null,
  attribute_bytes bytea not null,
  primary key (session_primary_id, attribute_name)
);
