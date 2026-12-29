package com.ikae.snowthing.domain.search.semantic;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.HexFormat;
import java.util.Locale;

/** 띄어쓰기 수, 대소문자, 끝의 문장 부호만 다른 질문을 같은 질문으로 본다. 뜻이 비슷한 질문은 묶지 않는다. */
public final class QueryNormalizer {

    private QueryNormalizer() {}

    public static String normalize(String query) {
        return Normalizer.normalize(query, Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ")
                .replaceAll("[?!.~\\s]+$", "")
                .strip();
    }

    /** 캐시 키용. 질문 원문이 Redis 키에 남지 않게 한다. */
    public static String sha256(String query) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(normalize(query).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
