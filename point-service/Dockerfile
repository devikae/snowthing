# 빌드 컨텍스트는 저장소 루트다(backend/Dockerfile과 같다).
#   docker build -f point-service/Dockerfile .
# 루트 .dockerignore가 **/build, **/.gradle을 이미 빼 주므로 따로 두지 않는다.

# ==========================================
# 1단계: 빌드 스테이지 (JDK 21)
# ==========================================
FROM eclipse-temurin:21-jdk-jammy@sha256:c7d5863b5dd8f26b90c64f1d80cc2b0e5a5e4642f8db9955a370d348edd8f438 AS builder
WORKDIR /app/point-service

# Gradle 래퍼 및 빌드 스크립트 복사
COPY point-service/gradlew .
COPY point-service/gradle gradle
COPY point-service/build.gradle point-service/settings.gradle ./
RUN chmod +x ./gradlew

# 소스코드 복사 및 bootJar 빌드 (테스트는 PR CI에서 돌린다)
COPY point-service/src src
RUN ./gradlew bootJar -x test --no-daemon

# ==========================================
# 2단계: 실행 스테이지 (JRE 21)
# ==========================================
FROM eclipse-temurin:21-jre-jammy@sha256:61d6c7b34d36aee3f45d043101259f97f3c6d428dc2a6f75513789983c5e254f AS runner
WORKDIR /app

# 보안을 위한 비root 시스템 유저 생성
RUN addgroup --system --gid 1001 spring && adduser --system --uid 1001 --ingroup spring spring

# 빌더에서 생성된 실행 가능한 jar 파일만 가져온다
COPY --from=builder --chown=spring:spring /app/point-service/build/libs/*.jar app.jar

USER spring:spring

EXPOSE 8081
ENV TZ=Asia/Seoul

# 백엔드의 docker-entrypoint.sh는 운영 DB 주소를 검사한다. point-service는 P4(IKA-129)부터 DB를 쓰지만 운영 주소 검사는 운영 DB 연결(P8, P10) 때 정한다. 지금은 바로 java를 실행한다.
ENTRYPOINT ["java", "-Djava.security.egd=file:/dev/./urandom", "-jar", "/app/app.jar"]
