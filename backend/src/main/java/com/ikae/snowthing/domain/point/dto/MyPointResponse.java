package com.ikae.snowthing.domain.point.dto;

/**
 * 내 포인트 응답(IKA-132). 조회에 실패하면 balance는 null이고 available은 false다.
 *
 * <p>실패를 0으로 내리지 않는다. 0이면 "포인트가 0점"과 "지금 모름"을 화면이 구분할 수 없다(설계 01_point_sqs.md 결정 O-1).
 */
public record MyPointResponse(Long balance, boolean available) {

    public static MyPointResponse of(long balance) {
        return new MyPointResponse(balance, true);
    }

    public static MyPointResponse unavailable() {
        return new MyPointResponse(null, false);
    }
}
