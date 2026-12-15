package com.ikae.snowthing.domain.firstcome.service;

/**
 * 선착순 레디스 키 (IKA-231).
 *
 * <ul>
 *   <li>{@code first-come:{이벤트}:entrants}: 해시. 회원 ID → 당첨 순번. 크기가 곧 당첨 수다
 *   <li>{@code first-come:wins}: 스트림. 당첨 한 건이 항목 하나다. 소비자 그룹이 읽어 MySQL에 기록하고 ACK, 삭제한다
 *   <li>{@code first-come:wins:dead}: 스트림. 여러 번 전달해도 기록하지 못한 항목을 옮겨 둔다. 사람이 보고 처리한다
 * </ul>
 *
 * 이벤트 번호를 중괄호로 감싼 것은 나중에 레디스 클러스터로 가도 한 이벤트의 키가 같은 슬롯에 모이게 하려는 것이다. 다만 지금 스크립트는 당첨 해시와 공용 스트림을 함께
 * 쓰므로 클러스터에서는 스트림도 이벤트별로 나눠야 한다. 지금은 단일 레디스다.
 */
public final class FirstComeKeys {

    public static final String WIN_STREAM = "first-come:wins";
    public static final String DEAD_STREAM = "first-come:wins:dead";
    public static final String RECORDER_GROUP = "first-come-recorder";

    private FirstComeKeys() {}

    public static String entrants(long eventId) {
        return "first-come:{" + eventId + "}:entrants";
    }
}
