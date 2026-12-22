# ── 사용자 응답 (가입·체험 신청서·1분 후기·협업 문의·마이페이지 요청·탈퇴) ─────────────────────────────────
# 운영·영업 PM용. 운영 DB의 grafana 뷰(db/schema/091~093)를 읽는다. 상단 `데이터` 변수 기본은 "실제만" - 팀 QA·자동화
# 테스트 입력(grafana.looks_like_test, 093)을 뺀다. 지금까지 쌓인 응답의 절반 넘게가 테스트라 꼭 빼고 본다.
# 이 대시보드에는 이름·이메일·전화를 읽는 칸을 두지 않는다. 조직 Viewer도 보는 ops 폴더에 있기 때문이다.
# 한 사람씩 보는 칸(연락할 사람, 영업용 목록, 전체 최근 응답, 한 줄 후기 원문)은 관리자 화면 "기록 열람"(BE adminrecords)에 있다.

locals {
  # 맨 위 안내 칸(관리자 화면 기록 열람 안내) 높이. 아래 기존 칸들은 이만큼 내려 그린다.
  contact_offset = 3
  # 연락처 칸을 옮긴 자리에 남기는 안내.
  contacts_notice = "이름·이메일·전화와 후기 원문(가입자·1분 후기 인터뷰·체험 신청자·출시 알림·협업 문의·최근 응답·한 줄 후기)은 Q-Story 관리자 화면 **기록 열람**(/admin/records)에서 본다. 이 대시보드는 통계와 지표만 보여 준다."
  # `데이터` 변수(실제만 / 테스트 포함).
  data_variable = {
    name    = "data"
    label   = "데이터"
    type    = "custom"
    query   = "실제만 : real,전체(테스트 포함) : all"
    current = { text = "실제만", value = "real" }
    options = [
      { text = "실제만", value = "real", selected = true },
      { text = "전체(테스트 포함)", value = "all", selected = false },
    ]
  }
  # `데이터` 변수 - 실제만(real)이면 테스트 표시된 행을 뺀다.
  real_only = "(not is_test or '$data' = 'all')"
  # 대시보드 기간과 같은 길이의 직전 기간 시작 시각.
  prev_from = "($__timeFrom()::timestamptz - ($__timeTo()::timestamptz - $__timeFrom()::timestamptz))"
  this_vs_prev = {
    reduceOptions = { values = false, calcs = ["lastNotNull"], fields = "" }
    textMode      = "value_and_name"
    colorMode     = "none"
    graphMode     = "none"
    justifyMode   = "auto"
  }
  bars_horizontal = { orientation = "horizontal", showValue = "always", xTickLabelRotation = 0, legend = { showLegend = true, displayMode = "list", placement = "bottom" } }
  stacked_bars    = { drawStyle = "bars", fillOpacity = 80, lineWidth = 1, stacking = { mode = "normal", group = "A" } }
  pie = {
    reduceOptions = { values = true, calcs = [], fields = "" }
    pieType       = "donut"
    legend        = { showLegend = true, displayMode = "table", placement = "right", values = ["value", "percent"] }
  }

  # 1분 후기 지금 문항(SHORT_V1, 12-12~)만. 지금 문항은 처음에 체험 방식(아이와 함께 / 혼자 둘러봄)을 묻는다.
  # 그 칸이 비어 있는 예전 후기(5점 몰입도·리포트 도움 등)는 뺀다. 12-22부터 센다(stats_from, dashboards_growth.tf).
  survey_now = "experienced_by is not null and created_at >= ${local.stats_from} and $__timeFilter(created_at) and ${local.real_only}"
  # 두 갈래를 옆으로 나눠 세는 열.
  survey_by_way = "count(*) filter (where experienced_by = 'CHILD') as \"아이와 함께\", count(*) filter (where experienced_by = 'GUARDIAN_ONLY') as \"혼자 둘러봄\""

  response_rows = {
    r1 = { title = "한눈에 - 이번 기간과 직전 같은 길이 기간 (12/22 전은 세지 않음)", y = 0 }
    r3 = { title = "1분 체험 후기 (지금 문항)", y = 14 }
    r4 = { title = "가입·탈퇴", y = 44 }
    r5 = { title = "협업 문의", y = 53 }
  }

  response_queries = {
    a3_signups = {
      title       = "신규 가입"
      description = "앱 가입(보호자·선생님·원장) 수."
      type        = "stat"
      sql         = "select count(*) filter (where $__timeFilter(created_at)) as \"이번 기간\", count(*) filter (where created_at >= ${local.prev_from} and created_at < $__timeFrom()::timestamptz) as \"직전 기간\" from grafana.signups where created_at >= ${local.stats_from} and ${local.real_only}"
      options     = local.this_vs_prev
      pos         = { x = 0, y = 1, w = 6, h = 5 }
    }
    a4_surveys = {
      title       = "1분 후기"
      description = "지금 문항으로 받은 1분 체험 후기 수."
      type        = "stat"
      sql         = "select count(*) filter (where $__timeFilter(created_at)) as \"이번 기간\", count(*) filter (where created_at >= ${local.prev_from} and created_at < $__timeFrom()::timestamptz) as \"직전 기간\" from grafana.survey_answers where experienced_by is not null and created_at >= ${local.stats_from} and ${local.real_only}"
      options     = local.this_vs_prev
      pos         = { x = 6, y = 1, w = 6, h = 5 }
    }
    a5_partnerships = {
      title       = "협업 문의"
      description = "랜딩 협업 문의 수."
      type        = "stat"
      sql         = "select count(*) filter (where $__timeFilter(created_at)) as \"이번 기간\", count(*) filter (where created_at >= ${local.prev_from} and created_at < $__timeFrom()::timestamptz) as \"직전 기간\" from grafana.partnership_list where created_at >= ${local.stats_from} and ${local.real_only}"
      options     = local.this_vs_prev
      pos         = { x = 12, y = 1, w = 6, h = 5 }
    }
    a7_trial_forms = {
      title       = "체험 신청서"
      description = "무료 체험 시작 전 보호자가 낸 신청서 수(예전 출시 알림 신청 자리). 알게 된 경로는 '유입 → 전환' 대시보드에 있다."
      type        = "stat"
      sql         = "select count(*) filter (where $__timeFilter(created_at)) as \"이번 기간\", count(*) filter (where created_at >= ${local.prev_from} and created_at < $__timeFrom()::timestamptz) as \"직전 기간\" from grafana.trial_signups where created_at >= ${local.stats_from} and ${local.real_only}"
      options     = local.this_vs_prev
      pos         = { x = 18, y = 1, w = 6, h = 5 }
    }
    b1_daily = {
      title       = "하루 응답 (종류별)"
      description = "하루(한국 날짜)에 들어온 응답 수를 종류별로 쌓았다. 체험 신청 = 무료 체험 신청서(예전 출시 알림 신청 양식)."
      type        = "timeseries"
      format      = "time_series"
      sql         = <<-SQL
        select (date_trunc('day', occurred_at at time zone 'Asia/Seoul') at time zone 'Asia/Seoul') as time,
               case kind when '출시 알림 신청' then '체험 신청' else kind end as metric, count(*) as value
        from grafana.user_responses where $__timeFilter(occurred_at) and occurred_at >= ${local.stats_from} and ${local.real_only} group by 1, 2 order by 1
      SQL
      custom      = local.stacked_bars
      pos         = { x = 0, y = 6, w = 14, h = 8 }
    }
    b2_cumulative = {
      title       = "누적 가입·1분 후기"
      description = "12/22부터 센 누적 수."
      type        = "timeseries"
      format      = "time_series"
      sql         = <<-SQL
        select time, metric, value from (
          select d as time, '가입' as metric, sum(n) over (order by d) as value
          from (select date_trunc('day', created_at at time zone 'Asia/Seoul') at time zone 'Asia/Seoul' as d, count(*) as n
                from grafana.signups where created_at >= ${local.stats_from} and ${local.real_only} group by 1) a
          union all
          select d, '1분 후기', sum(n) over (order by d)
          from (select date_trunc('day', created_at at time zone 'Asia/Seoul') at time zone 'Asia/Seoul' as d, count(*) as n
                from grafana.survey_answers where experienced_by is not null and created_at >= ${local.stats_from} and ${local.real_only} group by 1) b
        ) x where $__timeFilter(time) order by 1
      SQL
      custom      = { drawStyle = "line", lineInterpolation = "stepAfter", fillOpacity = 10, showPoints = "always" }
      pos         = { x = 14, y = 6, w = 10, h = 8 }
    }
    s0_counts = {
      title       = "후기 수 (체험 방식별)"
      description = "첫 문항 '오늘 어떻게 체험하셨나요?' 답별 수와 전화 인터뷰 신청, 한 줄 후기를 남긴 수."
      type        = "stat"
      sql         = "select count(*) as \"후기\", ${local.survey_by_way}, count(*) filter (where interview_participation = 'YES') as \"인터뷰 신청\", count(*) filter (where coalesce(one_line_review, '') <> '') as \"한 줄 후기\" from grafana.survey_answers where ${local.survey_now}"
      options     = local.this_vs_prev
      pos         = { x = 0, y = 15, w = 16, h = 5 }
    }
    s1_completed = {
      title       = "완주한 사람 · 후기 낸 사람"
      description = "완주 세션 = 이야기를 끝까지 들은 실제 이용자 통계 세션(BETA, 팀 내부 제외). 후기는 아이와 함께 한 경우만 센다. 후기와 통계 세션이 서로 이어져 있지 않아 같은 사람끼리 나눈 응답률은 내지 않는다."
      type        = "stat"
      sql         = <<-SQL
        select (select count(distinct session_id) from grafana.funnel_events
                where event_name = 'STORY_COMPLETED' and traffic_type = 'BETA' and $__timeFilter(occurred_at) and occurred_at >= ${local.stats_from}) as "완주 세션",
               (select count(*) from grafana.survey_answers where experienced_by = 'CHILD' and ${local.survey_now}) as "후기(아이와 함께)"
      SQL
      options     = local.this_vs_prev
      pos         = { x = 16, y = 15, w = 8, h = 5 }
    }
    s2_ages = {
      title       = "아이 나이"
      description = "두 갈래 공통 문항."
      type        = "barchart"
      sql         = "select coalesce(child_age_band, '(응답 없음)') as \"나이\", ${local.survey_by_way} from grafana.survey_answers where ${local.survey_now} group by 1 order by 1"
      options     = merge(local.bars_horizontal, { orientation = "auto" })
      pos         = { x = 0, y = 20, w = 12, h = 8 }
    }
    s3_enjoyment = {
      title       = "아이가 즐거워했나 (아이와 함께)"
      description = "아이와 함께 체험한 경우만 묻는다."
      type        = "barchart"
      sql         = "select child_enjoyment as \"답\", count(*) as \"응답\" from grafana.survey_answers where experienced_by = 'CHILD' and coalesce(child_enjoyment, '') <> '' and ${local.survey_now} group by 1 order by 2 desc"
      options     = local.bars_horizontal
      pos         = { x = 12, y = 20, w = 12, h = 8 }
    }
    s4_help = {
      title       = "보호자 도움이 얼마나 필요했나 (아이와 함께)"
      description = "아이와 함께 체험한 경우만 묻는다."
      type        = "barchart"
      sql         = "select help_needed as \"답\", count(*) as \"응답\" from grafana.survey_answers where experienced_by = 'CHILD' and coalesce(help_needed, '') <> '' and ${local.survey_now} group by 1 order by 2 desc"
      options     = local.bars_horizontal
      pos         = { x = 0, y = 28, w = 12, h = 8 }
    }
    s5_best = {
      title       = "좋았던 점 · 관심 간 점"
      description = "아이와 함께 = 가장 좋았던 점, 혼자 둘러봄 = 가장 관심 간 점. 한 가지 선택(기타는 직접 입력)."
      type        = "barchart"
      sql         = "select best_aspect as \"답\", ${local.survey_by_way} from grafana.survey_answers where coalesce(best_aspect, '') <> '' and ${local.survey_now} group by 1 order by 2 desc, 3 desc"
      options     = local.bars_horizontal
      pos         = { x = 12, y = 28, w = 12, h = 8 }
    }
    s6_disruptions = {
      title       = "불편했던 점 (여러 개 선택)"
      description = "두 갈래 공통 문항. 고른 수."
      type        = "barchart"
      sql         = "select r as \"불편\", ${local.survey_by_way} from grafana.survey_answers, jsonb_array_elements_text(coalesce(disruptions, '[]'::jsonb)) r where ${local.survey_now} group by 1 order by 2 desc, 3 desc"
      options     = local.bars_horizontal
      pos         = { x = 0, y = 36, w = 12, h = 8 }
    }
    s7_retry = {
      title       = "다시 해 볼 의향"
      description = "아이와 함께 = 다시 체험할 의향, 혼자 둘러봄 = 아이와 해 볼 의향."
      type        = "barchart"
      sql         = "select retry_interest as \"답\", ${local.survey_by_way} from grafana.survey_answers where coalesce(retry_interest, '') <> '' and ${local.survey_now} group by 1 order by 2 desc, 3 desc"
      options     = local.bars_horizontal
      pos         = { x = 12, y = 36, w = 12, h = 8 }
    }
    g1_weekly = {
      title       = "주별 가입 (역할별)"
      description = "한 주(월요일 시작)에 가입한 계정 수."
      type        = "timeseries"
      format      = "time_series"
      sql         = <<-SQL
        select (date_trunc('week', created_at at time zone 'Asia/Seoul') at time zone 'Asia/Seoul') as time, role as metric, count(*) as value
        from grafana.signups where $__timeFilter(created_at) and created_at >= ${local.stats_from} and ${local.real_only} group by 1, 2 order by 1
      SQL
      custom      = local.stacked_bars
      pos         = { x = 0, y = 45, w = 12, h = 8 }
    }
    g2_roles = {
      title       = "역할별 계정"
      description = "기간 안에 가입한 계정 중 지금 남아 있는 계정과 탈퇴한 계정."
      type        = "table"
      sql         = "select role as \"역할\", count(*) as \"가입\", count(*) filter (where not deleted) as \"이용 중\", count(*) filter (where deleted) as \"탈퇴\" from grafana.signups where $__timeFilter(created_at) and created_at >= ${local.stats_from} and ${local.real_only} group by 1 order by 2 desc"
      pos         = { x = 12, y = 45, w = 6, h = 8 }
    }
    g3_deletions = {
      title       = "탈퇴 사유"
      description = "회원 탈퇴 때 고른 사유."
      type        = "piechart"
      sql         = "select reason as \"사유\", count(*) as \"탈퇴\" from grafana.account_deletions where $__timeFilter(created_at) and created_at >= ${local.stats_from} group by 1 order by 2 desc"
      options     = local.pie
      pos         = { x = 18, y = 45, w = 6, h = 8 }
    }
    p1_kinds = {
      title       = "문의 유형"
      description = "교육기관 / 출판사·콘텐츠 / 기타."
      type        = "piechart"
      sql         = "select kind as \"유형\", count(*) as \"문의\" from grafana.partnership_list where $__timeFilter(created_at) and created_at >= ${local.stats_from} and ${local.real_only} group by 1 order by 2 desc"
      options     = local.pie
      pos         = { x = 0, y = 54, w = 6, h = 8 }
    }
  }
}

resource "grafana_dashboard" "user_responses" {
  count  = local.postgres_enabled ? 1 : 0
  folder = grafana_folder.ops.uid
  config_json = jsonencode({
    uid           = "qstory-user-responses"
    title         = "Q-Story 사용자 응답"
    description   = "가입·체험 신청서·1분 후기(지금 문항)·협업 문의. 2026-12-22(KST)부터 센다. 기본은 테스트 입력 제외. 연락처(이름·이메일·전화)는 관리자 전용 'Q-Story 연락처' 대시보드에 있다."
    tags          = ["qstory", "growth", "responses"]
    timezone      = "Asia/Seoul"
    schemaVersion = 39
    time          = { from = local.stats_default_from, to = "now" }
    templating    = { list = [local.data_variable] }
    panels = concat(
      [{
        id      = 300
        type    = "text"
        title   = ""
        gridPos = { x = 0, y = 0, w = 24, h = local.contact_offset }
        options = {
          mode    = "markdown"
          content = local.contacts_notice
        }
      }],
      [for index, key in keys(local.response_rows) : {
        id        = 100 + index
        type      = "row"
        title     = local.response_rows[key].title
        collapsed = false
        panels    = []
        gridPos   = { x = 0, y = local.response_rows[key].y + local.contact_offset, w = 24, h = 1 }
      }],
      [for index, key in keys(local.response_queries) : {
        id          = index + 1
        type        = local.response_queries[key].type
        title       = local.response_queries[key].title
        description = local.response_queries[key].description
        datasource  = local.pg
        gridPos     = merge(local.response_queries[key].pos, { y = local.response_queries[key].pos.y + local.contact_offset })
        options     = try(local.response_queries[key].options, {})
        fieldConfig = {
          defaults  = merge({ noValue = "0", custom = try(local.response_queries[key].custom, {}) }, try(local.response_queries[key].defaults, {}))
          overrides = try(local.response_queries[key].overrides, [])
        }
        targets = [{
          refId      = "A"
          datasource = local.pg
          rawQuery   = true
          editorMode = "code"
          format     = try(local.response_queries[key].format, "table")
          rawSql     = local.response_queries[key].sql
        }]
      }]
    )
  })
}
