package com.ikae.snowthing.domain.avatar.catalog;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.StringJoiner;

/** 11칸의 아이템 코드. 비운 칸은 null이다. 목록 검증을 통과한 값만 만든다. */
public final class AvatarOutfit {
    private final Map<AvatarSlot, String> codes;

    AvatarOutfit(Map<AvatarSlot, String> codes) {
        EnumMap<AvatarSlot, String> copy = new EnumMap<>(AvatarSlot.class);
        copy.putAll(codes);
        this.codes = Collections.unmodifiableMap(copy);
    }

    public String get(AvatarSlot slot) {
        return codes.get(slot);
    }

    public Map<AvatarSlot, String> codes() {
        return codes;
    }

    /** 해시 입력. 칸 순서가 고정이라 같은 조합은 항상 같은 문자열이 된다. */
    String canonical(int version, boolean includeBackground) {
        StringJoiner joiner = new StringJoiner("|", "v" + version + "|", "");
        for (AvatarSlot slot : AvatarSlot.values()) {
            if (!includeBackground && slot == AvatarSlot.BACKGROUND) continue;
            String code = codes.get(slot);
            joiner.add(slot.name() + "=" + (code == null ? "-" : code));
        }
        return joiner.toString();
    }
}
