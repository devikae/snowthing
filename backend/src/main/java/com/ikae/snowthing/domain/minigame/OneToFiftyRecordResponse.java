package com.ikae.snowthing.domain.minigame;

import java.util.List;

/** 오늘 순위. rank는 방금 남긴 기록의 순위이고 조회에서는 비운다. */
public record OneToFiftyRecordResponse(Long rank, List<Entry> records) {

    public record Entry(String name, int timeMs) {}
}
