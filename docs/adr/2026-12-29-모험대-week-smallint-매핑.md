# 모험대 week 컬럼 smallint 매핑

## 상태

채택

## 맥락

12-29 릴리스(#416)를 main에 올린 뒤 운영 서버 새 컨테이너가 뜨지 않았다.
로그에 이런 줄이 남았다.

    Schema-validation: wrong column type encountered in column [week] in table [winter_adventure_report];
    found [int2 (Types#SMALLINT)], but expecting [integer (Types#INTEGER)]

196·198 마이그레이션은 week를 smallint로 만든다.
엔티티는 `int week`에 별다른 표시가 없어서 Hibernate가 integer를 기대한다.
ddl-auto가 validate라 부팅 때 이 차이로 멈춘다.
자동 배포가 300초 뒤 예전 컨테이너로 되돌려서 서비스는 멈추지 않았다.
dev도 #414 뒤로 같은 이유로 배포가 보류돼 있었다.
CI에는 실제 DB로 부팅하는 테스트가 없어서 미리 잡지 못했다.

## 결정

- 컬럼은 그대로 두고 엔티티를 DB에 맞춘다. 마이그레이션은 이미 dev·prod에 적용됐을 수 있어서 고치지 않는다.
- week에 `@JdbcTypeCode(SqlTypes.SMALLINT)`를 붙인다. 자바 쪽 타입은 int 그대로다.
- winter_adventure_step.step은 text 컬럼이다. WinterOrder처럼 `columnDefinition = "text"`를 적어 둔다.

## 작업 내용

- WinterAdventureStep: week에 SMALLINT, step에 columnDefinition text
- WinterAdventureReport: week에 SMALLINT

## 확인 방법

- ./gradlew test --tests '*WinterAdventure*' 통과
- develop 머지 뒤 dev 자동 배포가 새 컨테이너로 넘어가는지, journalctl에 Schema-validation 줄이 없는지 본다.
- 같은 수정을 main에 올리고 운영 서버에서도 같은 것을 본다.

## 영향

- 다른 컬럼은 손대지 않는다.
- 실제 DB로 부팅해 보는 CI 단계가 없어서 같은 종류의 실수가 또 날 수 있다. 남은 일로 둔다.
