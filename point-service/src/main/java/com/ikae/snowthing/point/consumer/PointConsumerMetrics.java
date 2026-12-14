package com.ikae.snowthing.point.consumer;

import java.util.EnumMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.ikae.snowthing.point.account.AccrualOutcome;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * 소비자 처리 결과 카운터. Micrometer 이름은 {@code point.consumer.messages}, 태그 outcome이다. actuator로는 health만
 * 열어 두었으므로 지금은 밖으로 나가지 않는다. 소비자가 이 값을 배치마다 로그 한 줄로 남겨 운영 기록의 근거로 쓴다.
 */
@Component
public class PointConsumerMetrics {

    /** 메시지 하나의 처리 결과. 앞의 셋은 지우고 뒤의 둘은 남긴다. */
    public enum Outcome {
        ACCRUED,
        DUPLICATE,
        CAPPED,
        UNPROCESSABLE,
        FAILED;

        static Outcome of(AccrualOutcome outcome) {
            return switch (outcome) {
                case ACCRUED -> ACCRUED;
                case DUPLICATE -> DUPLICATE;
                case CAPPED -> CAPPED;
            };
        }

        public boolean deletable() {
            return this == ACCRUED || this == DUPLICATE || this == CAPPED;
        }
    }

    private final Map<Outcome, Counter> counters = new EnumMap<>(Outcome.class);
    private final Counter deleteFailures;

    public PointConsumerMetrics(MeterRegistry registry) {
        for (Outcome outcome : Outcome.values()) {
            counters.put(
                    outcome,
                    Counter.builder("point.consumer.messages")
                            .tag("outcome", outcome.name().toLowerCase())
                            .register(registry));
        }
        deleteFailures = Counter.builder("point.consumer.delete.failures").register(registry);
    }

    void record(Outcome outcome) {
        counters.get(outcome).increment();
    }

    void deleteFailed(int count) {
        deleteFailures.increment(count);
    }

    public long count(Outcome outcome) {
        return (long) counters.get(outcome).count();
    }

    public long deleteFailures() {
        return (long) deleteFailures.count();
    }

    /** 로그용 누적값. 예: accrued=3 duplicate=1 capped=0 unprocessable=0 failed=0 deleteFailures=0 */
    public String totals() {
        StringBuilder text = new StringBuilder();
        for (Outcome outcome : Outcome.values()) {
            text.append(outcome.name().toLowerCase())
                    .append('=')
                    .append(count(outcome))
                    .append(' ');
        }
        return text.append("deleteFailures=").append(deleteFailures()).toString();
    }
}
