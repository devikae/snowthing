package com.ikae.snowthing.domain.auth.partner;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PartnerRequestLimiterTest {

    @Test
    @DisplayName("회원별 쓰기 한도 키는 가장 긴 클라이언트 ID와 가명 ID에서도 budget_key(100자) 안이고 쌍마다 다르다")
    void subjectKeyFitsColumn() {
        String longClient = "c".repeat(50);
        String longSubject = "s".repeat(64);
        String key = PartnerRequestLimiter.subjectBudgetKey(longClient, longSubject);
        assertThat(key.length()).isLessThanOrEqualTo(100);
        assertThat(key).isEqualTo(PartnerRequestLimiter.subjectBudgetKey(longClient, longSubject));
        assertThat(key).isNotEqualTo(PartnerRequestLimiter.subjectBudgetKey(longClient, "other"));
        assertThat(key).isNotEqualTo(PartnerRequestLimiter.subjectBudgetKey("other", longSubject));
    }
}
