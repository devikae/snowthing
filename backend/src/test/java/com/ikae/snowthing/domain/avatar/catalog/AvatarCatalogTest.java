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
        assertThat(catalog.items()).hasSizeGreaterThan(30);
        assertThat(catalog.defaultOutfit().get(AvatarSlot.JACKET)).isNotBlank();
        // 필수 칸마다 무료 아이템이 하나 이상 있어야 처음 온 회원이 고를 수 있다.
        for (AvatarSlot slot : AvatarSlot.values()) {
            if (slot.optional()) continue;
            assertThat(catalog.items())
                    .anyMatch(item -> item.slot() == slot && item.free() && !item.hidden());
        }
    }

    @Test
    void rejectsWrongSlotUnknownCodeAndMissingRequiredSlot() {
        Map<AvatarSlot, String> wrongSlot = defaults();
        wrongSlot.put(AvatarSlot.JACKET, catalog.defaultOutfit().get(AvatarSlot.PANTS));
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
    void storedCodesRemovedFromCatalogFallBackToDefaults() {
        Map<AvatarSlot, String> stored = defaults();
        // 이전 그림체에서 쓰던 코드는 목록에 없다.
        stored.put(AvatarSlot.JACKET, "jacket/686-limestone");
        stored.put(AvatarSlot.BEANIE, "beanie/686-kanji-limestone");
        stored.put(AvatarSlot.HAIR, catalog.defaultOutfit().get(AvatarSlot.HAIR));

        Map<AvatarSlot, String> current = catalog.current(stored);

        assertThat(current.get(AvatarSlot.JACKET))
                .isEqualTo(catalog.defaultOutfit().get(AvatarSlot.JACKET));
        assertThat(current.get(AvatarSlot.BEANIE)).isNull();
        assertThat(current.get(AvatarSlot.HAIR))
                .isEqualTo(catalog.defaultOutfit().get(AvatarSlot.HAIR));
        catalog.validate(current);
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
    void composesSixTimesScaledIconAndFullImage() throws Exception {
        AvatarComposer.Composed composed = composer.compose(catalog.defaultOutfit());
        BufferedImage icon = ImageIO.read(new ByteArrayInputStream(composed.icon()));
        BufferedImage full = ImageIO.read(new ByteArrayInputStream(composed.full()));
        // 크기는 목록 파일(items.json)의 캔버스 값을 따른다: 48x48 배경과 32x32 머리 크롭을 6배로 키운다.
        assertThat(icon.getWidth()).isEqualTo(192);
        assertThat(icon.getHeight()).isEqualTo(192);
        assertThat(full.getWidth()).isEqualTo(288);
        assertThat(full.getHeight()).isEqualTo(288);
    }

    @Test
    void beanieCoversHairCrownAndBareHeadShowsHair() {
        Map<AvatarSlot, String> bare = defaults();
        bare.remove(AvatarSlot.BEANIE);
        int crownBare = composer.character(catalog.validate(bare)).getRGB(20, 8);
        int crownWorn = composer.character(catalog.defaultOutfit()).getRGB(20, 8);
        // 비니를 벗으면 정수리에 머리카락이, 쓰면 비니가 보인다.
        assertThat(crownBare >>> 24).isEqualTo(255);
        assertThat(crownBare).isNotEqualTo(crownWorn);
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
