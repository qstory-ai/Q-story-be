resource "grafana_folder" "alerting" {
  title = "qstory-backend"
}

# 운영·영업 PM이 보는 대시보드(사용자 응답·유입 → 전환·대화 품질). 조직 Viewer는 이 폴더만 본다.
resource "grafana_folder" "ops" {
  title = "Q-Story 운영·영업"
}

# 이름·이메일·전화가 나오는 대시보드(dashboards_contacts.tf)만 둔다. 조직 Admin만 본다.
resource "grafana_folder" "ops_contacts" {
  title = "Q-Story 연락처(관리자 전용)"
}

# 백엔드 상태·UT 회차(아이 발화 원문)·에러 로그는 개발만 - 조직 Viewer 권한을 뺀다.
# 권한은 이 목록이 전부다(authoritative). 조직 Admin(Terraform 서비스 계정 포함)은 폴더 권한과 관계없이 들어온다.
resource "grafana_folder_permission" "alerting" {
  folder_uid = grafana_folder.alerting.uid
  permissions {
    role       = "Editor"
    permission = "Edit"
  }
}

resource "grafana_folder_permission" "ops" {
  folder_uid = grafana_folder.ops.uid
  permissions {
    role       = "Editor"
    permission = "Edit"
  }
  permissions {
    role       = "Viewer"
    permission = "View"
  }
}

# 역할 권한을 하나도 주지 않는다. Viewer·Editor는 폴더도, 안의 대시보드도 못 본다.
# 조직 Admin은 폴더 권한과 관계없이 들어온다. 한 사람에게만 열어 줄 때는 역할(Viewer·Editor) 대신 그 사람만 여기에 넣는다.
resource "grafana_folder_permission" "ops_contacts" {
  folder_uid = grafana_folder.ops_contacts.uid
}
