-- Minimal pre-134 schema for isolated PostgreSQL integration tests.

create table app_user(id uuid primary key);

CREATE TABLE play_session (
    id uuid NOT NULL,
    user_id uuid,
    story_id character varying(64) NOT NULL,
    content_version character varying(80),
    child_id uuid,
    tutor_student_id uuid,
    lesson_id uuid,
    read_from_scene_id character varying(64),
    read_through_scene_id character varying(64),
    started_at timestamp with time zone NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    entry_source character varying(32),
    play_setting character varying(16),
    device_platform character varying(32),
    device_browser character varying(32),
    viewport_class character varying(32),
    beta_session_id uuid,
    CONSTRAINT play_session_owner_check CHECK (((user_id IS NOT NULL) OR (beta_session_id IS NOT NULL))),
    CONSTRAINT play_session_play_setting_check CHECK (((play_setting IS NULL) OR ((play_setting)::text = ANY ((ARRAY['HOME'::character varying, 'INDIVIDUAL'::character varying, 'SMALL_GROUP'::character varying, 'WHOLE_CLASS'::character varying])::text[]))))
);

alter table play_session add primary key(id);

CREATE TABLE play_turn (
    session_id uuid NOT NULL,
    seq integer NOT NULL,
    occurred_at timestamp with time zone NOT NULL,
    received_at timestamp with time zone NOT NULL,
    scene_id character varying(64) NOT NULL,
    visual_id character varying(80),
    anchor_id character varying(64),
    entry_mode character varying(16),
    role character varying(16) NOT NULL,
    speaker character varying(20),
    character_speaker_id character varying(64),
    text character varying(500),
    input_mode character varying(8),
    transcript_edited boolean,
    fixed boolean,
    help_step integer,
    reply_kind character varying(16),
    proposed_family_id character varying(80),
    reply_audio_played boolean,
    event character varying(24),
    family_id character varying(80),
    via_suggestion boolean,
    suggestion_label character varying(80),
    result_visual_id character varying(80),
    latency_ms integer,
    error_code character varying(60),
    attempt_turns smallint,
    speech_ms integer,
    CONSTRAINT play_turn_entry_mode_check CHECK (((entry_mode)::text = ANY ((ARRAY['SPONTANEOUS'::character varying, 'INVITE'::character varying, 'HELP'::character varying])::text[]))),
    CONSTRAINT play_turn_event_check CHECK (((event IS NULL) OR ((event)::text = ANY ((ARRAY['ACTION_CONFIRMED'::character varying, 'ACTION_DECLINED'::character varying, 'INVITE_SKIPPED'::character varying, 'INVITE_CLOSED'::character varying, 'REPLY_FAILED'::character varying, 'STT_FAILED'::character varying, 'TRY_FAILED'::character varying, 'TRY_ENDED'::character varying])::text[])))),
    CONSTRAINT play_turn_input_mode_check CHECK (((input_mode)::text = ANY ((ARRAY['VOICE'::character varying, 'TEXT'::character varying])::text[]))),
    CONSTRAINT play_turn_role_check CHECK (((role)::text = ANY ((ARRAY['CHILD'::character varying, 'CHARACTER'::character varying, 'SYSTEM'::character varying])::text[]))),
    CONSTRAINT play_turn_seq_check CHECK ((seq > 0)),
    CONSTRAINT play_turn_speaker_check CHECK (((speaker)::text = ANY ((ARRAY['UNVERIFIED'::character varying, 'GUARDIAN_PROXY'::character varying, 'TEACHER_RELAY'::character varying])::text[])))
);

alter table play_turn add primary key(session_id, seq);

CREATE TABLE activity_session (
    id uuid NOT NULL,
    story_id character varying(120) NOT NULL,
    activity character varying(32) NOT NULL,
    user_id uuid,
    user_role character varying(32),
    child_id uuid,
    tutor_student_id uuid,
    lesson_id uuid,
    pending_prompt text,
    thought text,
    status character varying(16) DEFAULT 'IN_PROGRESS'::character varying NOT NULL,
    started_at timestamp with time zone NOT NULL,
    finished_at timestamp with time zone,
    CONSTRAINT activity_session_activity_check CHECK (((activity)::text = ANY ((ARRAY['REPORTER'::character varying, 'AUTHOR'::character varying, 'ROBOT'::character varying])::text[]))),
    CONSTRAINT activity_session_status_check CHECK (((status)::text = ANY ((ARRAY['IN_PROGRESS'::character varying, 'FINISHED'::character varying])::text[])))
);

alter table activity_session add primary key(id);

create table conversation_record(id uuid primary key,session_id uuid,user_id uuid,user_role varchar(32));

create table activity_work(id uuid primary key,session_id uuid,user_id uuid,user_role varchar(32));

create table credential_issue(id uuid primary key,session_id uuid,user_id uuid);

create table launch_notification_requests(id uuid primary key);

-- 1분 후기는 체험 번호만 받는다(170). 운영의 외래 키는 134 뒤에 붙어서 여기서는 칸만 둔다.
create table completion_surveys(id uuid primary key,trial_id uuid);

create table story_completion(id uuid primary key,user_id uuid,session_id uuid);

-- Reading recovery also projects ready attempt artwork through PlaySessionService.
create table realtime_image (
    id uuid primary key,
    session_id uuid,
    story_id varchar(120),
    kind varchar(32),
    status varchar(32),
    image_url text
);
