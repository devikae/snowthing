package com.ikae.snowthing.domain.avatar.catalog;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import javax.imageio.ImageIO;

import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

/** 부위 PNG를 목록의 레이어 순서대로 겹쳐 아이콘(얼굴 크롭)과 전신(배경 포함) PNG를 만든다. 확대는 최근접 보간 정수배만 해서 도트가 번지지 않게 한다. */
@Component
@RequiredArgsConstructor
public class AvatarComposer {
    private final AvatarCatalog catalog;

    public record Composed(byte[] icon, byte[] full) {}

    public String iconHash(AvatarOutfit outfit) {
        return hash(outfit.canonical(catalog.version(), false));
    }

    public String fullHash(AvatarOutfit outfit) {
        return hash(outfit.canonical(catalog.version(), true));
    }

    public Composed compose(AvatarOutfit outfit) {
        BufferedImage character = character(outfit);

        int[] crop = catalog.iconCrop();
        BufferedImage icon = new BufferedImage(crop[2], crop[3], BufferedImage.TYPE_INT_ARGB);
        Graphics2D iconGraphics = icon.createGraphics();
        iconGraphics.setColor(new java.awt.Color(catalog.iconBackground()));
        iconGraphics.fillRect(0, 0, crop[2], crop[3]);
        iconGraphics.drawImage(character, -crop[0], -crop[1], null);
        iconGraphics.dispose();

        BufferedImage full =
                new BufferedImage(catalog.bgW(), catalog.bgH(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D fullGraphics = full.createGraphics();
        fullGraphics.drawImage(catalog.image(outfit.get(AvatarSlot.BACKGROUND)), 0, 0, null);
        fullGraphics.drawImage(character, catalog.anchorX(), catalog.anchorY(), null);
        fullGraphics.dispose();

        return new Composed(png(scale(icon)), png(scale(full)));
    }

    BufferedImage character(AvatarOutfit outfit) {
        BufferedImage character =
                new BufferedImage(catalog.charW(), catalog.charH(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = character.createGraphics();
        AvatarCatalog.SkinTone tone = catalog.skinTone(outfit.get(AvatarSlot.SKIN));
        for (AvatarSlot slot : catalog.layers()) {
            if (slot == AvatarSlot.BACKGROUND) continue;
            BufferedImage layer;
            if (slot == null) {
                layer = recolorSkin(catalog.body(), tone);
            } else {
                String code = outfit.get(slot);
                if (code == null) continue;
                layer = catalog.image(code);
                // 비니 아래 변형이 있는 헤어만 바꿔 그린다.
                if (slot == AvatarSlot.HAIR && outfit.get(AvatarSlot.BEANIE) != null) {
                    BufferedImage hat = catalog.image(code + ".hat");
                    if (hat != null) layer = hat;
                }
                if (slot == AvatarSlot.FACE) layer = recolorSkin(layer, tone);
            }
            graphics.drawImage(layer, 0, 0, null);
        }
        graphics.dispose();
        return character;
    }

    private BufferedImage recolorSkin(BufferedImage source, AvatarCatalog.SkinTone tone) {
        AvatarCatalog.SkinTone base = catalog.baseSkin();
        BufferedImage copy =
                new BufferedImage(
                        source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                int pixel = source.getRGB(x, y);
                int rgb = pixel & 0xFFFFFF;
                int alpha = pixel & 0xFF000000;
                if (alpha != 0) {
                    int index = base.colors().indexOf(rgb);
                    if (index >= 0) rgb = tone.colors().get(index);
                }
                copy.setRGB(x, y, alpha | rgb);
            }
        }
        return copy;
    }

    private BufferedImage scale(BufferedImage source) {
        int factor = catalog.scale();
        BufferedImage scaled =
                new BufferedImage(
                        source.getWidth() * factor,
                        source.getHeight() * factor,
                        BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = scaled.createGraphics();
        graphics.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        graphics.drawImage(source, 0, 0, scaled.getWidth(), scaled.getHeight(), null);
        graphics.dispose();
        return scaled;
    }

    private static byte[] png(BufferedImage image) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (!ImageIO.write(image, "png", out))
                throw new IllegalStateException("png writer missing");
            return out.toByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static String hash(String canonical) {
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256")
                            .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 32);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
