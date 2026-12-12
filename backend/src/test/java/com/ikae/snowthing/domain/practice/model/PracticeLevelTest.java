package com.ikae.snowthing.domain.practice.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PracticeLevelTest {

    @ParameterizedTest(name = "{0}일 연습하면 {1}단계")
    @CsvSource({"0,0", "1,1", "2,1", "3,2", "6,2", "7,3", "14,3", "15,4", "29,4", "30,5", "300,5"})
    void 연습한_날_1_3_7_15_30일에_단계가_오른다(long days, int level) {
        assertThat(PracticeLevel.of(days)).isEqualTo(level);
    }
}
