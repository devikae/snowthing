package com.ikae.snowthing.domain.practice.model;

/**
 * 연습한 날 수로 정하는 스티커 단계. 저장하지 않고 매번 계산하므로 기준을 바꿔도 데이터를 고칠 일이 없다.
 *
 * <p>처음은 빨리 오르고 뒤로 갈수록 오래 걸리게 1, 3, 7, 15, 30일로 둔다.
 */
public final class PracticeLevel {

    private static final int[] THRESHOLDS = {1, 3, 7, 15, 30};

    public static final int MAX = THRESHOLDS.length;

    private PracticeLevel() {}

    public static int of(long days) {
        int level = 0;
        for (int threshold : THRESHOLDS) {
            if (days >= threshold) {
                level++;
            }
        }
        return level;
    }
}
