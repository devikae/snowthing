package com.ikae.snowthing.domain.auth.apple;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Apple이 처음 로그인 때만 주는 이름을 한 문자열로 만든다(IKA-150). 한글 이름은 성과 이름을 띄우지 않고 붙이고(홍길동), 그 밖은 이름 성 순서로 띄운다(John
 * Smith).
 */
public final class AppleUserName {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MAX_LENGTH = 50;

    private AppleUserName() {}

    /** 웹 form_post의 {@code user} 값({"name":{"firstName","lastName"},"email"}). 없거나 깨졌으면 null. */
    public static String fromFormUser(String userJson) {
        if (userJson == null || userJson.isBlank() || userJson.length() > 2000) {
            return null;
        }
        try {
            JsonNode name = MAPPER.readTree(userJson).path("name");
            String first = name.path("firstName").asText("").trim();
            String last = name.path("lastName").asText("").trim();
            return hasHangul(first + last) ? join(last + first) : join(first + " " + last);
        } catch (Exception exception) {
            return null;
        }
    }

    /** 네이티브 앱이 보낸 이름 하나. 공백 정리와 길이 제한만 한다. */
    public static String clean(String fullName) {
        return join(fullName == null ? "" : fullName);
    }

    private static boolean hasHangul(String value) {
        return value.chars()
                .anyMatch(ch -> Character.UnicodeScript.of(ch) == Character.UnicodeScript.HANGUL);
    }

    private static String join(String value) {
        String joined = value.strip().replaceAll("\\s+", " ");
        if (joined.isEmpty()) {
            return null;
        }
        return joined.length() > MAX_LENGTH ? joined.substring(0, MAX_LENGTH) : joined;
    }
}
