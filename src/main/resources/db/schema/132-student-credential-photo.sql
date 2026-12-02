-- One private credential photo per roster student, independent of guardian signup.
create table if not exists tutor_student_photo (
    student_id uuid primary key references tutor_student(id) on delete cascade,
    content bytea not null,
    content_type varchar(20) not null,
    updated_at timestamptz not null
);

-- Soft deletion must remove the image too, including deletion through organization flows.
create or replace function erase_removed_student_photo() returns trigger language plpgsql as $$
begin
    if new.deleted_at is not null then
        delete from tutor_student_photo where student_id = new.id;
    end if;
    return new;
end;
$$;
drop trigger if exists erase_removed_student_photo on tutor_student;
create trigger erase_removed_student_photo after update of deleted_at on tutor_student
    for each row execute function erase_removed_student_photo();
