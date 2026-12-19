# ── 연락처 (관리자 전용) ─────────────────────────────────────────────────────────────────
# 이름·이메일·전화가 나오는 칸만 모은 대시보드. "Q-Story 사용자 응답"(ops 폴더, 조직 Viewer도 봄)에서 옮겨 왔다.
# folder.tf의 ops_contacts 폴더에 두고 폴더 권한을 하나도 주지 않아서 조직 Admin만 연다.
# 읽는 뷰: grafana.signup_contacts(164), survey_contacts(164), trial_signups(169), launch_requests, partnership_list,
# user_responses. 화면을 캡처해 밖에 보낼 때는 연락처를 가린다.
# 연락처를 읽는 칸을 새로 만들면 사용자 응답 대시보드가 아니라 여기에 둔다.

locals {
  # `연락` 변수 - 가능(ok)이면 가입자는 마케팅 수신 동의, 1분 후기는 인터뷰 신청(예전 양식은 연락처 수집 동의)만 남긴다.
  contact_ok_signup = "(marketing = '동의' or '$contact' = 'all')"
  contact_ok_survey = "(can_contact or '$contact' = 'all')"
  # 표에서 동의·신청 칸 글자색.
  marketing_colors = [{ type = "value", options = {
    "동의"    = { color = "green", index = 0 }
    "미동의"   = { color = "red", index = 1 }
    "확인 필요" = { color = "orange", index = 2 }
    "기록 없음" = { color = "text", index = 3 }
  } }]
  link_colors = [{ type = "value", options = {
    "같은 기기 체험"      = { color = "green", index = 0 }
    "인증된 이메일"       = { color = "green", index = 1 }
    "이메일만 같음(미인증)"  = { color = "orange", index = 2 }
    "이름만 같음(확인 필요)" = { color = "orange", index = 3 }
    "-"             = { color = "text", index = 4 }
  } }]
  interview_colors = [{ type = "value", options = {
    "신청"  = { color = "green", index = 0 }
    "안 함" = { color = "text", index = 1 }
  } }]

  contact_queries = {
    k1_marketing = {
      title       = "마케팅 수신 동의 가입자"
      description = "기간 안에 가입해 지금 마케팅 수신에 동의한 계정 수 / 기간 안 전체 가입(탈퇴 제외). 홍보성 메일·문자는 동의한 사람에게만 보낸다."
      type        = "stat"
      sql         = "select count(*) filter (where marketing = '동의') as \"동의\", count(*) as \"가입자\" from grafana.signup_contacts where $__timeFilter(created_at) and ${local.real_only}"
      options     = local.this_vs_prev
      pos         = { x = 0, y = 1, w = 8, h = 4 }
    }
    k2_interview = {
      title       = "전화 인터뷰 신청"
      description = "1분 후기에서 전화 인터뷰를 신청하고 번호를 남긴 수 / 기간 안 1분 후기 수."
      type        = "stat"
      sql         = "select count(*) filter (where interview = '신청') as \"신청\", count(*) as \"1분 후기\" from grafana.survey_contacts where $__timeFilter(created_at) and ${local.real_only}"
      options     = local.this_vs_prev
      pos         = { x = 8, y = 1, w = 8, h = 4 }
    }
    k3_reachable = {
      title       = "지금 연락할 수 있는 사람"
      description = "마케팅 동의 가입자 + 인터뷰 신청(예전 양식은 연락처 수집 동의) 후기. 1분 후기는 익명이라 같은 사람이 두 번 셀 수 있다."
      type        = "stat"
      sql         = <<-SQL
        select (select count(*) from grafana.signup_contacts where marketing = '동의' and $__timeFilter(created_at) and ${local.real_only})
             + (select count(*) from grafana.survey_contacts where can_contact and $__timeFilter(created_at) and ${local.real_only}) as "연락 가능"
      SQL
      options     = local.this_vs_prev
      pos         = { x = 16, y = 1, w = 8, h = 4 }
    }
    k4_signups = {
      title       = "가입자 연락처"
      description = "최근 가입 순, 탈퇴 제외. 마케팅 수신: 동의(설정 켜짐 + 동의 기록), 미동의, 확인 필요(동의 기록 없이 예전 기본값으로 켜짐), 기록 없음(9월 초 이전 가입). 홍보 연락은 '동의'만. 화면을 캡처해 밖에 보낼 때는 연락처를 가린다."
      type        = "table"
      sql         = <<-SQL
        select to_char(created_at at time zone 'Asia/Seoul', 'YYYY-MM-DD') as "가입일", role as "역할", name as "이름", email as "이메일",
               case when email_verified then '인증' else '-' end as "이메일 인증", marketing as "마케팅 수신", work_phone as "업무 전화"
        from grafana.signup_contacts where $__timeFilter(created_at) and ${local.real_only} and ${local.contact_ok_signup}
        order by created_at desc
      SQL
      overrides = [
        { matcher = { id = "byName", options = "마케팅 수신" }, properties = [{ id = "mappings", value = local.marketing_colors }, { id = "custom.cellOptions", value = { type = "color-text" } }] },
        { matcher = { id = "byName", options = "이메일" }, properties = [{ id = "custom.width", value = 260 }] },
      ]
      pos = { x = 0, y = 5, w = 24, h = 10 }
    }
    k5_surveys = {
      title       = "1분 후기 답 · 인터뷰 신청"
      description = "최근 후기 순. 즐거움은 지금 양식의 답, 예전 양식은 몰입 점수(5점). 전화는 인터뷰를 신청할 때 남긴 번호(예전 양식은 체험단 안내 연락처). 인터뷰 연락은 '신청'한 번호로만 한다. 회원 연결: 후기를 낸 체험을 그 보호자가 가입하며 가져가면 '가입'과 계정이 보인다. 체험 화면에서 냈지만 아직 가입 전이면 '체험(미가입)', 12-19 이전 후기는 '-'."
      type        = "table"
      sql         = <<-SQL
        select to_char(created_at at time zone 'Asia/Seoul', 'YYYY-MM-DD HH24:MI') as "시각", interview as "인터뷰", phone as "전화", email as "이메일",
               experienced_by as "누가", child_age_band as "아이 나이", enjoyment as "즐거움", help_needed as "도움", best_aspect as "가장 좋았던 점",
               disruptions as "불편", top_priority as "개선 의견", retry_interest as "다음 이용", one_line_review as "한 문장 소개", review_usage_consent as "소개 공개",
               case when user_id is not null then '가입' when from_trial then '체험(미가입)' else '-' end as "회원 연결", account_name as "가입 이름", account_email as "가입 이메일"
        from grafana.survey_contacts where $__timeFilter(created_at) and ${local.real_only} and ${local.contact_ok_survey}
        order by created_at desc
      SQL
      overrides = [
        { matcher = { id = "byName", options = "인터뷰" }, properties = [{ id = "mappings", value = local.interview_colors }, { id = "custom.cellOptions", value = { type = "color-text" } }] },
        { matcher = { id = "byName", options = "전화" }, properties = [{ id = "custom.width", value = 130 }] },
      ]
      pos = { x = 0, y = 15, w = 24, h = 12 }
    }
    k6_trial_signups = {
      title       = "체험 신청자 → 가입"
      description = "무료 체험 전에 남긴 신청서가 어느 가입 계정인지. 연결 근거: 같은 기기 체험(신청한 체험을 가입하며 가져감), 인증된 이메일(같은 이메일을 인증한 보호자). 이름은 동명이인이 있어 잇지 않는다. '이름만 같음'과 '이메일만 같음(미인증)'은 후보라 계정 칸이 비어 있고, 사람이 확인한다. 탈퇴하면 연결이 사라진다. 1분 후기는 같은 체험에서 낸 후기 수(가입 전이어도 센다)."
      type        = "table"
      sql         = <<-SQL
        select to_char(created_at at time zone 'Asia/Seoul', 'YYYY-MM-DD') as "신청일", parent_name as "신청 이름", email as "신청 이메일", phone as "전화",
               case when tried_demo then '함' else '-' end as "체험", link as "연결",
               account_name as "가입 이름", account_email as "가입 이메일", to_char(signed_up_at at time zone 'Asia/Seoul', 'YYYY-MM-DD') as "가입일",
               case when user_id is not null then children end as "아이", case when user_id is not null then completions end as "완독",
               to_char(last_completed_at at time zone 'Asia/Seoul', 'YYYY-MM-DD') as "마지막 완독", surveys as "1분 후기", same_name_parents as "같은 이름 보호자"
        from grafana.trial_signups
        where $__timeFilter(created_at) and ${local.real_only} and (wants_contact or user_id is not null or '$contact' = 'all')
        order by user_id is null, created_at desc
      SQL
      overrides = [
        { matcher = { id = "byName", options = "연결" }, properties = [{ id = "mappings", value = local.link_colors }, { id = "custom.cellOptions", value = { type = "color-text" } }] },
        { matcher = { id = "byName", options = "신청 이메일" }, properties = [{ id = "custom.width", value = 220 }] },
        { matcher = { id = "byName", options = "가입 이메일" }, properties = [{ id = "custom.width", value = 220 }] },
      ]
      pos = { x = 0, y = 27, w = 24, h = 11 }
    }
  }

  # 아래 영업용 목록과 전체 최근 응답. 사용자 응답 대시보드의 c4_contacts, p2_list, z_recent였다.
  contact_list_rows = {
    l1 = { title = "영업용 목록 - 출시 알림 연락 동의 · 협업 문의", y = 38 }
    l2 = { title = "전체 최근 응답", y = 57 }
  }

  contact_list_queries = {
    c4_contacts = {
      title       = "연락 동의한 신청자 (영업용)"
      description = "출시 알림 신청 중 연락받기에 동의한 사람. 최근 신청 순."
      type        = "table"
      sql         = <<-SQL
        select to_char(created_at at time zone 'Asia/Seoul', 'YYYY-MM-DD') as "신청일", parent_name as "이름", phone as "전화", email as "이메일",
               child_age as "아이 나이", gender as "성별", discovery_source as "알게 된 경로"
        from grafana.launch_requests where wants_contact and $__timeFilter(created_at) and ${local.real_only} order by created_at desc
      SQL
      pos         = { x = 0, y = 39, w = 24, h = 9 }
    }
    p2_list = {
      title       = "협업 문의 목록 (영업용)"
      description = "최근 문의 순. 내용은 전문."
      type        = "table"
      sql         = <<-SQL
        select to_char(created_at at time zone 'Asia/Seoul', 'YYYY-MM-DD HH24:MI') as "시각", kind as "유형", affiliation as "소속", job_title as "직급",
               name as "이름", email as "이메일", phone as "전화", message as "내용"
        from grafana.partnership_list where $__timeFilter(created_at) and ${local.real_only} order by created_at desc
      SQL
      pos         = { x = 0, y = 48, w = 24, h = 9 }
    }
    z_recent = {
      title       = "최근 응답"
      description = "최근 200건. 내용은 종류별 요약(나이대·유입 경로·역할·점수·글 앞부분). 연락은 연락 동의 칸을 확인하고 한다."
      type        = "table"
      sql         = <<-SQL
        select to_char(occurred_at at time zone 'Asia/Seoul', 'YYYY-MM-DD HH24:MI') as "시각", kind as "종류", summary as "내용",
               name as "이름", email as "이메일", phone as "전화", contact_consent as "연락 동의"
        from grafana.user_responses where $__timeFilter(occurred_at) and ${local.real_only} order by occurred_at desc limit 200
      SQL
      pos         = { x = 0, y = 58, w = 24, h = 12 }
    }
  }
}

resource "grafana_dashboard" "contacts" {
  count  = local.postgres_enabled ? 1 : 0
  folder = grafana_folder.ops_contacts.uid
  # 폴더 권한(역할 권한 없음)을 먼저 건 뒤에 대시보드를 넣는다. 새 폴더는 만들 때 Viewer·Editor 기본 권한이 붙어 있다.
  depends_on = [grafana_folder_permission.ops_contacts]
  config_json = jsonencode({
    uid           = "qstory-contacts"
    title         = "Q-Story 연락처"
    description   = "연락할 사람(가입자·1분 후기 인터뷰·체험 신청자)과 영업용 연락처 목록. 조직 Admin 전용. 기본은 테스트 입력 제외."
    tags          = ["qstory", "growth", "contacts"]
    timezone      = "Asia/Seoul"
    schemaVersion = 39
    time          = { from = "now-90d", to = "now" }
    links = [{
      title       = "사용자 응답"
      type        = "link"
      url         = "/d/qstory-user-responses"
      icon        = "dashboard"
      keepTime    = true
      includeVars = true
    }]
    templating = {
      list = [local.data_variable, {
        name    = "contact"
        label   = "연락"
        type    = "custom"
        query   = "전체 : all,연락 가능만 : ok"
        current = { text = "전체", value = "all" }
        options = [
          { text = "전체", value = "all", selected = true },
          { text = "연락 가능만", value = "ok", selected = false },
        ]
      }]
    }
    panels = concat(
      [{
        id        = 300
        type      = "row"
        title     = "연락할 사람 - 가입자 · 1분 후기 인터뷰 · 체험 신청자"
        collapsed = false
        panels    = []
        gridPos   = { x = 0, y = 0, w = 24, h = 1 }
      }],
      [for index, key in keys(local.contact_queries) : {
        id          = 200 + index
        type        = local.contact_queries[key].type
        title       = local.contact_queries[key].title
        description = local.contact_queries[key].description
        datasource  = local.pg
        gridPos     = local.contact_queries[key].pos
        options     = try(local.contact_queries[key].options, {})
        fieldConfig = {
          defaults  = { noValue = "0", custom = {} }
          overrides = try(local.contact_queries[key].overrides, [])
        }
        targets = [{
          refId      = "A"
          datasource = local.pg
          rawQuery   = true
          editorMode = "code"
          format     = "table"
          rawSql     = local.contact_queries[key].sql
        }]
      }],
      [for index, key in keys(local.contact_list_rows) : {
        id        = 310 + index
        type      = "row"
        title     = local.contact_list_rows[key].title
        collapsed = false
        panels    = []
        gridPos   = { x = 0, y = local.contact_list_rows[key].y, w = 24, h = 1 }
      }],
      [for index, key in keys(local.contact_list_queries) : {
        id          = 400 + index
        type        = local.contact_list_queries[key].type
        title       = local.contact_list_queries[key].title
        description = local.contact_list_queries[key].description
        datasource  = local.pg
        gridPos     = local.contact_list_queries[key].pos
        options     = {}
        fieldConfig = {
          defaults  = { noValue = "0", custom = {} }
          overrides = []
        }
        targets = [{
          refId      = "A"
          datasource = local.pg
          rawQuery   = true
          editorMode = "code"
          format     = "table"
          rawSql     = local.contact_list_queries[key].sql
        }]
      }]
    )
  })
}
