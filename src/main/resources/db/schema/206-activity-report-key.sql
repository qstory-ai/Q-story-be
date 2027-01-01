-- 206: 독후활동 리포트 알림 메일을 체험 한 번에 한 통만 보낸다.
-- 예전에는 꼬마 기자단 기사만 PDF를 붙여 보냈고, 기사(work_id)마다 한 통이었다.
-- 이제 꼬마 기자단·동화작가·로봇 만들기 어느 활동을 마쳐도 같은 "리포트가 도착했어요" 메일을 보낸다.
-- 한 번 읽고 활동을 두 개 해도 한 통만 가도록, 같은 체험을 가리키는 키(report_key)를 두고 유일하게 막는다.
--   독서 회차가 있으면 reading:<readingSessionRef>, 없으면 session:<활동 세션 id>
alter table public.activity_report_mail add column if not exists report_key varchar(100);

-- 이미 보낸 기사 메일도 같은 키를 채워 둔다. 같은 키가 여럿이면 가장 먼저 만든 행에만 준다.
update public.activity_report_mail m
set report_key = k.report_key
from (
    select distinct on (key) m2.id, key as report_key
    from (
        select m3.id, m3.created_at,
               case when w.layout ->> 'readingSessionRef' is not null then 'reading:' || (w.layout ->> 'readingSessionRef')
                    else 'session:' || m3.session_id::text end as key
        from public.activity_report_mail m3
        join public.activity_work w on w.id = m3.work_id
        where m3.report_key is null
    ) m2
    order by key, m2.created_at
) k
where m.id = k.id
  and not exists (select 1 from public.activity_report_mail x where x.report_key = k.report_key);

create unique index if not exists ux_activity_report_mail_report_key on public.activity_report_mail (report_key);

-- 기사 메일 문구 저장본. 메일이 리포트 알림(system-activity-report)으로 바뀌어 더 읽지 않는다.
delete from public.mail_template where template_key = 'system-reporter-article';
