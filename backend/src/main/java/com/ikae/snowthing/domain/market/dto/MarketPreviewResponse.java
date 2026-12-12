package com.ikae.snowthing.domain.market.dto;

import java.util.List;

public record MarketPreviewResponse(List<Item> items) {
    public MarketPreviewResponse {
        items = List.copyOf(items);
    }

    // 홈 카드용 공개 필드. 제목은 IKA-153에서 열었다. 가격, 상태, 판매자, 연락처는 넣지 않는다.
    public record Item(String publicId, String title, String thumbnailImageUrl) {}
}
