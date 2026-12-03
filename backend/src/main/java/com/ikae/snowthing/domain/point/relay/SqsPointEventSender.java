package com.ikae.snowthing.domain.point.relay;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.ikae.snowthing.domain.point.config.PointRelayProperties;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.SqsClientBuilder;
import software.amazon.awssdk.services.sqs.model.BatchResultErrorEntry;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequestEntry;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchResponse;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchResultEntry;

/**
 * SendMessageBatch 한 번으로 최대 10건을 보낸다. 항목 Id는 outbox_id다.
 *
 * <p>SDK 재시도는 기본값을 쓴다. 쪽지 메일은 SDK가 몰래 다시 보내면 앱이 모르는 중복 메일이 생겨 재시도를 껐지만, 여기서는 중복이 소비자 쪽 event_id
 * UNIQUE에서 걸러져 무해하다(설계 6장). 대신 시도당, 호출 전체 제한 시간을 둔다.
 *
 * <p>결과 분류
 *
 * <ul>
 *   <li>Successful 항목: Sent
 *   <li>Failed 항목 중 SenderFault=true: Rejected. 형식이나 크기 같은 발신자 잘못이라 다시 보내도 같다
 *   <li>Failed 항목 중 SenderFault=false, 그리고 호출 자체의 예외(연결 실패, 시간 초과, 권한 오류, 큐 없음): Retry. SQS나 설정이
 *       복구되면 다시 보내야 하므로 FAILED로 넘기지 않는다
 * </ul>
 */
public class SqsPointEventSender implements PointEventSender {

    private static final int MAX_CODE_LENGTH = 100;

    private final SqsClient client;
    private final String queueUrl;

    public SqsPointEventSender(SqsClient client, String queueUrl) {
        this.client = client;
        this.queueUrl = queueUrl;
    }

    /**
     * 제한 시간을 건 클라이언트를 만든다. endpoint를 바꾼 경우(ElasticMQ, 테스트용 가짜 서버)에는 서명만 맞추는 고정 자격 증명을 쓴다. 그 밖에는 SDK
     * 기본 체인(운영은 EC2 인스턴스 역할)이다.
     */
    public static SqsClient createClient(PointRelayProperties properties) {
        SqsClientBuilder builder =
                SqsClient.builder()
                        .region(Region.of(properties.region()))
                        .overrideConfiguration(
                                ClientOverrideConfiguration.builder()
                                        .apiCallAttemptTimeout(properties.attemptTimeout())
                                        .apiCallTimeout(properties.callTimeout())
                                        .build());
        if (!properties.sqsEndpoint().isEmpty()) {
            builder.endpointOverride(URI.create(properties.sqsEndpoint()))
                    .credentialsProvider(
                            StaticCredentialsProvider.create(
                                    AwsBasicCredentials.create("local", "local")));
        }
        return builder.build();
    }

    @Override
    public boolean enabled() {
        return true;
    }

    @Override
    public Map<Long, SendOutcome> send(List<PointEventMessage> messages) {
        Map<Long, SendOutcome> outcomes = new HashMap<>();
        if (messages.isEmpty()) {
            return outcomes;
        }
        List<SendMessageBatchRequestEntry> entries = new ArrayList<>();
        for (PointEventMessage message : messages) {
            entries.add(
                    SendMessageBatchRequestEntry.builder()
                            .id(String.valueOf(message.outboxId()))
                            .messageBody(message.body())
                            .build());
        }
        SendMessageBatchResponse response;
        try {
            response =
                    client.sendMessageBatch(request -> request.queueUrl(queueUrl).entries(entries));
        } catch (SdkException failure) {
            SendOutcome retry = new SendOutcome.Retry(code(failure));
            messages.forEach(message -> outcomes.put(message.outboxId(), retry));
            return outcomes;
        }
        for (SendMessageBatchResultEntry ok : response.successful()) {
            outcomes.put(Long.valueOf(ok.id()), new SendOutcome.Sent(ok.messageId()));
        }
        for (BatchResultErrorEntry failed : response.failed()) {
            String code = truncate("ENTRY_" + failed.code());
            outcomes.put(
                    Long.valueOf(failed.id()),
                    Boolean.TRUE.equals(failed.senderFault())
                            ? new SendOutcome.Rejected(code)
                            : new SendOutcome.Retry(code));
        }
        for (PointEventMessage message : messages) {
            outcomes.putIfAbsent(message.outboxId(), new SendOutcome.Retry("MISSING_RESULT"));
        }
        return outcomes;
    }

    private static String code(SdkException failure) {
        if (failure instanceof AwsServiceException service
                && service.awsErrorDetails() != null
                && service.awsErrorDetails().errorCode() != null) {
            return truncate("SQS_" + service.awsErrorDetails().errorCode());
        }
        Throwable root = failure;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String name = failure.getClass().getSimpleName();
        if (root != failure) {
            name = name + "_" + root.getClass().getSimpleName();
        }
        return truncate(name);
    }

    private static String truncate(String code) {
        return code.length() <= MAX_CODE_LENGTH ? code : code.substring(0, MAX_CODE_LENGTH);
    }
}
