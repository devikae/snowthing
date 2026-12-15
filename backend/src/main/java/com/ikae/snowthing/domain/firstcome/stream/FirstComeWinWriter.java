package com.ikae.snowthing.domain.firstcome.stream;

/** 스트림에서 읽은 당첨을 영구 저장소에 적는다. 같은 당첨을 두 번 받아도 한 번만 남아야 한다. */
public interface FirstComeWinWriter {

    /** 저장소가 실패하면 예외를 던진다. 소비자는 ACK하지 않고 남겨 두었다가 다시 처리한다. */
    Result write(FirstComeWin win);

    enum Result {
        /** 새로 적었다 */
        RECORDED,
        /** 이미 같은 당첨이 적혀 있다(재전달). 그대로 ACK한다 */
        ALREADY_RECORDED,
        /** 다른 회원이 같은 순번으로 적혀 있거나 이벤트가 없다. 다시 해도 안 되므로 격리한다 */
        CONFLICT
    }
}
