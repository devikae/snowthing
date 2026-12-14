# 포인트 MSA 운영 전환 체크리스트

- 작성: 2026-12-04, 기준 커밋 origin/msa-integration 2fecf2d (+ 열린 PR #221, #222)
- 상위 계획: `00_plan.md` P9b, P10, P11. 설정값의 근거는 `01_point_sqs.md`다.
- 이 문서는 사용자가 직접 하는 AWS, 운영 서버, 운영 DB 작업을 안전한 순서로 적은 것이다. AI는 이 작업을 하지 않는다.
- 각 단계는 "누가, 어떻게(명령 또는 콘솔 경로), 확인, 되돌리기" 순서로 적는다. `<...>`는 실제 값으로 바꾼다. 계정 ID, 인스턴스 ID, IP, 이메일은 이 문서와 증거 사진에 남기지 않는다.
- 리전은 서울(`ap-northeast-2`)이다. 명령은 운영 계정 권한이 있는 PC의 AWS CLI 또는 운영 서버의 SSM 세션 기준이다.

## 순서 한눈에 보기

```mermaid
flowchart TD
  A[1. 탄력적 IP 확인] --> B[2. Pinpoint 증거와 기준선 캡처]
  B --> C[3. 메인 EC2 t3.medium 상향]
  C --> D[4. Pinpoint 에이전트 제거 PR main 머지]
  D --> E[5. APM EC2 중지, 2주 뒤 삭제]
  C --> F[6. SQS 큐와 DLQ]
  F --> G[7. IAM 권한]
  G --> H[8. ECR 저장소]
  H --> I[9. 포인트 스키마와 계정, 001 적용]
  I --> J[10. Parameter Store 값]
  J --> K[11. CloudWatch 경보]
  K --> L[12. msa-integration을 main에 머지, 플래그 꺼짐]
  D --> L
  L --> M[13. 플래그 켜기]
  M --> N[14. 운영 검증과 증거 스크린샷]
```

- 1~4는 인프라 정리, 6~11은 포인트용 AWS 자원, 12~14는 코드 반영이다.
- 6~11은 3과 독립이라 먼저 해도 된다. 12는 4와 11이 모두 끝난 뒤에만 한다.
- 되돌리기 어려운 단계는 3(재시작), 5의 삭제, 9의 운영 DB 변경, 12의 운영 마이그레이션이다. 이 단계는 한가한 시간(하루 요청이 가장 적은 새벽)에 한다.

## 1. 탄력적 IP 확인 (상향 전)

인스턴스를 중지했다가 시작하면 탄력적 IP가 없는 경우 공인 IP가 바뀐다. 그러면 Cloudflare DNS가 옛 IP를 가리켜 사이트가 내려간다.

- 누가: 사용자
- 어떻게
  - 콘솔: EC2 > 인스턴스 > 메인 인스턴스 선택 > 네트워킹 탭 > "탄력적 IP 주소"에 값이 있는지 본다.
  - CLI: `aws ec2 describe-addresses --filters Name=instance-id,Values=<메인 인스턴스 ID> --query 'Addresses[].PublicIp'`
  - Cloudflare DNS의 A 레코드 값이 위 탄력적 IP와 같은지 본다.
- 확인: 결과가 비어 있지 않고 DNS 값과 같다. `docs/project/work.md`의 2025년 배포 기록에 탄력적 IP를 연결한 기록이 있지만, 지금도 연결돼 있는지는 이 문서에서 확인하지 않았다.
- 비어 있으면: 상향 전에 탄력적 IP를 할당해 연결하고 DNS를 바꾼다. DNS 전파를 기다린 뒤 3단계로 간다.
- 함께 볼 것: RDS 보안 그룹의 인바운드가 IP가 아니라 메인 EC2 보안 그룹을 참조하는지. IP로 열려 있으면 IP가 바뀔 때 DB 연결이 끊긴다.
- 되돌리기: 해당 없음(조회만).

## 2. Pinpoint 증거와 기준선 캡처 (제거 전)

Pinpoint를 지우면 지금까지의 추적 기록을 다시 볼 수 없다. 2026-12-04 02:48 KST부터 샘플링이 100%라 지금 캡처가 가장 자세하다.

- 누가: 사용자
- 어떻게: Pinpoint 웹 화면에서 아래를 캡처한다. 캡처 범위는 최근 하루와 11/24(최대 부하일, 보관 기간 안이면)다.

| 화면 | 남길 것 | 쓰는 곳 |
|---|---|---|
| 서버맵 | backend → MySQL, 외부 호출(S3, SES 등) 연결과 호출 수 | 분리 전 구조 |
| 응답 시간 분포(Scatter) | 전체 요청 점 분포, 느린 요청 묶음 | 기준선 |
| 트랜잭션 상세 | 댓글 작성 `POST /api/v1/posts/{publicId}/comments` 한 건의 호출 스택과 SQL 시간 | 아웃박스 INSERT가 붙기 전 댓글 트랜잭션 |
| URL 통계 | 상위 URL의 호출 수와 평균, 최대 응답 시간 | 기준선 |
| Inspector | JVM 힙, GC 시간, 스레드 수, CPU | 4GB 상향 전후 비교 |

- 함께 캡처할 기준선(운영 서버 SSM 세션): `free -m`, `docker stats --no-stream`, `uptime`. CloudWatch에서 메인 EC2의 CPUUtilization과 CPUCreditBalance 최근 2주.
- 저장: `docs/conception/040_msa_transition/evidence/before/`에 PNG와 같은 이름의 짧은 설명 `.txt`(쪽지 메일 `032_dm_email_notification/evidence/` 방식). IP, 인스턴스 ID, 계정 ID, 이메일이 보이면 가린다.
- 확인: 위 표의 다섯 화면과 기준선 세 개가 파일로 있다.
- 되돌리기: 해당 없음.

## 3. 메인 EC2를 t3.medium으로 상향

인스턴스 유형 변경은 중지 상태에서만 된다. 중지부터 시작까지 사이트가 내려간다(보통 수 분).

- 누가: 사용자
- 사전
  - 1단계 확인 완료.
  - 되돌리기용 AMI: `aws ec2 create-image --instance-id <메인 인스턴스 ID> --name snowthing-main-before-resize-20261205 --no-reboot`. `--no-reboot`라 파일 시스템 일관성은 보장되지 않지만 DB가 RDS라 앱 서버는 문제가 작다. 완료(available)까지 기다린다.
  - 운영 서버에서 `systemctl is-enabled docker`가 `enabled`인지 본다. 아니면 재시작 뒤 컨테이너가 안 뜬다. compose 서비스는 `restart: unless-stopped`라 도커만 뜨면 따라 뜬다.
  - 스왑 파일이 `/etc/fstab`에 있는지 본다(`swapon --show`와 fstab). 없으면 재시작 뒤 스왑이 사라진다.
- 어떻게
  - 콘솔: EC2 > 인스턴스 > 인스턴스 상태 > 중지 → 중지됨 확인 → 작업 > 인스턴스 설정 > 인스턴스 유형 변경 > `t3.medium` → 인스턴스 시작.
  - CLI

```bash
aws ec2 stop-instances --instance-ids <메인 인스턴스 ID>
aws ec2 wait instance-stopped --instance-ids <메인 인스턴스 ID>
aws ec2 modify-instance-attribute --instance-id <메인 인스턴스 ID> --instance-type '{"Value":"t3.medium"}'
aws ec2 start-instances --instance-ids <메인 인스턴스 ID>
aws ec2 wait instance-status-ok --instance-ids <메인 인스턴스 ID>
```

- 확인
  - `free -m`의 total이 약 3,800MB.
  - `docker ps`에 backend, frontend, mcp-bot이 healthy.
  - 사이트 첫 화면, 로그인, 글 목록, 댓글 작성 한 건. 라이브톡 연결.
  - 공인 IP가 1단계 값과 같은지(`curl -s https://checkip.amazonaws.com`은 결과를 문서에 남기지 않는다).
  - 백엔드 힙: `MaxRAMPercentage=50`이 호스트 기준이라 힙 상한이 약 2GB로 커진다. 바로 문제는 아니지만 4단계 PR에서 `mem_limit`와 함께 정리한다(`00_plan.md` 3단계).
- 되돌리기: 같은 절차로 `t3.small`로 바꾼다. 부팅이 안 되면 사전 AMI로 새 인스턴스를 띄우고 탄력적 IP를 옮긴다.

## 4. Pinpoint 에이전트 제거 (compose 변경, main 대상)

- 누가: PR 준비는 AI(브랜치 `msa-remove-pinpoint`, PR 번호는 그 PR이 열리면 이 줄에 적는다). 리뷰와 main 머지는 사용자.
- 바뀌는 것: `compose.prod.yml` backend의 `JAVA_TOOL_OPTIONS`에서 `-javaagent`와 `-Dpinpoint.*`, 볼륨 두 줄(`/opt/pinpoint-agent-3.1.0`, `/var/log/pinpoint-agent`)을 뺀다. 4GB에 맞춘 백엔드 `mem_limit`와 힙 비율도 같은 PR에서 검토한다.
- main에 머지하면: `compose.prod.yml`이 두 배포 워크플로의 경로에 있어 백엔드와 프론트가 다시 배포된다. 백엔드 재기동 동안 잠깐 API가 끊긴다.
- 순서: 2단계 캡처가 끝난 뒤에 머지한다. 3단계보다 먼저 해도 되지만, 3단계 뒤에 하면 재시작을 한 번 덜 겪는다.
- 확인
  - `docker inspect snowthing-backend --format '{{json .Config.Env}}' | grep -c pinpoint`가 0.
  - 백엔드 기동 로그에 Pinpoint 에이전트 로그가 없다.
  - `docker stats --no-stream`에서 백엔드 메모리를 2단계 기준선과 비교해 적는다.
  - Pinpoint 웹 화면에 새 요청이 더 들어오지 않는다.
- 되돌리기: PR을 되돌리는 커밋을 main에 올린다. 서버의 에이전트 폴더를 남겨 두었으므로 바로 다시 붙는다. 그래서 호스트의 `/opt/pinpoint-agent-3.1.0`, `/var/log/pinpoint-agent` 삭제는 5단계의 APM EC2 삭제와 같은 날에 한다.

## 5. APM EC2 중지, 그 뒤 삭제

APM 전용 EC2(t3.medium, Pinpoint 수집기와 웹)를 걷어 낸다. 중지와 삭제를 나눈다. 중지는 되돌릴 수 있고 삭제는 되돌릴 수 없다.

- 누가: 사용자
- 5-1 중지 (4단계 다음 날)
  - 콘솔: EC2 > 인스턴스 > APM 인스턴스 > 인스턴스 상태 > 중지.
  - CLI: `aws ec2 stop-instances --instance-ids <APM 인스턴스 ID>`
  - 확인: 메인 사이트와 백엔드 로그에 수집기 연결 오류가 없다(에이전트를 뺐으므로 없어야 한다).
  - 비용: 중지 중에는 인스턴스 요금은 멈추지만 EBS와 (붙어 있다면) 탄력적 IP 요금은 계속 나간다.
  - 되돌리기: 다시 시작한다.
- 5-2 삭제 (중지 후 1~2주, 다시 볼 일이 없다고 판단한 뒤)
  - 사전: 2단계 증거가 저장소에 있는지 다시 본다. 필요하면 EBS 스냅샷 하나를 남긴다(스냅샷 요금이 나간다).
  - 인스턴스: 작업 > 인스턴스 상태 > 종료. 루트 볼륨의 "종료 시 삭제"가 꺼져 있으면 볼륨이 남는다.
  - 남은 것 정리
    - EC2 > 볼륨: APM 인스턴스에서 떨어진 "사용 가능" 상태 볼륨 삭제.
    - EC2 > 탄력적 IP: APM에 쓰던 주소가 있으면 연결 해제 후 릴리스(연결 안 된 주소도 요금이 나간다).
    - EC2 > 보안 그룹: APM 전용 그룹 삭제. 메인 EC2 보안 그룹의 아웃바운드나 다른 그룹 규칙이 이 그룹을 참조하면 삭제가 막히므로 그 규칙부터 지운다.
    - 메인 서버의 `/opt/pinpoint-agent-3.1.0`, `/var/log/pinpoint-agent` 삭제.
  - 확인: EC2 대시보드에 APM 관련 인스턴스, 볼륨, 탄력적 IP, 보안 그룹이 없다. 다음 달 청구서에서 해당 EC2 항목이 사라졌는지 본다.
  - 되돌리기: 불가(스냅샷을 남긴 경우에만 볼륨 복원).

## 6. SQS 큐와 DLQ 만들기

설정은 `01_point_sqs.md` 7장 "큐 설정"이다. DLQ를 먼저 만들어야 주 큐의 재전송 정책이 DLQ ARN을 가리킬 수 있다.

- 누가: 사용자
- 어떻게 (CLI)

```bash
# DLQ: 보관 14일(1209600초)
aws sqs create-queue --queue-name snowthing-point-events-dlq \
  --attributes MessageRetentionPeriod=1209600

DLQ_ARN=$(aws sqs get-queue-attributes \
  --queue-url "$(aws sqs get-queue-url --queue-name snowthing-point-events-dlq --query QueueUrl --output text)" \
  --attribute-names QueueArn --query Attributes.QueueArn --output text)

# 주 큐: 표준, 가시성 30초, 보관 14일, 롱 폴링 20초, 5회 받고도 남으면 DLQ
aws sqs create-queue --queue-name snowthing-point-events --attributes "{
  \"VisibilityTimeout\":\"30\",
  \"MessageRetentionPeriod\":\"1209600\",
  \"ReceiveMessageWaitTimeSeconds\":\"20\",
  \"RedrivePolicy\":\"{\\\"deadLetterTargetArn\\\":\\\"$DLQ_ARN\\\",\\\"maxReceiveCount\\\":\\\"5\\\"}\"
}"
```

- 콘솔로 해도 같다: SQS > 대기열 생성 > 표준 > 위 값. 주 큐의 "배달 못한 편지 대기열"에서 DLQ를 고르고 최대 수신 수 5.
- 암호화: 기본값인 SQS 관리형 서버 측 암호화(SSE-SQS)를 그대로 둔다. 메시지에 개인정보가 없지만(`01_point_sqs.md` 8장) 끌 이유도 없다.
- 확인: `aws sqs get-queue-attributes --queue-url <주 큐 URL> --attribute-names All`에서 VisibilityTimeout 30, MessageRetentionPeriod 1209600, ReceiveMessageWaitTimeSeconds 20, RedrivePolicy의 maxReceiveCount 5와 DLQ ARN.
- 되돌리기: `aws sqs delete-queue`. 메시지가 들어오기 전이면 영향이 없다. 지운 이름은 60초 동안 다시 만들 수 없다.
- 요금: 월 100만 요청 무료(계정 합산). 이 계정의 다른 SQS 사용량은 Billing 콘솔에서 확인한다(`01_point_sqs.md` 13장).

## 7. IAM 권한

backend(릴레이)와 point-service(소비자)는 같은 EC2에서 돈다. 둘 다 인스턴스 역할(인스턴스 프로파일)로 자격 증명을 받으므로 권한은 메인 EC2 역할 하나에 붙는다.

- 누가: 사용자
- 어떻게: IAM > 역할 > 메인 EC2 역할 > 권한 추가 > 인라인 정책. 이름 예: `snowthing-point-sqs`.

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Sid": "RelaySend",
      "Effect": "Allow",
      "Action": ["sqs:SendMessage"],
      "Resource": "arn:aws:sqs:ap-northeast-2:<계정 ID>:snowthing-point-events"
    },
    {
      "Sid": "ConsumerReceiveDelete",
      "Effect": "Allow",
      "Action": ["sqs:ReceiveMessage", "sqs:DeleteMessage", "sqs:ChangeMessageVisibility", "sqs:GetQueueAttributes"],
      "Resource": "arn:aws:sqs:ap-northeast-2:<계정 ID>:snowthing-point-events"
    }
  ]
}
```

- 배치 API는 별도 권한 이름이 없다. SendMessageBatch는 `sqs:SendMessage`, DeleteMessageBatch는 `sqs:DeleteMessage`로 허용된다.
- DLQ에는 앱 권한을 주지 않는다. DLQ 확인과 재전송(redrive)은 사람이 콘솔에서 한다.
- 한계: 같은 인스턴스 역할이라 backend 컨테이너도 Receive와 Delete를, point-service도 Send를 할 수 있다. 컨테이너별로 나누려면 서비스마다 다른 자격 증명(IAM 사용자 키나 별도 역할 위임)이 필요한데, 장기 키를 서버에 두는 대가가 더 커서 이번에는 받아들인다. 면접에서 물으면 "같은 호스트라 역할을 공유했고, 서버를 나누면 역할도 나눈다"로 답한다.
- 컨테이너가 인스턴스 역할을 받으려면 IMDSv2 홉 제한이 2 이상이어야 한다. 백엔드가 이미 S3와 SES를 같은 방식으로 쓰고 있으면 이미 맞춰져 있다. `aws ec2 describe-instances --instance-ids <메인 인스턴스 ID> --query 'Reservations[].Instances[].MetadataOptions'`의 `HttpPutResponseHopLimit`로 확인한다.
- 배포 권한 (ECR, 8단계와 함께)
  - 배포 역할(GitHub Actions가 쓰는 역할)에 새 저장소 `snowthing-point-service`의 push, describe, batch-get, put-image, batch-delete-image 권한. 기존 저장소에 준 정책의 Resource에 새 저장소 ARN을 더하면 된다.
  - 메인 EC2 역할에 새 저장소 pull 권한(`ecr:BatchGetImage`, `ecr:GetDownloadUrlForLayer`, 그리고 이미 있을 `ecr:GetAuthorizationToken`).
- 확인: 운영 서버 SSM 세션에서 `aws sqs get-queue-attributes --queue-url <주 큐 URL> --attribute-names ApproximateNumberOfMessages`가 성공한다(인스턴스 역할로 호출). 실제 Send와 Receive 확인은 13단계에서 한다.
- 되돌리기: 인라인 정책 삭제. 즉시 반영된다.

## 8. ECR 저장소

- 누가: 사용자
- 어떻게: `aws ecr create-repository --repository-name snowthing-point-service --image-scanning-configuration scanOnPush=true`. 태그 변경 가능 여부와 수명 주기 정책은 기존 `snowthing-backend` 저장소와 같게 맞춘다(콘솔에서 기존 저장소 설정을 보고 복사).
- 선택: GitHub 저장소 변수 `ECR_POINT_SERVICE_REPOSITORY`. 없으면 워크플로가 `snowthing-point-service`를 쓴다(PR #217).
- 확인: `aws ecr describe-repositories --repository-names snowthing-point-service`.
- 되돌리기: `aws ecr delete-repository --repository-name snowthing-point-service --force`(이미지까지 지움).
- 이 단계 전에 main에 머지하면 point-service 배포가 ECR 단계에서 실패한다. 백엔드와 프론트 배포에는 영향이 없다.

## 9. 포인트 스키마와 계정, 001 적용 (운영 DB)

운영 DB 변경이라 되돌리기 어렵다. 새 스키마와 새 계정만 만들고 기존 `snowthing` 스키마는 건드리지 않는다.

- 누가: 사용자. RDS 관리자 계정으로 운영 서버(SSM 세션)에서 접속한다.
- 확인한 사실: point-service는 `mysql-connector-j`만 쓰고 AWS JDBC Wrapper가 없다(`point-service/build.gradle`). 그래서 설계 D-3의 "IAM 인증 사용자"가 아니라 비밀번호 인증 계정으로 접속한다. 비밀번호는 10단계에서 Parameter Store SecureString으로만 둔다. IAM 인증으로 맞추려면 point-service에 Wrapper를 넣는 코드 변경이 먼저 필요하다(사용자 결정 항목).
- 어떻게

```sql
CREATE DATABASE IF NOT EXISTS snowthing_point
  CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

-- 앱 계정: 포인트 스키마의 DML만
CREATE USER '<포인트 앱 계정>'@'%' IDENTIFIED BY '<강한 비밀번호>' REQUIRE SSL;
GRANT SELECT, INSERT, UPDATE, DELETE ON snowthing_point.* TO '<포인트 앱 계정>'@'%';

-- 마이그레이션 계정: 기존 운영 마이그레이션 계정에 포인트 스키마 DDL 권한 추가 (설계 D-4 A안)
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, DROP, REFERENCES
  ON snowthing_point.* TO '<기존 마이그레이션 계정>'@'%';
```

- 001 적용: 운영 서버의 저장소 체크아웃(머지 전이면 `point-service/database/001_migration_point_schema.sql`이 있는 커밋)에서 기존 러너를 스키마만 바꿔 부른다.

```bash
set -a; . /etc/snowthing/migration.env; set +a
export AWS_REGION=ap-northeast-2
SNOWTHING_MIGRATION_DB_NAME=snowthing_point scripts/run-production-migrations.sh point-service/database
# 한 번 더 실행해 "already applied"와 체크섬 일치를 본다
SNOWTHING_MIGRATION_DB_NAME=snowthing_point scripts/run-production-migrations.sh point-service/database
```

- `deploy-point-service.yml`에는 아직 마이그레이션 단계가 없다. 그래서 이번에는 손으로 한 번 적용하고, 다음 포인트 DDL 변경 전에 워크플로에 단계를 넣는다(후속 티켓 후보).
- 확인
  - `SHOW GRANTS FOR '<포인트 앱 계정>'@'%';`에 `snowthing_point.*` DML만.
  - 포인트 앱 계정으로 접속해 `SELECT COUNT(*) FROM snowthing_point.point_account;` 성공, `SELECT 1 FROM snowthing.member LIMIT 1;` 거부, `CREATE TABLE snowthing_point.x (id INT);` 거부.
  - 백엔드 앱 계정으로 `SELECT 1 FROM snowthing_point.point_account LIMIT 1;` 거부(백엔드는 포인트 스키마를 볼 수 없다).
  - `SHOW TABLES FROM snowthing_point;`에 point_account, point_history, point_daily_accrual, schema_migration.
  - 이 네 결과를 캡처해 둔다. "스키마마다 계정이 자기 것만 본다"의 운영 증거다.
- 되돌리기: 앱이 붙기 전이면 `DROP DATABASE snowthing_point; DROP USER '<포인트 앱 계정>'@'%';`와 마이그레이션 계정의 `REVOKE`. 앱이 적립을 시작한 뒤에는 지우지 않는다(포인트 데이터 손실).

## 10. Parameter Store 값

`scripts/lib/prod-secrets.sh`는 `/etc/snowthing/parameter-store.env`의 경로(예: `/snowthing/prod`) 아래 이름을 읽고, `compose.prod.yml`에 이름이 있는 값만 컨테이너에 넣는다.

- 누가: 사용자
- 어떻게: Systems Manager > Parameter Store > 파라미터 생성. 유형 SecureString, 이름은 `<경로>/<변수 이름>`.

| 이름 | 값 | 쓰는 컨테이너 | 비밀 |
|---|---|---|---|
| `SNOWTHING_POINT_DB_URL` | `jdbc:mysql://<RDS 엔드포인트>:3306/snowthing_point?` + SSL 필수 옵션 + `serverTimezone=Asia/Seoul&characterEncoding=UTF-8` | point-service | 예(엔드포인트) |
| `SNOWTHING_POINT_DB_USERNAME` | 9단계 앱 계정 | point-service | 예 |
| `SNOWTHING_POINT_DB_PASSWORD` | 9단계 비밀번호 | point-service | 예 |
| `SNOWTHING_POINT_SERVICE_TOKEN_SECRET` | 32바이트 이상 무작위 값(`openssl rand -base64 48`) | backend, point-service 둘 다 같은 값 | 예 |
| `SNOWTHING_POINT_QUEUE_URL` | 6단계 주 큐 URL | backend(릴레이), point-service(소비자) | 아니오(계정 ID가 들어 있어 Parameter Store에 둠) |

- 플래그(`SNOWTHING_POINT_ENQUEUE_ENABLED`, `SNOWTHING_POINT_RELAY_ENABLED`, `SNOWTHING_POINT_CONSUMER_ENABLED`)는 비밀이 아니다. 13단계에서 `/etc/snowthing/prod.env`로 켠다. 이 단계에서는 넣지 않는다(기본 false).
- `SNOWTHING_POINT_SQS_ENDPOINT`는 운영에서 비워 둔다. 값이 있으면 로컬용 고정 자격 증명을 쓴다(PR #222).
- 필수 목록: point-service 값을 `SNOWTHING_SSM_REQUIRED_NAMES`에 넣으면 값이 빠졌을 때 모든 서비스 배포가 멈춘다. 처음에는 넣지 않고, 안정된 뒤 넣을지 정한다.
- JDBC 주소의 SSL 옵션: point-service 이미지에 RDS CA를 신뢰 저장소로 넣지 않았다면 `sslMode=VERIFY_IDENTITY`는 기동에 실패한다. `sslMode=REQUIRED`(암호화, 인증서 검증 없음)로 시작할지, 이미지에 RDS CA를 넣을지는 사용자 결정이다. 어느 쪽이든 9단계의 `REQUIRE SSL`과 맞는다.
- 확인: 운영 서버에서 `sudo AWS_REGION=ap-northeast-2 scripts/compose-prod.sh config --quiet`가 성공한다(값이 채워지는지만 확인, 출력에 값을 남기지 않는다).
- 되돌리기: 파라미터 삭제. 다음 배포부터 빈 값이 된다.

## 11. CloudWatch 경보

- 누가: 사용자
- 알림 대상: 경보는 SNS 주제로 알림을 보낸다. 이것은 알림 전달용이고 `00_plan.md`에서 채택하지 않은 "SNS 팬아웃"(이벤트를 여러 큐에 나눠 보내기)과 다르다. 기존 Discord 경보 전달(`scripts/configure-discord-alarm-forwarder.py`)이 쓰는 주제가 있으면 그것을 쓴다.

| 경보 | 지표 | 조건 | 뜻 |
|---|---|---|---|
| `snowthing-point-dlq-not-empty` | `AWS/SQS` ApproximateNumberOfMessagesVisible, QueueName=snowthing-point-events-dlq | 최대값 >= 1, 5분 1회 | 처리 불가 메시지가 생김 |
| `snowthing-point-queue-stale` | `AWS/SQS` ApproximateAgeOfOldestMessage, QueueName=snowthing-point-events | 최대값 > 900초, 5분 2회 연속 | 소비자가 멈춤(포인트 서비스 다운 또는 DB 오류) |

```bash
aws cloudwatch put-metric-alarm --alarm-name snowthing-point-dlq-not-empty \
  --namespace AWS/SQS --metric-name ApproximateNumberOfMessagesVisible \
  --dimensions Name=QueueName,Value=snowthing-point-events-dlq \
  --statistic Maximum --period 300 --evaluation-periods 1 \
  --threshold 1 --comparison-operator GreaterThanOrEqualToThreshold \
  --treat-missing-data notBreaching --alarm-actions <알림 SNS 주제 ARN>

aws cloudwatch put-metric-alarm --alarm-name snowthing-point-queue-stale \
  --namespace AWS/SQS --metric-name ApproximateAgeOfOldestMessage \
  --dimensions Name=QueueName,Value=snowthing-point-events \
  --statistic Maximum --period 300 --evaluation-periods 2 \
  --threshold 900 --comparison-operator GreaterThanThreshold \
  --treat-missing-data notBreaching --alarm-actions <알림 SNS 주제 ARN>
```

- 백엔드 쪽 "가장 오래된 PENDING 행 나이"(SQS 장애나 권한 오류)는 CloudWatch 지표가 아니라 릴레이 실패 로그의 `oldestPendingAgeSeconds`로 본다(PR #222). 지표로 올리는 일은 후속이다.
- 요금: 표준 경보 두 개. 금액은 CloudWatch 요금 페이지에서 확인한다(이 문서에서 확인하지 않음).
- 확인: 콘솔 CloudWatch > 경보에서 두 경보가 "확인(OK)" 또는 "데이터 부족". 13단계 뒤 OK가 되어야 한다.
- 되돌리기: `aws cloudwatch delete-alarms --alarm-names ...`

## 12. msa-integration을 main에 머지 (플래그 꺼짐)

- 누가: 사용자(머지와 운영 마이그레이션 승인)
- 머지 전 조건
  - msa-integration에 #221(조회 API), #222(릴레이와 소비자), 이 문서 PR이 머지돼 있다.
  - 4단계(Pinpoint 제거) PR이 main에 먼저 들어가 있고, main을 msa-integration에 한 번 머지해 `compose.prod.yml` 충돌을 풀었다. msa-integration 쪽 CI가 통과한다.
  - 6~11단계 완료. 특히 8(ECR)과 9(포인트 스키마), 10(DB 값)이 없으면 point-service가 기동에 실패한다(DB 주소가 비면 로컬 기본값으로 붙으려다 실패).
  - 운영 `prod.env`에 세 플래그가 없거나 false다.
- 머지하면 일어나는 일 (같은 동시성 그룹이라 하나씩 돈다)
  - `deploy-backend.yml`: 071(`point_outbox`) 운영 적용. `production-migration` 환경 승인이 필요하다. 그 뒤 백엔드 배포.
  - `deploy-frontend.yml`: `compose.prod.yml` 변경으로 프론트 재배포.
  - `deploy-point-service.yml`: point-service 첫 배포, `127.0.0.1:8081/actuator/health` 200 확인 뒤 images.env 기록.
- 확인
  - `docker ps`에 point-service가 healthy. `docker stats --no-stream`으로 네 컨테이너와 `free -m`을 캡처한다.
  - 운영 DB: `SHOW TABLES LIKE 'point_outbox';` 있음, `SELECT COUNT(*) FROM point_outbox;` 0.
  - 댓글 작성 한 건이 평소대로 성공한다. point_outbox는 여전히 0(플래그 꺼짐).
  - 로그인 상태에서 `GET /api/v1/members/me/points`가 `{"balance":0,"available":true}`(비밀값이 들어갔고 point-service가 떠 있음). 비밀값이 비어 있으면 `available:false`다.
- 되돌리기
  - 코드: 머지 커밋을 되돌리는 PR을 main에 올린다. 071은 새 표만 만들어 이전 이미지와 호환되므로 표는 남겨 둔다.
  - point-service만 내리기: `sudo AWS_REGION=ap-northeast-2 scripts/compose-prod.sh rm -sf point-service`. 플래그가 꺼져 있으면 댓글에는 영향이 없고, 조회는 `available:false`가 된다.

## 13. 플래그 켜기

쪽지 메일 때처럼 적재와 전송을 나눠 켠다. 플래그는 `/etc/snowthing/prod.env`에 적고 해당 컨테이너를 다시 만든다. 백엔드를 다시 만드는 동안 API가 잠깐 끊기므로 한가한 시간에 한다.

| 순서 | 바꿀 값 | 다시 만들 컨테이너 | 확인 | 끄는 법 |
|---|---|---|---|---|
| 1 | `SNOWTHING_POINT_CONSUMER_ENABLED=true` | point-service | 로그 `point consumer started: waitTimeSeconds=20, maxMessages=10`. 오류 없이 빈 롱 폴링이 돈다(권한 오류면 여기서 드러난다) | false로 되돌리고 point-service 재생성 |
| 2 | `SNOWTHING_POINT_ENQUEUE_ENABLED=true` | backend | 댓글 한 건 뒤 `SELECT status, COUNT(*) FROM point_outbox GROUP BY status;`에 PENDING 1. 댓글 응답 시간이 평소와 같은지 nginx 로그로 본다 | false. 이미 쌓인 PENDING은 남는다(다시 켜면 보낸다) |
| 3 | `SNOWTHING_POINT_RELAY_ENABLED=true` | backend | 1초 안에 PENDING이 SENT로, 백엔드 로그 `point relay sent: count=1`, point-service 로그 `outcome=ACCRUED`, 잔액 10 | false. 쌓이는 행은 PENDING으로 남는다 |

- 명령: `sudo AWS_REGION=ap-northeast-2 scripts/compose-prod.sh up -d point-service` 또는 `... up -d backend`.
- 2와 3 사이를 하루쯤 두어도 된다. 포인트는 늦게 들어와도 문제가 없고, 켜는 순간 쌓인 행을 한꺼번에 보낸다(`01_point_sqs.md` 10장).
- 끄는 순서는 반대다: 적재 → 릴레이 → 소비자. 적재를 켠 채 릴레이만 끄면 행이 계속 쌓인다.
- 비상 시 가장 빠른 차단: 적재 플래그를 끄면 댓글 경로는 기존과 완전히 같아진다(PR #220).

## 14. 운영 검증과 증거 스크린샷

멘토님 요구사항인 "모니터링 증거"다. `evidence/after/`에 PNG와 설명 `.txt`를 남긴다. 측정하지 않은 값은 지어내지 않는다.

### 운영 검증 (실제 SQS)

`03_verification.md`(PR #222)는 ElasticMQ 기준이다. 같은 성질을 실제 SQS에서 한 번 더 본다.

| 확인 | 방법 | 기대 |
|---|---|---|
| 정상 적립 | 본인 계정으로 댓글 3개 | point_outbox SENT 3, point_history 3, 잔액 30. 작성부터 적립까지 시간(`03_verification.md` 6장의 쿼리) |
| 중복 무해 | SQS 콘솔 > 주 큐 > 메시지 전송 및 수신 > 방금 적립된 메시지 본문을 그대로 한 번 더 전송 | 로그 `outcome=DUPLICATE`, 잔액 변화 없음, 큐 빔 |
| DLQ | 같은 화면에서 `"version":99` 본문(존재하지 않는 테스트용 memberId, eventId는 새 UUID) 전송 | 5회 받은 뒤 DLQ 1건, 경보 `snowthing-point-dlq-not-empty`가 ALARM. 확인 뒤 DLQ에서 그 메시지를 지우고 경보가 OK로 돌아오는지 본다 |
| 소비자 중단 | `compose-prod.sh stop point-service` → 댓글 1개 → 큐 visible 1 → `start` | 댓글 성공, 재기동 뒤 적립 |
| 조회 장애 | point-service 중지 상태에서 내 포인트 조회 | 200 `available:false`, 약 수 ms |

- DLQ로 넘어가는 시점(여섯 번째 받기 시도)이 ElasticMQ와 같은지 적는다(`03_verification.md` 7장의 남은 항목).
- 테스트용 적립은 본인 계정에 남는다. 지울지 남길지는 사용자 결정이다. 지우면 point_history와 point_account를 함께 맞춘다.

### 남길 스크린샷

| 파일 | 내용 |
|---|---|
| `01-sqs-monitoring` | SQS 콘솔 주 큐 모니터링 탭: NumberOfMessagesSent, NumberOfMessagesReceived, NumberOfMessagesDeleted, ApproximateAgeOfOldestMessage (하루 이상 지난 뒤) |
| `02-dlq-alarm` | DLQ 실험 때 경보 ALARM, 정리 뒤 OK |
| `03-alarms` | 두 경보 목록과 상태 |
| `04-ec2-metrics` | 메인 EC2 CPUUtilization, CPUCreditBalance (상향 전후 2주) |
| `05-docker-stats` | `free -m`, `docker stats --no-stream` (네 컨테이너) |
| `06-db-grants` | 9단계 권한 확인 네 결과 |
| `07-outbox-history` | `point_outbox` 상태별 개수, 같은 기간 `point_history` 개수와 잔액 합, eventId로 맞춘 지연 쿼리 결과 |
| `08-consumer-log` | point-service 로그의 `totals:` 줄, DUPLICATE와 unprocessable 줄 |
| `09-my-points` | 내 포인트 조회 응답(정상, point-service 중지 때) |
| `10-nginx-baseline` | 전환 전후 같은 요일의 하루 요청 수와 5xx 수(nginx 로그 집계) |

- 모든 사진에서 계정 ID, 큐 URL의 계정 번호, IP, 이메일, 실제 회원 닉네임을 가린다.
- 결과 수치는 `03_verification.md`에 "운영" 절로 덧붙이고, `05_interview.md`의 "핵심 수치" 표를 갱신한다.

## 남은 결정 (사용자)

- 포인트 DB 접속을 비밀번호 인증으로 갈지, point-service에 AWS JDBC Wrapper를 넣어 IAM 인증으로 맞출지 (9단계)
- JDBC SSL 옵션: `sslMode=REQUIRED`로 시작할지, 이미지에 RDS CA를 넣고 `VERIFY_IDENTITY`로 할지 (10단계)
- point-service 값을 Parameter Store 필수 목록에 넣을지 (10단계)
- 운영 검증용 적립 기록을 남길지 지울지 (14단계)
- 포인트 스키마 마이그레이션을 `deploy-point-service.yml`에 넣는 후속 작업을 언제 할지 (9단계)

## 토큰 서명 키 교체 (IKA-138 point-service 직접 검증 이후)

point-service가 사용자 토큰을 공개키로 직접 검증하므로, 서명 키를 바꿀 때 백엔드만 바꾸면 point-service가 새 토큰을 거절한다. 순서는 `02_token.md` 5장 "키 교체 순서"를 따른다.

1. 서버에서 새 P-256 키를 만든다. 개인키는 서버 밖으로 꺼내지 않는다.
2. `/etc/snowthing/prod.env`를 백업하고 두 값을 바꾼다.
   - `SNOWTHING_TOKEN_VERIFICATION_JWKS`: 옛 공개키와 새 공개키
   - `SNOWTHING_POINT_USER_TOKEN_JWKS`: 옛 공개키와 새 공개키(공개 부분만)
3. 백엔드와 point-service를 다시 띄운다. 이 단계에서는 서명 키가 그대로라 사용자 영향이 없다.
4. 두 서비스 헬스 체크와 로그를 본 뒤 `SNOWTHING_TOKEN_SIGNING_JWK`를 새 키로 바꾸고 백엔드만 다시 띄운다.
5. 20분 뒤 두 검증 목록에서 옛 공개키를 빼고 두 서비스를 다시 띄운다.
6. 되돌리기: 4단계에서 문제가 보이면 서명 키를 옛 키로 되돌린다. 검증 목록에 두 키가 다 있어 그 사이 발급된 토큰도 계속 통과한다.

