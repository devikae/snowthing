package com.ikae.snowthing.domain.avatar.catalog;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * shared/avatar/items.json과 부위 PNG를 시작할 때 읽어 둔다. 납품 규격(크기, 알파, 피부 기준색)을 어기면 앱이 뜨지 않게 해서 잘못된 에셋이
 * 배포되지 않도록 한다.
 */
@Component
public class AvatarCatalog {

    private static final Set<AvatarSlot> SKIN_SLOTS = Set.of(AvatarSlot.FACE);

    /** 피부 기준색 목록과 같은 순서의 톤별 색 목록. 몸과 얼굴 레이어의 기준색을 이 색으로 바꿔 끼운다. */
    public record SkinTone(String code, List<Integer> colors) {}

    private final String root;
    private final int version;
    private final int charW;
    private final int charH;
    private final int bgW;
    private final int bgH;
    private final int anchorX;
    private final int anchorY;
    private final int scale;
    private final int[] iconCrop;
    private final int iconBackground;
    private final List<AvatarSlot> layers;
    private final SkinTone baseSkin;
    private final Map<String, SkinTone> skinTones;
    private final Map<String, AvatarItem> items;
    private final Map<AvatarSlot, String> defaults;
    private final Map<String, BufferedImage> images = new HashMap<>();
    private final BufferedImage body;

    @Autowired
    public AvatarCatalog(ObjectMapper objectMapper) {
        this("avatar", objectMapper);
    }

    AvatarCatalog(String root, ObjectMapper objectMapper) {
        this.root = root;
        JsonNode json;
        try (InputStream in = new ClassPathResource(root + "/items.json").getInputStream()) {
            json = objectMapper.readTree(in);
        } catch (IOException exception) {
            throw new IllegalStateException("avatar catalog missing: " + root, exception);
        }
        version = json.get("version").asInt();
        JsonNode canvas = json.get("canvas");
        // 캔버스 크기는 목록 파일이 정한다. 에셋 화풍이 바뀌어도 코드는 그대로 둔다.
        charW = canvas.get("character").get(0).asInt();
        charH = canvas.get("character").get(1).asInt();
        bgW = canvas.get("background").get(0).asInt();
        bgH = canvas.get("background").get(1).asInt();
        anchorX = canvas.get("anchor").get(0).asInt();
        anchorY = canvas.get("anchor").get(1).asInt();
        scale = canvas.get("scale").asInt();
        iconCrop = new int[4];
        for (int i = 0; i < 4; i++) iconCrop[i] = canvas.get("iconCrop").get(i).asInt();
        iconBackground = rgb(canvas.get("iconBackground").asString());

        List<AvatarSlot> order = new ArrayList<>();
        json.get("layers").forEach(node -> order.add(layerSlot(node.asString())));
        layers = Collections.unmodifiableList(order);

        baseSkin = new SkinTone("base", colors(json.get("baseSkin")));

        Map<String, SkinTone> tones = new LinkedHashMap<>();
        Map<String, AvatarItem> all = new LinkedHashMap<>();
        for (JsonNode tone : json.get("skinTones")) {
            String code = tone.get("code").asString();
            List<Integer> toneColors = colors(tone.get("colors"));
            if (toneColors.size() != baseSkin.colors().size())
                throw new IllegalStateException("skin tone color count mismatch: " + code);
            tones.put(code, new SkinTone(code, toneColors));
            all.put(
                    code,
                    new AvatarItem(
                            code, AvatarSlot.SKIN, tone.get("name").asString(), null, false));
        }
        skinTones = Collections.unmodifiableMap(tones);

        for (JsonNode node : json.get("items")) {
            String code = node.get("code").asString();
            AvatarSlot slot = AvatarSlot.valueOf(node.get("slot").asString());
            JsonNode unlockNode = node.get("unlock");
            AvatarItem.Unlock unlock =
                    unlockNode == null || unlockNode.isNull()
                            ? null
                            : new AvatarItem.Unlock(
                                    AvatarItem.UnlockType.valueOf(
                                            unlockNode.get("type").asString()),
                                    unlockNode.get("count").asInt());
            boolean hidden = node.has("hidden") && node.get("hidden").asBoolean();
            if (code.length() > 60
                    || all.put(
                                    code,
                                    new AvatarItem(
                                            code,
                                            slot,
                                            node.get("name").asString(),
                                            unlock,
                                            hidden))
                            != null)
                throw new IllegalStateException("avatar item code invalid or duplicated: " + code);
            loadItemImages(code, slot);
        }
        items = Collections.unmodifiableMap(all);

        Map<AvatarSlot, String> defaultCodes = new EnumMap<>(AvatarSlot.class);
        json.get("defaults")
                .properties()
                .forEach(
                        entry ->
                                defaultCodes.put(
                                        AvatarSlot.valueOf(entry.getKey()),
                                        entry.getValue().asString()));
        defaults = Collections.unmodifiableMap(defaultCodes);
        body = load("body/base", charW, charH, true);
        // 기본 조합 자체가 유효해야 처음 옷장을 여는 회원이 막히지 않는다.
        validate(defaults);
    }

    private void loadItemImages(String code, AvatarSlot slot) {
        if (slot == AvatarSlot.SKIN) return;
        if (slot == AvatarSlot.BACKGROUND) {
            images.put(code, load(code, bgW, bgH, false));
            return;
        }
        boolean skinAllowed = SKIN_SLOTS.contains(slot);
        images.put(code, load(code, charW, charH, skinAllowed));
        // 비니 아래 변형은 있을 때만 쓴다. 없으면 기본 헤어를 그대로 그린다(모자가 위에 덮이는 순서).
        if (slot == AvatarSlot.HAIR
                && new ClassPathResource(root + "/" + code + ".hat.png").exists())
            images.put(code + ".hat", load(code + ".hat", charW, charH, false));
    }

    private BufferedImage load(String path, int width, int height, boolean skinAllowed) {
        BufferedImage image;
        try (InputStream in = new ClassPathResource(root + "/" + path + ".png").getInputStream()) {
            image = ImageIO.read(in);
        } catch (IOException exception) {
            throw new IllegalStateException("avatar asset missing: " + path, exception);
        }
        if (image == null || image.getWidth() != width || image.getHeight() != height)
            throw new IllegalStateException("avatar asset size invalid: " + path);
        BufferedImage argb = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        argb.getGraphics().drawImage(image, 0, 0, null);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int pixel = argb.getRGB(x, y);
                int alpha = pixel >>> 24;
                if (alpha != 0 && alpha != 255)
                    throw new IllegalStateException("avatar asset has partial alpha: " + path);
                if (alpha == 255 && !skinAllowed && isBaseSkin(pixel & 0xFFFFFF))
                    throw new IllegalStateException("avatar asset uses base skin color: " + path);
            }
        }
        return argb;
    }

    private boolean isBaseSkin(int rgb) {
        return baseSkin != null && baseSkin.colors().contains(rgb);
    }

    private static AvatarSlot layerSlot(String name) {
        return "BODY".equals(name) ? null : AvatarSlot.valueOf(name);
    }

    private static List<Integer> colors(JsonNode array) {
        List<Integer> colors = new ArrayList<>();
        array.forEach(node -> colors.add(rgb(node.asString())));
        return List.copyOf(colors);
    }

    private static int rgb(String hex) {
        return Integer.parseInt(hex.substring(1), 16);
    }

    /** 요청 코드를 칸별로 검증한다. 보유 여부는 서비스가 확인한다. */
    public AvatarOutfit validate(Map<AvatarSlot, String> requested) {
        Map<AvatarSlot, String> codes = new EnumMap<>(AvatarSlot.class);
        for (AvatarSlot slot : AvatarSlot.values()) {
            String code = requested.get(slot);
            if (code == null || code.isBlank()) {
                if (!slot.optional()) throw new CustomException(ErrorCode.AVATAR_ITEM_INVALID);
                continue;
            }
            AvatarItem item = items.get(code);
            if (item == null || item.slot() != slot || item.hidden())
                throw new CustomException(ErrorCode.AVATAR_ITEM_INVALID);
            codes.put(slot, code);
        }
        return new AvatarOutfit(codes);
    }

    public AvatarOutfit defaultOutfit() {
        return validate(defaults);
    }

    /**
     * 저장된 착용 코드 중 지금 목록에 없는 코드(그림체를 바꾸며 지운 아이템 등)를 기본 착용으로 바꾼다. 비울 수 있는 칸은 비운다. 옷장이 없는 그림을 불러오지 않게
     * 한다.
     */
    public Map<AvatarSlot, String> current(Map<AvatarSlot, String> stored) {
        Map<AvatarSlot, String> codes = new EnumMap<>(AvatarSlot.class);
        for (AvatarSlot slot : AvatarSlot.values()) {
            String code = stored.get(slot);
            AvatarItem item = code == null ? null : items.get(code);
            if (item != null && item.slot() == slot && !item.hidden()) codes.put(slot, code);
            else if (!slot.optional()) codes.put(slot, defaults.get(slot));
        }
        return codes;
    }

    public AvatarOutfit fromStored(Map<AvatarSlot, String> stored) {
        return new AvatarOutfit(stored);
    }

    public Collection<AvatarItem> items() {
        return items.values();
    }

    public AvatarItem item(String code) {
        return items.get(code);
    }

    public int version() {
        return version;
    }

    public int charW() {
        return charW;
    }

    public int charH() {
        return charH;
    }

    public int bgW() {
        return bgW;
    }

    public int bgH() {
        return bgH;
    }

    int anchorX() {
        return anchorX;
    }

    int anchorY() {
        return anchorY;
    }

    int scale() {
        return scale;
    }

    int[] iconCrop() {
        return iconCrop.clone();
    }

    int iconBackground() {
        return iconBackground;
    }

    /** null은 몸(머리와 얼굴 피부) 레이어다. */
    List<AvatarSlot> layers() {
        return layers;
    }

    SkinTone baseSkin() {
        return baseSkin;
    }

    SkinTone skinTone(String code) {
        return skinTones.get(code);
    }

    BufferedImage body() {
        return body;
    }

    BufferedImage image(String key) {
        return images.get(key);
    }
}
