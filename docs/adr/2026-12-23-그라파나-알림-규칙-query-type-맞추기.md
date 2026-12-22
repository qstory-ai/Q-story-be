# 그라파나 알림 규칙 query_type 맞추기

## 상태

채택

## 맥락

`grafana_rule_group.backend_failures`가 `ops/grafana-alerting`을 바꿀 때마다 "수정됨"으로 잡혔다.
12-22 main apply 로그(Actions run 51038235931)를 보면 규칙 19개 모두 같은 칸 하나만 바뀌었다.

- `data A`의 `query_type = "range" -> null`

Grafana는 저장할 때 model 안의 `queryType: "range"`를 보고 `query_type`을 채운다.
코드에는 이 칸이 없어서 terraform이 매번 지우려 하고, Grafana는 다시 채운다.
그래서 코드와 실제 상태가 계속 어긋나 보였다. 알림 동작 자체는 그대로였다.

## 결정

- `data A`에 `query_type = "range"`를 적어 Grafana가 저장하는 값과 같게 한다
- model 안의 `queryType`도 그대로 둔다. 둘이 같은 값이다

## 작업 내용

- `ops/grafana-alerting/alert_rules.tf`: `backend_failures` 규칙의 `data A`에 `query_type` 추가와 이유 주석

## 확인 방법

- `terraform fmt -check` 통과
- cloud 백엔드를 뺀 복사본에서 `terraform init -backend=false`, `terraform validate` 통과
- 이 PR의 grafana-alerting plan 로그에서 `backend_failures`에 `query_type` 변경이 없는지 본다
- main 반영 뒤 다음 apply부터 `backend_failures`가 변경 목록에 안 나오면 끝이다

## 영향

- 알림 조건, 임계값, 연락처는 안 바뀐다
- 대시보드 3개(finops, growth, user_responses)도 apply마다 수정으로 잡히지만 이번 범위가 아니다
- 되돌리려면 이 PR을 revert 한다
