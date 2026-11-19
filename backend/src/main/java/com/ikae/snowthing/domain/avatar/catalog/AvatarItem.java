package com.ikae.snowthing.domain.avatar.catalog;

/** 아이템 목록 한 줄. unlock이 null이면 무료다. */
public record AvatarItem(String code, AvatarSlot slot, String name, Unlock unlock, boolean hidden) {
    public record Unlock(UnlockType type, int count) {}

    public enum UnlockType {
        POST_WRITTEN,
        COMMENT_WRITTEN,
        CARPOOL_POSTED,
        MARKET_TRADE_COMPLETED,
        RESORT_REPORT_WRITTEN
    }

    public boolean free() {
        return unlock == null;
    }
}
