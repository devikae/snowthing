package com.ikae.snowthing.domain.avatar.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

import tools.jackson.databind.json.JsonMapper;

/** 실제 납품 에셋(shared/avatar)을 읽어 규격과 합성 규칙을 확인한다. */
class AvatarCatalogTest {
    private final AvatarCatalog catalog = new AvatarCatalog(JsonMapper.builder().build());
    private final AvatarComposer composer = new AvatarComposer(catalog);

    private Map<AvatarSlot, String> defaults() {
        return new EnumMap<>(catalog.defaultOutfit().codes());
    }

    @Test
    void shippedAssetsPassSpecAndDefaultOutfitIsValid() {
        assertThat(catalog.items()).hasSizeGreaterThan(40);
        assertThat(catalog.defaultOutfit().get(AvatarSlot.JACKET)).isNotBlank();
        // 칸마다 무료 아이템이 하나 이상 있어야 처음 온 회원이 고를 수 있다.
        for (AvatarSlot slot : AvatarSlot.values()) {
            assertThat(catalog.items())
                    .anyMatch(item -> item.slot() == slot && item.free() && !item.hidden());
        }
    }

    @Test
    void rejectsWrongSlotUnknownCodeAndMissingRequiredSlot() {
        Map<AvatarSlot, String> wrongSlot = defaults();
        wrongSlot.put(AvatarSlot.JACKET, "pants/baggy-navy");
        Map<AvatarSlot, String> unknown = defaults();
        unknown.put(AvatarSlot.BOARD, "board/does-not-exist");
        Map<AvatarSlot, String> missing = defaults();
        missing.remove(AvatarSlot.FACE);

        for (Map<AvatarSlot, String> codes : List.of(wrongSlot, unknown, missing)) {
            assertThatThrownBy(() -> catalog.validate(codes))
                    .isInstanceOf(CustomException.class)
                    .extracting(e -> ((CustomException) e).getErrorCode())
                    .isEqualTo(ErrorCode.AVATAR_ITEM_INVALID);
        }
    }

    @Test
    void beanieAndGogglesMayBeEmpty() {
        Map<AvatarSlot, String> codes = defaults();
        codes.remove(AvatarSlot.BEANIE);
        codes.put(AvatarSlot.GOGGLES, " ");
        AvatarOutfit outfit = catalog.validate(codes);
        assertThat(outfit.get(AvatarSlot.BEANIE)).isNull();
        assertThat(outfit.get(AvatarSlot.GOGGLES)).isNull();
    }

    @Test
    void sameOutfitSameHashAndIconIgnoresBackground() {
        AvatarOutfit first = catalog.defaultOutfit();
        Map<AvatarSlot, String> otherBackground = defaults();
        otherBackground.put(AvatarSlot.BACKGROUND, "background/night-slope");
        AvatarOutfit second = catalog.validate(otherBackground);

        assertThat(composer.fullHash(first)).isEqualTo(composer.fullHash(catalog.defaultOutfit()));
        assertThat(composer.fullHash(first)).isNotEqualTo(composer.fullHash(second));
        assertThat(composer.iconHash(first)).isEqualTo(composer.iconHash(second));
        assertThat(composer.iconHash(first)).hasSize(32).matches("[0-9a-f]+");
    }

    @Test
    void composesFourTimesScaledIconAndFullImage() throws Exception {
        AvatarComposer.Composed composed = composer.compose(catalog.defaultOutfit());
        BufferedImage icon = ImageIO.read(new ByteArrayInputStream(composed.icon()));
        BufferedImage full = ImageIO.read(new ByteArrayInputStream(composed.full()));
        assertThat(icon.getWidth()).isEqualTo(128);
        assertThat(icon.getHeight()).isEqualTo(128);
        assertThat(full.getWidth()).isEqualTo(288);
        assertThat(full.getHeight()).isEqualTo(288);
        // 최근접 보간이라 4x4 블록이 한 색이어야 한다.
        assertThat(full.getRGB(4 * 30, 4 * 40)).isEqualTo(full.getRGB(4 * 30 + 3, 4 * 40 + 3));
    }

    @Test
    void hairSwitchesToHatVariantUnderBeanie() {
        Map<AvatarSlot, String> bare = defaults();
        bare.remove(AvatarSlot.BEANIE);
        bare.remove(AvatarSlot.GOGGLES);
        BufferedImage withoutBeanie = composer.character(catalog.validate(bare));
        // 비니를 벗으면 정수리(5행)에 머리카락이 보인다. 비니 아래 변형에는 정수리가 없다.
        assertThat(withoutBeanie.getRGB(17, 5) >>> 24).isEqualTo(255);
        assertThat(catalog.image("hair/short-brown.hat").getRGB(17, 5) >>> 24).isZero();
    }

    @Test
    void skinToneRecolorsFaceSkin() {
        Map<AvatarSlot, String> codes = defaults();
        codes.put(AvatarSlot.SKIN, "skin/4");
        int cheek = composer.character(catalog.validate(codes)).getRGB(14, 18) & 0xFFFFFF;
        assertThat(cheek).isEqualTo(0x9c6644);
    }

    @Test
    void rejectsPartialAlphaAndBaseSkinColorInClothes() {
        assertThatThrownBy(
                        () ->
                                new AvatarCatalog(
                                        "avatar-fixtures/partial-alpha",
                                        JsonMapper.builder().build()))
                .hasMessageContaining("partial alpha");
        assertThatThrownBy(
                        () ->
                                new AvatarCatalog(
                                        "avatar-fixtures/skin-color", JsonMapper.builder().build()))
                .hasMessageContaining("base skin");
    }
}
