package com.ikae.snowthing.domain.avatar.catalog;

/** 아바타 꾸미기 칸. 비니와 고글만 비워 둘 수 있다. */
public enum AvatarSlot {
    SKIN(false),
    HAIR(false),
    FACE(false),
    BEANIE(true),
    GOGGLES(true),
    JACKET(false),
    PANTS(false),
    GLOVES(false),
    BOOTS(false),
    BOARD(false),
    BINDING(false),
    BACKGROUND(false);

    private final boolean optional;

    AvatarSlot(boolean optional) {
        this.optional = optional;
    }

    public boolean optional() {
        return optional;
    }
}
