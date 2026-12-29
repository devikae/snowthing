# 게시판(Post) 도메인 설계와 기술적 의사결정

게시판은 Snowthing에서 가장 자주 읽히는 도메인이다. 그래서 단순 CRUD로만 만들지 않고, 목록 조회 비용, 익명 글 권한, 삭제 정책, 이미지 첨부 상태까지 같이 맞춰서 설계했다.

### 1) 게시글 도메인 구조

게시글의 중심 엔티티는 `Post`다. `Post` 하나가 제목, 본문, 작성 IP, 조회수, 댓글 수, 추천/비추천 수, 삭제 여부, 상태값을 가진다.

주변 엔티티는 역할을 나눠서 붙였다.

- `PostCategory`: 자유게시판, 익명 게시판, 장비 Q&A, 리조트 맛집 같은 게시판 종류를 담당한다.
- `PostImage`: 게시글 첨부 이미지를 1:N으로 저장한다. 이미지는 여러 장이 가능하고 `sortOrder`로 표시 순서를 가진다.
- `PostReaction`: 추천/비추천 이력을 저장한다. 로그인 사용자의 추천/비추천과 비로그인 사용자의 익명 추천/비추천을 둘 다 처리하기 위해 회원 ID 또는 `anonymous_voter_id` 쿠키 값을 기준으로 구분한다.
- `Comment`: 게시글 하위 댓글/대댓글을 담당한다.
- `Member`: 로그인 회원이 작성한 게시글의 작성자 정보다.

외부 API에서는 DB PK인 `post_id`를 그대로 노출하지 않고 `publicId`를 사용한다. 내부 PK는 조인과 인덱스에 쓰고, 외부 식별자는 URL과 API 응답에 쓰는 식으로 책임을 나눴다. 이렇게 해두면 사용자가 URL 숫자를 바꿔가며 내부 데이터 개수를 추측하는 문제도 줄일 수 있다.

### 2) 회원과 게시글의 연관관계

회원과 게시글은 `Member 1 : N Post` 관계다. 한 명의 회원은 여러 글을 쓸 수 있고, 하나의 회원 글은 한 명의 작성자를 가진다.

코드에서는 `Post.member`를 `@ManyToOne(fetch = FetchType.LAZY)`로 둔다. 게시글 목록을 볼 때마다 회원 엔티티 전체가 항상 필요한 것은 아니기 때문에 기본은 LAZY로 둔 것이다. 필요한 화면에서는 fetch join이나 DTO projection으로 필요한 작성자 정보만 가져온다.

다만 `member_id`는 nullable이다. 이유는 익명 게시판 때문이다.

- 로그인 회원 글: `member_id`가 있다.
- 로그인 회원이 익명으로 쓴 글: `member_id`를 남길 수 있고, 화면에서는 익명으로 마스킹한다.
- 비로그인 익명 글: `member_id`가 없다. 대신 작성 IP와 익명 비밀번호 해시로 수정/삭제 권한을 검증한다.

이 구조의 대가는 권한 검증이 조금 복잡해진다는 점이다. 그래서 수정/삭제 시 단순히 `member_id`만 보는 것이 아니라, 회원 글인지 익명 글인지 먼저 나눈 뒤 각각 다른 검증 로직을 탄다.

### 3) 게시글 상태와 유형

게시글 상태는 `PostStatus`로 관리한다.

- `NORMAL`: 정상 글이다. 목록과 상세 조회 대상이다.
- `DELETED`: 작성자 또는 관리자에 의해 삭제된 글이다. 현재는 Soft Delete 결과 상태로 사용한다.
- `BLOCKED`: 관리자가 부적절한 글을 차단한 상태다.
- `HIDDEN`: 비공개나 숨김 처리가 필요한 상태를 위해 분리해둔 값이다.
- `DRAFT`: 임시 저장을 고려한 상태값이다.
- `TEMPORARY_HOLD`: 신고 임시조치로 잠시 가려 둔 상태다. 관리자가 신고 처리 화면에서 되돌리거나 숨긴다.

게시글 유형은 상태가 아니라 카테고리다. `PostCategory.code`로 구분한다.

- `NOTICE`: 공지사항
- `FREE`: 자유게시판
- `ANONYMOUS`: 익명 게시판
- `QNA`: 질문게시판
- `FOOD`: 리조트 맛집
- `CREW`: 동호회 모집
- `SEASON_ROOM`: 시즌방 모집
- `INQUIRY`: 1:1 문의 (작성자와 관리자만 본다)
- `MARKET`, `CARPOOL`: 중고장터와 카풀. 게시글 테이블을 같이 쓰지만 목록과 상세는 전용 화면과 API를 쓴다.

상태와 유형을 섞지 않은 이유는 역할이 다르기 때문이다. `NORMAL`, `DELETED`는 글의 현재 처리 상태이고, `FREE`, `ANONYMOUS`는 글이 속한 게시판이다. 이 둘을 같은 enum으로 합치면 “익명 게시판에 있는 삭제된 글” 같은 상태를 표현하기가 지저분해진다.

### 4) 목록/상세 응답을 분리한 이유

목록 응답과 상세 응답은 일부러 나눴다.

목록에서는 사용자가 글을 고르는 데 필요한 정보만 있으면 된다. 그래서 `PostListResponse`에는 `publicId`, `categoryName`, `title`, `writerNickname`, `thumbnailImageUrl`, `hasImage`, `viewCount`, `commentCount`, `likeCount`, `status`, `createdAt` 같은 목록용 필드만 둔다.

상세에서는 본문과 이미지 전체가 필요하다. 그래서 `PostDetailResponse`에는 `content`, `images`, `writer`, `isAnonymous` 같은 상세 화면용 필드를 포함한다.

이렇게 나눈 이유는 간단하다. 목록 20개를 보여주는데 본문 전체와 이미지 배열까지 같이 가져오면, 사용자가 클릭하지도 않은 글의 데이터를 매번 읽고 내려주게 된다. 게시글 수가 늘수록 DB I/O와 응답 크기가 같이 커진다.

그래서 목록은 가볍게, 상세는 필요한 만큼만 가져오게 했다. 최근 이미지 뱃지도 같은 흐름이다. 목록에서 이미지가 있는지 표시하려고 매번 `post_image`를 조인하지 않고, `Post.hasImage`에 첨부 여부를 역정규화해둔다. 대신 작성/수정 시 `Post.replaceImages()`에서 이미지 목록과 `hasImage`를 같이 맞춰 데이터가 틀어지지 않게 했다.

### 5) 페이지네이션과 정렬 기준

현재 게시글 목록은 웹 화면 기준으로 offset pagination을 지원한다. `page`, `size`를 받아서 원하는 페이지를 조회하는 방식이다.

정렬 기준은 `createdAt DESC`, `id DESC`다.

`createdAt`만 쓰지 않고 `id`를 같이 둔 이유는 같은 시각에 여러 글이 들어올 수 있기 때문이다. 정렬 기준이 하나뿐이면 같은 `createdAt` 값을 가진 글들의 순서가 DB 실행 계획에 따라 흔들릴 수 있다. 그래서 최신 작성일을 먼저 보고, 같은 시간이면 더 나중에 저장된 `id`를 한 번 더 기준으로 둔다.

offset 방식은 웹 페이지 번호 UI와 잘 맞지만, 페이지가 너무 깊어지면 DB가 앞쪽 데이터를 많이 건너뛰어야 한다. 그래서 `MAX_OFFSET_PAGE` 제한을 둔다.

모바일 무한스크롤이나 깊은 페이지 탐색은 cursor pagination이 더 맞다. 현재는 `cursor` 파라미터가 있으면 cursor 기반 조회로 분리되어 있고, 다음 커서를 응답에 내려주는 구조를 준비해뒀다.

### 6) 수정 권한 검증 방식

게시글 수정은 작성자 본인만 가능하게 잡았다. 관리자는 타인의 글을 수정하지 않는다. 관리자가 본문을 직접 바꾸면 원 작성자의 의도와 책임 소재가 섞이기 때문이다. 관리자는 삭제나 차단 같은 운영 조치만 하는 쪽이 더 명확하다.

검증 흐름은 글 유형에 따라 나뉜다.

- 회원 글: 로그인한 사용자의 `publicId`와 게시글 작성자의 `publicId`가 같아야 한다.
- 로그인 회원이 작성한 익명 글: 화면에는 익명으로 보이지만 서버에는 작성자 회원 정보가 있으므로, 같은 회원이면 비밀번호 없이 수정할 수 있다.
- 비로그인 익명 글: 작성 당시 입력한 `anonymousPassword`를 BCrypt로 비교한다.

이 검증은 프론트에서 버튼을 숨기는 것만으로 끝내지 않는다. 프론트 가드는 UX용이고, 실제 보안은 `PostService.validateEditPermission()`에서 한 번 더 막는다. URL을 직접 입력하거나 API를 직접 호출해도 서버에서 403으로 막혀야 하기 때문이다.

### 7) Hard Delete와 Soft Delete 비교

Hard Delete는 DB row를 실제로 삭제하는 방식이다.

```sql
DELETE FROM post WHERE post_id = ?
```

장점은 테이블에 데이터가 남지 않아 구조가 단순하다는 점이다. 하지만 한 번 지우면 복구가 어렵고, 댓글/추천/이미지 같은 연관 데이터도 같이 어떻게 처리할지 결정해야 한다. 신고나 분쟁이 생겼을 때 “무슨 글이 있었는지” 확인하기도 어렵다.

Soft Delete는 row를 지우지 않고 삭제 표시만 남기는 방식이다.

```sql
UPDATE post
SET is_deleted = true,
    status = 'DELETED',
    deleted_at = NOW()
WHERE post_id = ?
```

장점은 이력이 남는다는 점이다. 대신 모든 조회에서 삭제된 글을 제외해야 하고, unique 제약이나 인덱스 설계도 삭제 데이터를 고려해야 한다.

### 8) 현재 삭제 방식을 선택한 이유

현재는 Soft Delete를 선택했다. 이유는 게시판 서비스에서 삭제가 단순한 저장공간 정리 문제가 아니기 때문이다.

첫 번째 이유는 운영 이력이다. 사용자가 문제 있는 글을 올린 뒤 바로 삭제해버리면, 관리자 입장에서는 어떤 일이 있었는지 확인하기 어렵다. Soft Delete는 글을 일반 사용자에게는 숨기면서도 서버에는 이력을 남길 수 있다.

두 번째 이유는 댓글과 추천 같은 주변 데이터 때문이다. 게시글을 Hard Delete하면 댓글, 이미지, 추천 데이터도 같이 삭제할지 남길지 결정해야 한다. 지금 단계에서는 실제 row를 제거하기보다 `isDeleted`, `status`, `deletedAt`으로 상태를 바꾸는 쪽이 더 안전하다.

세 번째 이유는 UX다. 목록에서 방금 보이던 글이 삭제되었을 때 완전히 사라지는 것보다, 필요하면 “삭제된 게시글입니다”처럼 상태를 표현하는 쪽이 흐름을 설명하기 쉽다.

현재 구현은 `@SQLDelete`와 `@SQLRestriction("is_deleted = false")`를 사용한다. 그래서 삭제 호출은 update로 바뀌고, 기본 조회에서는 삭제된 글이 빠진다.

### 9) 실행 쿼리 확인 결과

상세 조회는 `PostRepository.findWithMemberAndCategoryByPublicId()`를 사용한다.

```java
@Query("SELECT p FROM Post p LEFT JOIN FETCH p.member JOIN FETCH p.category WHERE p.publicId = :publicId")
Optional<Post> findWithMemberAndCategoryByPublicId(@Param("publicId") String publicId);
```

`member`는 비로그인 익명 글에서 없을 수 있으므로 `LEFT JOIN FETCH`를 쓴다. `category`는 게시글에 반드시 있어야 하므로 `JOIN FETCH`를 쓴다.

이 쿼리로 상세 조회 시 게시글, 작성자, 카테고리를 한 번에 가져온다. 그렇지 않으면 서비스나 DTO 변환 과정에서 `post.getMember()`, `post.getCategory()`를 접근할 때 추가 select가 발생할 수 있다.

목록 조회도 작성자와 카테고리를 같이 보여줘야 하므로 fetch join을 적용한다.

```java
@Query("SELECT p FROM Post p LEFT JOIN FETCH p.member JOIN FETCH p.category WHERE p.category.code = :categoryCode")
Page<Post> findByCategoryCodeWithMemberAndCategory(@Param("categoryCode") String categoryCode, Pageable pageable);
```

이미지는 목록 조회에서 조인하지 않는다. 목록에는 전체 이미지 배열이 필요하지 않고, 이미지 존재 여부만 필요하다. 그래서 `hasImage`를 사용한다. 이 선택은 읽기 성능을 얻는 대신, 작성/수정 시 `hasImage`를 반드시 같이 갱신해야 한다는 대가가 있다. 그 부분은 `Post.replaceImages()`로 묶어서 처리한다.

### 10) 주요 예외 응답

게시글 도메인에서 주로 내려가는 예외는 다음과 같다.

- `POST_NOT_FOUND (404)`: 존재하지 않는 글, 삭제된 글, 일반 사용자가 볼 수 없는 글에 접근한 경우
- `POST_CATEGORY_NOT_FOUND (404)`: 요청한 `categoryCode`에 해당하는 게시판이 없는 경우
- `ACCESS_DENIED (403)`: 작성자가 아닌 사용자가 수정/삭제를 시도한 경우
- `INVALID_ANON_PASSWORD (403)`: 익명 글 수정/삭제 비밀번호가 틀린 경우
- `INVALID_CREDENTIALS (401)`: 로그인이 필요한 일반 게시글 작성에서 인증 정보가 없는 경우
- `INVALID_INPUT (400)`: 익명 글 작성/추천, 비추천 등에서 필요한 값이 빠진 경우
- `INVALID_PAGE_SIZE (400)`: 허용 범위를 벗어난 `size` 요청
- `INVALID_PAGE_LIMIT (400)`: offset page 제한을 넘긴 요청

### 11) CSRF

게시글 생성, 수정, 삭제 같은 CUD 요청은 CSRF 공격 표적이 되기 쉽다.
Spring Security의 `CookieCsrfTokenRepository.withHttpOnlyFalse()`를 적용했다.
이 방식은 Double Submit Cookie 패턴으로 동작한다. 백엔드가 `XSRF-TOKEN` 쿠키를 발급하면, 프론트엔드가 자원 변경 요청(POST, PUT, DELETE)을 보낼 때 쿠키 값을 읽어 `X-XSRF-TOKEN` HTTP 헤더에 담아서 보낸다. 서버의 `CsrfFilter`는 쿠키의 토큰 값과 헤더의 토큰 값이 일치하는지 비교하여 검증한다.
외부 해킹 사이트는 동일 출처 정책(SOP) 제약으로 인해 사용자의 `XSRF-TOKEN` 쿠키를 자바스크립트로 읽을 수 없어 `X-XSRF-TOKEN` 헤더를 생성하지 못하므로 위조된 요청은 403 Forbidden으로 차단된다.
