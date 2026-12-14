package com.ikae.snowthing.domain.auth.partner;

import java.util.HexFormat;

/** 파트너 알림 서명. {@code sha256=} + 소문자 hex {@code HMAC-SHA256(비밀값, timestamp + "." + 본문)}. */
public final class PartnerWebhookSignature {

    public static final String TIMESTAMP_HEADER = "X-Snowthing-Timestamp";
    public static final String SIGNATURE_HEADER = "X-Snowthing-Signature";

    private PartnerWebhookSignature() {}

    public static String sign(String secret, long timestampSeconds, String body) {
        return "sha256="
                + HexFormat.of()
                        .formatHex(
                                PartnerSubjects.hmacSha256(secret, timestampSeconds + "." + body));
    }
}
