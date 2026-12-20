# 초기 세션 인증 설계 기록

> 2026-12 토큰 인증으로 바꾸기 전의 설계 기록이다. 지금 운영 중인 방식은 [세션에서 토큰 인증으로 전환 설계](../conception/040_msa_transition/02_token.md)를 본다. 이 문서는 처음에 왜 세션을 골랐고 무엇을 고민했는지 남겨 둔 것이다.

Snowthing은 사용자 경험(UX) 최우선과 데이터 무결성 및 보안성을 수호하기 위해 다음과 같은 핵심 아키텍처 설계를 선택하였습니다.

```mermaid
sequenceDiagram
    autonumber
    actor User as 👤 사용자 (Browser)
    participant Client as 💻 Next.js (Port 3000)
    participant Server as ⚙️ Spring Boot (Port 8080)
    participant Session as 🧠 Tomcat Session Manager

    Note over User, Server: 1. 비회원 접속 & 회원가입/로그인 시도
    User->>Client: 폼 입력 (이메일, 비밀번호, N:M 체크박스)
    Client->>Server: POST /api/auth/login (with credentials: 'include')
    
    Note over Server: 2. 비밀번호 정밀 정규식 & BCrypt 해시 검증
    Server->>Server: passwordEncoder.matches(raw, encoded)
    
    Note over Server, Session: 3. 세션 고정 방어 (Session Fixation Defense)
    Server->>Session: request.changeSessionId() 호출! (세션 식별자 교체)
    Session-->>Server: 신규 32자리 JSESSIONID 발급 (기존 스키장/성향 검색 필터 세션 데이터 유지)
    
    Server-->>Client: 신규 세션 쿠키 발급 (JSESSIONID, HttpOnly, SameSite=Lax)
    Client-->>User: 로그인 성공 (메인 프로필 대시보드 전환)

    Note over User, Server: 4. 인증된 API 요청 (프로필 조회/수정)
    User->>Client: 프로필 수정 클릭 (PUT /api/members/me)
    Client->>Server: PUT /api/members/me (Cookie: JSESSIONID=A1B2...)
    Server->>Session: JSESSIONID 세션 검증 & SecurityContext 복원
    Server-->>Client: 200 OK (수정된 프로필 & N:M 태그 칩 반환)

    Note over User, Server: 5. 세션 로그아웃 (3단계 소멸 프로세스)
    User->>Client: 로그아웃 버튼 클릭
    Client->>Server: POST /api/auth/logout
    Server->>Server: 1) ThreadLocal.clearContext() 청소
    Server->>Session: 2) session.invalidate() 톰캣 세션 파기
    Server-->>Client: 3) JSESSIONID 쿠키 만료 응답 (Max-Age=0)
```

---

### 아키텍처 고민 및 기술적 의사결정

#### 1. 공통 엔티티와 JPA Auditing (`@EnableJpaAuditing`) 도입

`createdAt`, `updatedAt` 컬럼은 회원가입, 게시글, 댓글 등 시스템 전체 도메인에서 공통으로 사용됩니다. 기존에는 애플리케이션 레벨에서 직접 `set`을 호출하거나 DB 레벨의 `sysdate`를 이용하려 했으나 여러 트레이드오프가 존재했습니다.

1. **애플리케이션 수동 주입 방식**: 엔티티마다 시간 생성 코드가 중복되고, 개발자의 실수로 `null`이 들어갈 위험이 있습니다.
2. **DB 레벨 `sysdate` 주입 방식**: JPA 1차 캐시 메모리에 올라간 엔티티 객체는 두 필드를 `null`로 가지고 있어, 회원가입 직후 응답 DTO를 반환할 때 시간이 `null`로 출력되는 **1차 캐시 메모리 ↔ DB 간 데이터 불일치**가 발생합니다.

- **해결 방안**: `BaseTimeEntity` 공통 추상 엔티티를 작성하고 JPA 영속성 라이프사이클 이벤트를 감시하는 `AuditingEntityListener`를 적용했습니다.  
  SQL 패킷이 DB로 넘어가기 바로 전 **자바 메모리 객체의 두 필드에 현재 시각을 먼저 채워 넣도록 처리**하여 코드 중복과 1차 캐시 데이터 불일치를 동시에 해결했습니다.

---

#### 2. 단일 세션 제한 ➔ 다중 디바이스 지원 및 30일 Remember-Me 슬라이딩 세션

초기에는 온라인 게임이나 은행 앱처럼 계정 도용 방지를 위해 하나의 세션만 허용하는 단일 세션을 구상했으나, 본 커뮤니티의 특성에 맞춰 **유저의 이탈률을 낮추고 장시간 체류하도록 만드는 것**이 서비스의 핵심 목표였습니다.

- **정책 비교 및 선택**:
  1. **단일 세션 + 짧은 만료시간 (초기안)**: 모바일/웹 동시 접속이 불가능하여 유저 경험(UX)이 저하되고 재로그인 스트레스가 증가함.
  2. **무제한 세션 (대안)**: 로그인 유저가 늘어날수록 서버 메모리(RAM)에 세션 객체가 누적되어 **OutOfMemory(OOM)로 인한 서버 다운** 위험 발생.
  3. **[선택] 다중 세션 지원 + 슬라이딩 세션 + Remember-Me (30일)**:
     - **기본 세션 1시간**: 활동 중인 유저는 세션 만료시간이 지속적으로 연장(Sliding Session)되어 끊김 없는 연속적인 경험 제공.
     - **Remember-Me (30일)**: 로그인 시 체크박스를 선택한 유저에게 30일 장기 세션을 부여하여 이용 편리성 확보.
     - **메모리 보호**: 30일 동안 활동이 전혀 없는 만료된 세션은 서블릿 컨테이너가 메모리에서 즉시 파기(Garbage Collection)하도록 구성하여 메모리 고갈 방지.

---

#### 3. 세션 고정 공격(Session Fixation Attack) 방어 메커니즘

로그인 성공 시 단순 기본 세션 발급만 수행하면, 로그인 전 해커가 유저 브라우저에 미리 심어둔 비회원 세션 ID가 로그인 시 유저의 권한 세션으로 그대로 승격되어 **공격자가 유저의 로그인 권한을 훔쳐내는 세션 탈취(Session Hijacking)** 위협에 무방비로 노출됩니다.

- **해결 방안**: 로그인 성공 직후 Spring Security의 `request.changeSessionId()`를 명시적으로 호출합니다.  
  기존 세션에 보관되어 있던 속성 데이터(장바구니 등)는 메모리 상에서 100% 보존하면서, 클라이언트 브라우저로 내려주는 **세션 식별자 키(`JSESSIONID`)만을 32자리 새 난수로 즉시 재발급**하여 공격자의 이전 세션 ID를 물리적으로 완전히 무효화시켰습니다.

