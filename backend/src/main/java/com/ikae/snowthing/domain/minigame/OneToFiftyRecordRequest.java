package com.ikae.snowthing.domain.minigame;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import com.ikae.snowthing.domain.member.validation.NicknamePolicy;

/** 1부터 50까지 사람이 누르는 데 몇 초는 걸리므로 너무 짧은 기록은 받지 않는다. */
public record OneToFiftyRecordRequest(
        @NotNull(message = NAME_MESSAGE)
                @Pattern(regexp = NicknamePolicy.REGEXP, message = NAME_MESSAGE)
                String name,
        @NotNull(message = TIME_MESSAGE)
                @Min(value = OneToFiftyRecordRequest.MIN_TIME_MS, message = TIME_MESSAGE)
                @Max(value = OneToFiftyRecordRequest.MAX_TIME_MS, message = TIME_MESSAGE)
                Integer timeMs) {

    public static final long MIN_TIME_MS = 5_000;
    public static final long MAX_TIME_MS = 3_600_000;
    private static final String NAME_MESSAGE = "이름은 2자 이상 10자 이하의 한글, 영문, 숫자로 입력해 주세요.";
    private static final String TIME_MESSAGE = "기록이 올바르지 않습니다.";
}
