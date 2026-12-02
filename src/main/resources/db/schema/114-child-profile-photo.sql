-- 아이 프로필 사진. 보호자가 아이 프로필을 만들거나 고칠 때 넣는다.
-- 기자증 같은 자격증 화면은 카메라 대신 이 사진으로 바로 발급한다. 다시 찍기는 그대로 있다.
-- 화면에서 512px 정도 JPEG로 줄여서 올리므로 작다. 그래서 스토리지 버킷 없이 Postgres에 둔다.
-- parent_child.photo_updated_at은 사진을 읽지 않고도 있는지 알려 준다. 화면 캐시를 깨는 값으로도 쓴다.
alter table public.parent_child add column if not exists photo_updated_at timestamptz;

create table if not exists public.child_photo (
    child_id uuid primary key references public.parent_child (id) on delete cascade,
    content bytea not null,
    content_type varchar(20) not null,
    updated_at timestamptz not null
);
