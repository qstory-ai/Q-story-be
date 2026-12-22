# ── 비용 (FinOps) ────────────────────────────────────────────────────────────
# 운영 DB의 grafana 뷰(db/schema/098)를 읽는다. OpenRouter는 백엔드가 1시간마다 찍는 사용액(provider_cost_snapshot),
# 구글(큐돌이 음성)은 BigQuery 청구액을 쓰고, 청구가 없는 날은 음성 길이 × 단가표(finops_unit_price)로 채운다.
# 운영 음성은 Vertex로 바뀌어 호출 수를 세지 않는다(tts_calls_daily는 12-02에 멈춤). Railway도 11월에 가비아로 옮겨 뺐다.
# 기간 필터는 한국 날짜, OpenRouter "오늘 사용액"은 UTC 날짜 기준(API가 UTC 자정에 0으로 돌린다).

locals {
  # 완독 1편당 이용 비용(12-22 기획 요청, 가격·수익성 계산용).
  # 완독 1편 = STORY_COMPLETED를 (통계 세션, 동화 버전, 한국 날짜)로 한 번만 센 것. 운영 DB 전체(팀 QA 포함)로 센다 -
  # 비용도 팀 사용분까지 섞인 청구액이라 분모를 맞춘다. 실제 이용자(BETA)만 따로 잰 값은 음성 실측 칸에만 쓴다.
  finops_utc_days = "usage_date between ($__timeFrom()::timestamptz at time zone 'UTC')::date and ($__timeTo()::timestamptz at time zone 'UTC')::date"
  finops_kst_days = "usage_date between ($__timeFrom()::timestamptz at time zone 'Asia/Seoul')::date and ($__timeTo()::timestamptz at time zone 'Asia/Seoul')::date"
  finops_reads    = "count(distinct (session_id, coalesce(story_version, story_id::text), (occurred_at at time zone 'Asia/Seoul')::date))"
  # 동화 제작 비용 칸 자리에 두는 안내.
  finops_production_notice = "**동화 한 편 제작 비용은 아직 이 대시보드에서 못 본다.** 삽화(Higgsfield)·낭독 음성(구글 TTS)·대본(LLM)은 운영 서버가 아니라 콘텐츠 스크립트로 만들고, 그 호출 기록이 DB에 남지 않는다. OpenRouter는 키 전체 하루 사용액만, 구글은 SKU별 청구액만 있어 어느 동화에 쓴 돈인지 나눌 수 없다. 아래 **완독 1편당 이용 비용**은 이용자가 동화를 읽고 독후활동·리포트까지 쓸 때 드는 운영 비용만 센다."

  finops_queries = {
    a_balance = {
      title       = "OpenRouter 잔액"
      description = "충전액 - 누적 사용액(마지막 기록 기준). 대화·리포트 분석 LLM 비용."
      type        = "stat"
      sql         = "select balance_usd as \"잔액\" from grafana.openrouter_latest"
      defaults    = { unit = "currencyUSD", decimals = 2, noValue = "-", thresholds = { mode = "absolute", steps = [{ color = "red", value = null }, { color = "orange", value = 3 }, { color = "green", value = 10 }] } }
      options     = merge(local.this_vs_prev, { colorMode = "value" })
      pos         = { x = 0, y = 0, w = 4, h = 5 }
    }
    b_or_month = {
      title       = "OpenRouter 이번 달"
      description = "이번 달(UTC) 누적 사용액과 지금 속도로 간 월말 예상."
      type        = "stat"
      sql         = <<-SQL
        select usage_monthly_usd as "이번 달",
               round(usage_monthly_usd / extract(day from (now() at time zone 'UTC'))
                 * extract(day from (date_trunc('month', now() at time zone 'UTC') + interval '1 month - 1 day')), 2) as "월말 예상"
        from grafana.openrouter_latest
      SQL
      defaults    = { unit = "currencyUSD", decimals = 2, noValue = "-" }
      options     = local.this_vs_prev
      pos         = { x = 4, y = 0, w = 6, h = 5 }
    }
    c_tts_month = {
      title       = "구글(큐돌이 음성) 이번 달"
      description = "구글 클라우드 실제 청구액(BigQuery 내보내기, 크레딧 뺀 순비용). 청구가 아직 안 들어온 날은 음성 길이 × 단가 추정으로 채운다."
      type        = "stat"
      sql         = <<-SQL
        select round(coalesce(sum(cost_usd), 0), 2) as "비용",
               count(*) filter (where basis = '추정') as "추정으로 채운 날"
        from grafana.google_cost_daily where usage_date >= date_trunc('month', now() at time zone 'Asia/Seoul')::date
      SQL
      overrides   = [{ matcher = { id = "byName", options = "비용" }, properties = [{ id = "unit", value = "currencyUSD" }, { id = "decimals", value = 2 }] }]
      options     = local.this_vs_prev
      pos         = { x = 10, y = 0, w = 10, h = 5 }
    }
    e_cost_per_play = {
      title       = "체험 1회당 AI 비용"
      description = "기간 안 (OpenRouter 사용액 + 구글 비용(실제, 없는 날은 추정) + Higgsfield 삽화 추정) ÷ 실제 이용자(BETA) 이야기 시작 세션 수. 12-22 전에는 괄호가 빠져 삽화 비용만 나눠졌었다."
      type        = "stat"
      sql         = <<-SQL
        select round(((select coalesce(sum(spend_usd), 0) from grafana.openrouter_cost_daily where ${local.finops_utc_days})
                    + (select coalesce(sum(cost_usd), 0) from grafana.google_cost_daily where ${local.finops_kst_days})
                    + (select coalesce(sum(est_cost_usd), 0) from grafana.higgsfield_cost_daily where ${local.finops_kst_days}))
                    / nullif((select count(distinct session_id) from grafana.story_events
                              where event_name = 'STORY_STARTED' and traffic_type = 'BETA' and $__timeFilter(occurred_at)), 0), 3) as "1회당"
      SQL
      defaults    = { unit = "currencyUSD", decimals = 3, noValue = "-" }
      options     = local.this_vs_prev
      pos         = { x = 20, y = 0, w = 4, h = 5 }
    }
    f_daily_cost = {
      title       = "하루 비용 (서비스별)"
      description = "OpenRouter는 UTC 날짜별 사용액, 구글은 실제 청구액(미국 태평양 날짜)이고 청구가 아직 없는 날은 음성 추정 비용. 기록은 10/25부터."
      type        = "timeseries"
      format      = "time_series"
      sql         = <<-SQL
        select (usage_date::timestamp at time zone 'UTC') as time, 'OpenRouter (대화·분석)' as metric, spend_usd as value
        from grafana.openrouter_cost_daily where $__timeFilter(usage_date::timestamp at time zone 'UTC')
        union all
        select (usage_date::timestamp at time zone 'Asia/Seoul'), '구글 (' || basis || ')', cost_usd
        from grafana.google_cost_daily where $__timeFilter(usage_date::timestamp at time zone 'Asia/Seoul')
        union all
        select (usage_date::timestamp at time zone 'Asia/Seoul'), 'Higgsfield 실시간 삽화 (추정)', est_cost_usd
        from grafana.higgsfield_cost_daily where $__timeFilter(usage_date::timestamp at time zone 'Asia/Seoul')
        order by 1
      SQL
      defaults    = { unit = "currencyUSD", decimals = 2 }
      custom      = local.stacked_bars
      pos         = { x = 0, y = 5, w = 14, h = 9 }
    }
    g_tts_daily = {
      title       = "큐돌이 음성 하루 길이"
      description = "실제로 들려준 음성 길이(분, 한국 날짜)."
      type        = "timeseries"
      format      = "time_series"
      sql         = <<-SQL
        select (usage_date::timestamp at time zone 'Asia/Seoul') as time, '음성 길이(분)' as metric, round(audio_seconds / 60.0, 1) as value
        from grafana.tts_audio_daily where $__timeFilter(usage_date::timestamp at time zone 'Asia/Seoul')
        order by 1
      SQL
      custom      = { drawStyle = "line", fillOpacity = 10, showPoints = "always" }
      pos         = { x = 14, y = 5, w = 10, h = 9 }
    }
    h_prices = {
      title       = "단가표"
      description = "추정 단가는 source에 '추정'으로 표시. 가격표를 확인하면 운영 DB finops_unit_price만 고치면 된다."
      type        = "table"
      sql         = "select provider as \"서비스\", unit as \"단위\", usd_per_unit as \"달러/단위\", source as \"근거\", updated_at as \"고친 때\" from grafana.finops_unit_price order by 1, 2"
      pos         = { x = 0, y = 14, w = 12, h = 7 }
    }
    i_gcp_sku = {
      title       = "구글 청구 내역 (기간 안, 서비스·항목별)"
      description = "구글 클라우드 실제 청구액(크레딧 뺀 순비용). 결제 계정의 BigQuery 내보내기를 6시간마다 가져온다 - 하루 정도 늦다."
      type        = "table"
      sql         = <<-SQL
        select service as "서비스", sku as "항목", round(sum(cost_usd), 4) as "비용"
        from grafana.gcp_cost_daily
        where usage_date between ($__timeFrom()::timestamptz at time zone 'America/Los_Angeles')::date and ($__timeTo()::timestamptz at time zone 'America/Los_Angeles')::date
        group by 1, 2 having round(sum(cost_usd), 4) <> 0 order by 3 desc
      SQL
      overrides   = [{ matcher = { id = "byName", options = "비용" }, properties = [{ id = "unit", value = "currencyUSD" }, { id = "decimals", value = 4 }] }]
      pos         = { x = 12, y = 14, w = 12, h = 7 }
    }
    j_month_total = {
      title       = "이번 달 전체 (지금까지)"
      description = "OpenRouter(UTC 달) + 구글(실제, 없는 날은 추정) + Higgsfield 삽화(추정) + 고정 월 요금(입력한 것만)."
      type        = "stat"
      sql         = <<-SQL
        select round(coalesce((select usage_monthly_usd from grafana.openrouter_latest), 0)
             + coalesce((select sum(cost_usd) from grafana.google_cost_daily where usage_date >= date_trunc('month', now() at time zone 'Asia/Seoul')::date), 0)
             + coalesce((select sum(est_cost_usd) from grafana.higgsfield_cost_daily where usage_date >= date_trunc('month', now() at time zone 'Asia/Seoul')::date), 0)
             + coalesce((select sum(usd_per_month) from grafana.finops_fixed_monthly), 0), 2) as "이번 달"
      SQL
      defaults    = { unit = "currencyUSD", decimals = 2, noValue = "-" }
      pos         = { x = 0, y = 21, w = 6, h = 5 }
    }
    l_higgsfield = {
      title       = "Higgsfield 실시간 삽화 이번 달 (추정)"
      description = "아이 말로 새로 그린 그림 수(성공만) × 장당 단가(추정, 단가표). 잔액·사용 내역 API가 없어 콘솔에서 맞춰 본다."
      type        = "stat"
      sql         = "select coalesce(sum(images), 0) as \"그림\", round(coalesce(sum(est_cost_usd), 0), 2) as \"추정 비용\" from grafana.higgsfield_cost_daily where usage_date >= date_trunc('month', now() at time zone 'Asia/Seoul')::date"
      overrides   = [{ matcher = { id = "byName", options = "추정 비용" }, properties = [{ id = "unit", value = "currencyUSD" }, { id = "decimals", value = 2 }] }]
      pos         = { x = 6, y = 21, w = 9, h = 5 }
    }
    m_fixed = {
      title       = "고정 월 요금 (직접 입력)"
      description = "플랜 요금처럼 매달 같은 돈. 운영 DB finops_fixed_monthly에서 고친다 - 비어 있으면 '입력 필요'."
      type        = "table"
      sql         = "select provider as \"서비스\", coalesce(usd_per_month::text, '입력 필요') as \"달러/월\", note as \"메모\" from grafana.finops_fixed_monthly order by 1"
      pos         = { x = 15, y = 21, w = 9, h = 5 }
    }
    o_per_read = {
      title       = "완독 1편당 이용 비용"
      description = "기간 안 (OpenRouter + 구글 + Higgsfield 삽화 추정) ÷ 완독 편수. 완독 1편 = 통계 세션·동화 버전·한국 날짜로 한 번만 센 완주(운영 전체, 팀 QA 포함). 완주 못 한 체험과 개발 서버·디스코드 봇의 LLM 사용도 분자에 들어가 실제보다 크게(상한으로) 나온다."
      type        = "stat"
      sql         = <<-SQL
        select round(((select coalesce(sum(spend_usd), 0) from grafana.openrouter_cost_daily where ${local.finops_utc_days})
                    + (select coalesce(sum(cost_usd), 0) from grafana.google_cost_daily where ${local.finops_kst_days})
                    + (select coalesce(sum(est_cost_usd), 0) from grafana.higgsfield_cost_daily where ${local.finops_kst_days}))
                    / nullif((select ${local.finops_reads} from grafana.story_events where event_name = 'STORY_COMPLETED' and $__timeFilter(occurred_at)), 0), 3) as "완독 1편당",
               (select ${local.finops_reads} from grafana.story_events where event_name = 'STORY_COMPLETED' and $__timeFilter(occurred_at)) as "완독 편수"
      SQL
      overrides   = [{ matcher = { id = "byName", options = "완독 1편당" }, properties = [{ id = "unit", value = "currencyUSD" }, { id = "decimals", value = 3 }, { id = "noValue", value = "-" }] }]
      options     = local.this_vs_prev
      pos         = { x = 0, y = 30, w = 6, h = 7 }
    }
    p_per_read_items = {
      title       = "완독 1편당 이용 비용 (항목별)"
      description = "나눠 계산 = 항목별 기간 비용 ÷ 완독 편수(운영 전체). 실측 = 실제 이용자(BETA) 완독 세션에서 큐돌이가 실제로 말한 음성 길이 ÷ 그 완독 편수 × 단가표 단가. LLM과 그림은 호출이 세션에 이어져 있지 않아 실측이 없다."
      type        = "table"
      sql         = <<-SQL
        with r as (
          select ${local.finops_reads} as n
          from grafana.story_events where event_name = 'STORY_COMPLETED' and $__timeFilter(occurred_at)),
        b as (
          select session_id, ${local.finops_reads} as n
          from grafana.story_events where event_name = 'STORY_COMPLETED' and traffic_type = 'BETA' and $__timeFilter(occurred_at)
          group by 1),
        v as (
          select sum(e.audio_ms) / 1000.0 / nullif((select sum(n) from b), 0) as secs
          from grafana.story_events e
          where e.event_name = 'DIALOGUE_STEP' and e.turn_kind = 'VOICE_DONE' and $__timeFilter(e.occurred_at)
            and e.session_id in (select session_id from b)),
        c as (
          select '1 대화·리포트 분석 LLM (OpenRouter)' as item,
                 (select coalesce(sum(spend_usd), 0) from grafana.openrouter_cost_daily where ${local.finops_utc_days}) as cost,
                 null::numeric as measured, null::numeric as secs,
                 '키 하나를 개발 서버·디스코드 봇과 같이 써서 크게 나온다' as note
          union all
          select '2 큐돌이 음성 (구글)',
                 (select coalesce(sum(cost_usd), 0) from grafana.google_cost_daily where ${local.finops_kst_days}),
                 (select v.secs * p.usd_per_unit from v, grafana.finops_unit_price p where p.provider = 'gemini-tts' and p.unit = 'audio_second'),
                 (select v.secs from v),
                 '나눠 계산은 구글 청구액 전체(낭독 다시 만들기 포함)'
          union all
          select '3 독후활동 그림 (Higgsfield, 추정)',
                 (select coalesce(sum(est_cost_usd), 0) from grafana.higgsfield_cost_daily where ${local.finops_kst_days}),
                 null, null,
                 '그린 장수 × 장당 추정 단가'
        )
        select item as "항목", round(cost, 2) as "기간 비용", round(cost / nullif(r.n, 0), 3) as "완독 1편당 (나눠 계산)",
               round(measured, 4) as "완독 1편당 (실측)", round(secs, 0) as "실측 음성 길이(초)", note as "참고"
        from c, r
        union all
        select '합계', round(sum(cost), 2), round(sum(cost) / nullif(max(r.n), 0), 3), null, null, '완독 ' || max(r.n) || '편 기준'
        from c, r
        order by 1
      SQL
      overrides = [
        { matcher = { id = "byRegexp", options = "^(기간 비용|완독 1편당 \\(나눠 계산\\))$" }, properties = [{ id = "unit", value = "currencyUSD" }, { id = "decimals", value = 3 }, { id = "noValue", value = "-" }] },
        { matcher = { id = "byName", options = "완독 1편당 (실측)" }, properties = [{ id = "unit", value = "currencyUSD" }, { id = "decimals", value = 4 }, { id = "noValue", value = "-" }] },
        { matcher = { id = "byName", options = "실측 음성 길이(초)" }, properties = [{ id = "noValue", value = "-" }] },
      ]
      pos = { x = 6, y = 30, w = 18, h = 7 }
    }
  }
}

resource "grafana_dashboard" "finops" {
  count  = local.postgres_enabled ? 1 : 0
  folder = grafana_folder.ops.uid
  config_json = jsonencode({
    uid           = "qstory-finops"
    title         = "Q-Story 비용"
    description   = "AI 서비스 비용 - OpenRouter 잔액·이번 달·월말 예상, 구글(큐돌이 음성) 청구액과 음성 길이, 체험 1회당 비용, 완독 1편당 이용 비용."
    tags          = ["qstory", "finops", "cost"]
    timezone      = "Asia/Seoul"
    schemaVersion = 39
    time          = { from = "now-30d", to = "now" }
    panels = concat([{
      id      = 100
      type    = "text"
      title   = "동화 제작 비용"
      gridPos = { x = 0, y = 26, w = 24, h = 4 }
      options = { mode = "markdown", content = local.finops_production_notice }
      }], [for index, key in keys(local.finops_queries) : {
      id          = index + 1
      type        = local.finops_queries[key].type
      title       = local.finops_queries[key].title
      description = local.finops_queries[key].description
      datasource  = local.pg
      gridPos     = local.finops_queries[key].pos
      options     = try(local.finops_queries[key].options, {})
      fieldConfig = {
        defaults  = merge({ noValue = "0", custom = try(local.finops_queries[key].custom, {}) }, try(local.finops_queries[key].defaults, {}))
        overrides = try(local.finops_queries[key].overrides, [])
      }
      targets = [{
        refId      = "A"
        datasource = local.pg
        rawQuery   = true
        editorMode = "code"
        format     = try(local.finops_queries[key].format, "table")
        rawSql     = local.finops_queries[key].sql
      }]
    }])
  })
}
