package com.ikae.snowthing.domain.avatar.entity;

import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.Map;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import com.ikae.snowthing.domain.avatar.catalog.AvatarOutfit;
import com.ikae.snowthing.domain.avatar.catalog.AvatarSlot;
import com.ikae.snowthing.global.common.BaseTimeEntity;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 회원 한 명의 아바타 착용 상태. 칸이 고정이라 칸별 컬럼으로 둔다. */
@Entity
@Table(
        name = "member_avatar",
        indexes = {
            @Index(name = "idx_member_avatar_icon_key", columnList = "icon_image_key"),
            @Index(name = "idx_member_avatar_full_key", columnList = "full_image_key")
        })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberAvatar extends BaseTimeEntity {
    @Id
    @Column(name = "member_id")
    private Long memberId;

    @Column(name = "skin_code", nullable = false, length = 60)
    private String skinCode;

    @Column(name = "hair_code", nullable = false, length = 60)
    private String hairCode;

    @Column(name = "face_code", nullable = false, length = 60)
    private String faceCode;

    @Column(name = "beanie_code", length = 60)
    private String beanieCode;

    @Column(name = "goggles_code", length = 60)
    private String gogglesCode;

    @Column(name = "jacket_code", nullable = false, length = 60)
    private String jacketCode;

    @Column(name = "pants_code", nullable = false, length = 60)
    private String pantsCode;

    @Column(name = "gloves_code", nullable = false, length = 60)
    private String glovesCode;

    @Column(name = "boots_code", nullable = false, length = 60)
    private String bootsCode;

    @Column(name = "board_code", nullable = false, length = 60)
    private String boardCode;

    @Column(name = "binding_code", nullable = false, length = 60)
    private String bindingCode;

    @Column(name = "background_code", nullable = false, length = 60)
    private String backgroundCode;

    @Column(name = "icon_image_key", nullable = false, length = 200)
    private String iconImageKey;

    @Column(name = "full_image_key", nullable = false, length = 200)
    private String fullImageKey;

    @Column(name = "wardrobe_seen_at")
    private LocalDateTime wardrobeSeenAt;

    public MemberAvatar(Long memberId) {
        this.memberId = memberId;
    }

    public void wear(AvatarOutfit outfit, String iconImageKey, String fullImageKey) {
        skinCode = outfit.get(AvatarSlot.SKIN);
        hairCode = outfit.get(AvatarSlot.HAIR);
        faceCode = outfit.get(AvatarSlot.FACE);
        beanieCode = outfit.get(AvatarSlot.BEANIE);
        gogglesCode = outfit.get(AvatarSlot.GOGGLES);
        jacketCode = outfit.get(AvatarSlot.JACKET);
        pantsCode = outfit.get(AvatarSlot.PANTS);
        glovesCode = outfit.get(AvatarSlot.GLOVES);
        bootsCode = outfit.get(AvatarSlot.BOOTS);
        boardCode = outfit.get(AvatarSlot.BOARD);
        bindingCode = outfit.get(AvatarSlot.BINDING);
        backgroundCode = outfit.get(AvatarSlot.BACKGROUND);
        this.iconImageKey = iconImageKey;
        this.fullImageKey = fullImageKey;
    }

    public void markWardrobeSeen(LocalDateTime at) {
        wardrobeSeenAt = at;
    }

    public Map<AvatarSlot, String> codes() {
        Map<AvatarSlot, String> codes = new EnumMap<>(AvatarSlot.class);
        codes.put(AvatarSlot.SKIN, skinCode);
        codes.put(AvatarSlot.HAIR, hairCode);
        codes.put(AvatarSlot.FACE, faceCode);
        codes.put(AvatarSlot.BEANIE, beanieCode);
        codes.put(AvatarSlot.GOGGLES, gogglesCode);
        codes.put(AvatarSlot.JACKET, jacketCode);
        codes.put(AvatarSlot.PANTS, pantsCode);
        codes.put(AvatarSlot.GLOVES, glovesCode);
        codes.put(AvatarSlot.BOOTS, bootsCode);
        codes.put(AvatarSlot.BOARD, boardCode);
        codes.put(AvatarSlot.BINDING, bindingCode);
        codes.put(AvatarSlot.BACKGROUND, backgroundCode);
        return codes;
    }
}
