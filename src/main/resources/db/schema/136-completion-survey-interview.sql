-- 기존 체험단 신청 목적/동의를 보존하고 전화 인터뷰 신청은 별도로 저장한다.
alter table public.completion_surveys
    alter column wants_next_stories drop not null,
    alter column contact_consent drop not null,
    add column interview_participation varchar(10),
    add column interview_phone varchar(11),
    add column interview_contact_consent boolean,
    add column interview_consent_version varchar(32);

alter table public.completion_surveys add constraint completion_survey_interview_check check (coalesce((
    (interview_participation is null and interview_phone is null
        and interview_contact_consent is null and interview_consent_version is null)
    or (interview_participation in ('NO', 'SKIPPED') and interview_phone is null
        and interview_contact_consent is false and interview_consent_version is null)
    or (interview_participation = 'YES' and interview_phone is not null
        and interview_phone ~ '^010[0-9]{8}$' and interview_contact_consent is true
        and interview_consent_version is not null and interview_consent_version = 'PHONE_INTERVIEW_V1')
), false));

-- 기존 버전은 수정하지 않는다. 새 스키마를 요청한 앱만 버전 2를 받는다.
-- active는 구버전 앱용 양식이다. 신규 앱은 schema=PHONE_INTERVIEW_V1을 명시한다.
insert into public.completion_survey_form (version, active, content)
select 2, false,
    jsonb_set(jsonb_set(content, '{schema}', '"PHONE_INTERVIEW_V1"'::jsonb), '{steps,3}',
        '{"title":"한 줄 후기와 전화 인터뷰","intro":"한 줄 후기와 전화 인터뷰 신청은 선택이에요. 인터뷰를 신청하지 않아도 체험 후기를 남길 수 있어요."}'::jsonb)
    || jsonb_build_object('questions',
        ((content->'questions') - 'wantsNextStories' - 'contact' - 'contactConsent') || $json${
          "interviewParticipation": {
            "label": "초기 서비스 개선을 위한 간단한 전화 인터뷰를 부탁드리고 싶어요. 참여 가능하실까요? (선택)",
            "options": ["예", "아니요"]
          },
          "interviewPhone": {
            "label": "연락받으실 휴대전화 번호",
            "placeholder": "010-0000-0000",
            "error": "010으로 시작하는 휴대전화 번호 11자리를 입력해 주세요."
          },
          "interviewContactConsent": {
            "label": "인터뷰 일정 안내를 위한 휴대전화 번호 수집·이용 및 연락에 동의합니다. (인터뷰 신청 시 필수)",
            "error": "인터뷰를 신청하려면 연락 동의가 필요해요. 신청하지 않으려면 아니요를 골라 주세요."
          }
        }$json$::jsonb)
from public.completion_survey_form where version = 1;
