# JWT RS256·JWKS 운영 절차

Access 토큰의 issuer, subject, jti, email, sid, token_type, iat, exp와 60~86400초 TTL 규칙은 유지한다. 개인키와 공개키만 교체한다.

## 설정

| 설정 | 환경 변수 | 의미 |
|---|---|---|
| `app.security.jwt.rsa.private-key` | `APP_JWT_RSA_PRIVATE_KEY` | identity의 PKCS#8 PEM 개인키 |
| `app.security.jwt.rsa.key-id` | `APP_JWT_RSA_KEY_ID` | 현재 키의 `kid`; 개인키와 함께 필수 |
| `app.security.jwt.rsa.previous-public-keys` | `APP_JWT_RSA_PREVIOUS_PUBLIC_KEYS` | `kid=Base64(X.509 DER 공개키)`를 쉼표로 구분 |
| `app.security.jwt.jwk-set-uri` | `APP_JWT_JWK_SET_URI` | 다른 서비스가 읽을 JWKS 주소 |
| `app.security.jwt.secret-base64` | `APP_JWT_SECRET_BASE64` | 전환 중 HS256 병행 키 |

키는 저장소에 넣지 말고 Secrets Manager에서 ExternalSecret으로 주입한다. 생성 예:

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out /tmp/weave-jwt-private.pem
openssl rsa -in /tmp/weave-jwt-private.pem -pubout -out /tmp/weave-jwt-public.pem
# 공개키 환경 변수 값: 현재 공개키 DER를 Base64로 인코딩한 값
openssl pkey -pubin -in /tmp/weave-jwt-public.pem -outform DER | openssl base64 -A
```

## 전환과 로테이션

1. identity에 RSA 개인키와 `kid`를 추가하고, 각 서비스에 JWKS 주소를 설정한다. identity는 RS256을 발급하며 서비스는 JWKS와 HS256을 병행한다.
2. 기존 HS256 access 토큰의 최대 TTL(현재 기본 3600초)이 지난 뒤 모든 서비스에서 `APP_JWT_SECRET_BASE64`를 제거한다.
3. 로테이션 시 새 키를 추가하고 새 `kid`로 서명한다. 기존 공개키는 `previous-public-keys`와 JWKS에 남긴다. 기존 토큰이 만료된 뒤 이전 키를 제거한다.

Nimbus의 JWKS decoder가 `kid`를 선택하고 공개키를 캐시한다. 캐시 정책은 Nimbus 기본값을 사용하며, 운영에서 즉시 폐기해야 하는 키는 새 배포로 이전 키를 제거한다. JWKS 경로는 Ingress에서 외부 경로로 열지 않고 내부망에서만 노출한다.
