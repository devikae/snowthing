package com.ikae.snowthing.domain.operation.entity;

/** 관리자가 넣는 운행 상태. 문자열로 저장하므로 이름을 바꾸지 않는다. 미입력은 저장하지 않고 응답에서만 UNKNOWN으로 보인다. */
public enum OperationStatus {
    OPEN,
    PREPARING,
    CLOSED
}
