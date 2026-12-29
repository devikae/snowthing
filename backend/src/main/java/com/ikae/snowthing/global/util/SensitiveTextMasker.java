package com.ikae.snowthing.global.util;

import java.util.regex.Pattern;

/** 외부 LLM이나 임베딩 서비스로 보내기 전에 이메일, 전화번호, 토큰 모양의 문자열을 가린다. 이름이나 주소 같은 자유로운 표현은 가리지 못한다. */
public final class SensitiveTextMasker {

    private static final Pattern EMAIL =
            Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE =
            Pattern.compile(
                    "(?<!\\d)(?:\\+?82[-. ]?)?0?1[016789][-. ]?\\d{3,4}[-. ]?\\d{4}(?!\\d)");
    private static final Pattern JWT =
            Pattern.compile("eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}");
    private static final Pattern SECRET =
            Pattern.compile("\\b(?:sk-|ghp_|github_pat_|AKIA|AIza)[A-Za-z0-9_-]{12,}");

    private SensitiveTextMasker() {}

    public static String mask(String text) {
        String masked = JWT.matcher(text).replaceAll("[토큰]");
        masked = SECRET.matcher(masked).replaceAll("[토큰]");
        masked = EMAIL.matcher(masked).replaceAll("[이메일]");
        return PHONE.matcher(masked).replaceAll("[전화번호]");
    }
}
