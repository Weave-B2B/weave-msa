# G 파트 API 수동 테스트 안내

백엔드가 `http://localhost:8080`에서 실행 중이고 Google 로그인이 완료된 상태를 전제로 한다. `<...>` 형태의 값은 실제 로그인 응답/DB에서 얻은 값으로 바꾼다. 토큰 문자열 자체를 팀 채팅이나 문서에 올리지 않는다.

## 1. G-07 내 정보

```bash
curl -i http://localhost:8080/api/v1/users/me \
  -H "Authorization: Bearer <ACCESS_TOKEN>"
```

기대 결과: `200 OK`, `user`와 `companies` 배열이 반환된다.

## 2. G-18 회사 구성원 조회

```bash
curl -i "http://localhost:8080/api/v1/companies/<COMPANY_ID>/members?role=PM" \
  -H "Authorization: Bearer <ACCESS_TOKEN>"
```

기대 결과: `200 OK` 및 구성원 배열. 회사 구성원 읽기 권한이 없는 역할은 `403`을 반환한다.

## 3. G-19 회사 구성원 초대 레코드 생성

```bash
curl -i -X POST "http://localhost:8080/api/v1/companies/<COMPANY_ID>/members" \
  -H "Authorization: Bearer <ACCESS_TOKEN>" \
  -H "Content-Type: application/json" \
  -d '{"memberName":"테스트 사용자","memberEmail":"test-user@example.com","memberRole":"MEMBER","canApprove":false}'
```

기대 결과: `201 Created`; 응답에서 `companyMemberId`를 보관한다. 이 API는 DB에 초대 정보를 저장할 뿐 실제 이메일은 보내지 않는다.

## 4. G-20 회사 구성원 정보 변경

```bash
curl -i -X PATCH "http://localhost:8080/api/v1/companies/<COMPANY_ID>/members/<COMPANY_MEMBER_ID>" \
  -H "Authorization: Bearer <ACCESS_TOKEN>" \
  -H "Content-Type: application/json" \
  -d '{"memberRole":"PM","canApprove":true}'
```

기대 결과: `200 OK`. 관리자 역할, 기존 소속 및 대상 ID가 정확해야 한다. OWNER/ADMIN/COMPANY_ADMIN 권한 부여는 OWNER에게만 허용한다(초기 정책).

## 5. G-21 역할별 권한

```bash
curl -i "http://localhost:8080/api/v1/roles/PM/permissions" \
  -H "Authorization: Bearer <ACCESS_TOKEN>"
```

기대 결과: `200 OK`, 역할과 허용 행동 배열. 현재 매핑은 팀 정책 확정 전의 초기값이다.

## 6. G-08 프로젝트 구성원 조회

```bash
curl -i "http://localhost:8080/api/v1/projects/<PROJECT_ID>/members" \
  -H "Authorization: Bearer <ACCESS_TOKEN>"
```

기대 결과: `200 OK` 및 활성 프로젝트 구성원 배열. 프로젝트 구성원 또는 회사 관리자 권한이 필요하다.

## 7. G-09 프로젝트 구성원 추가

`companyMemberId`는 같은 회사에 이미 존재하고 `ACTIVE` 상태인 회사 구성원 ID여야 한다.

```bash
curl -i -X POST "http://localhost:8080/api/v1/projects/<PROJECT_ID>/members" \
  -H "Authorization: Bearer <ACCESS_TOKEN>" \
  -H "Content-Type: application/json" \
  -d '{"companyMemberId":"<COMPANY_MEMBER_ID>","projectRole":"MEMBER"}'
```

기대 결과: `201 Created`. 동일 구성원이 이미 활성 상태면 `409 Conflict`이다.

## 8. G-10 프로젝트 구성원 제거

```bash
curl -i -X DELETE "http://localhost:8080/api/v1/projects/<PROJECT_ID>/members/<PROJECT_MEMBER_ID>" \
  -H "Authorization: Bearer <ACCESS_TOKEN>"
```

기대 결과: `204 No Content`. 실제 행을 삭제하지 않고 `removed_at`을 기록한다.

## 9. G-01 감사 이력

```bash
curl -i "http://localhost:8080/api/v1/companies/<COMPANY_ID>/audit-events?page=0&size=20" \
  -H "Authorization: Bearer <ACCESS_TOKEN>"
```

기대 결과: 페이지 형태의 이벤트 결과. 감사 이력 조회는 초기 구현에서 OWNER/ADMIN/COMPANY_ADMIN으로 제한한다.

## 10. G-02 대상별 변경 이력

```bash
curl -i "http://localhost:8080/api/v1/companies/<COMPANY_ID>/audit-events/targets/COMPANY_MEMBER/<COMPANY_MEMBER_ID>" \
  -H "Authorization: Bearer <ACCESS_TOKEN>"
```

G-19/G-20/G-09/G-10을 수행한 후 관련 target ID로 조회한다.

## 데이터가 없는 경우

로그인 응답에 회사 또는 프로젝트가 없다면 G-08~G-10은 테스트할 실제 ID가 없을 수 있다. 관리자 소속, 회사 구성원, 프로젝트 데이터는 팀에서 승인한 개발용 데이터로 준비한다. 개발 목적이라도 임의의 관리자 권한을 기존 계정에 부여하지 않는다.
