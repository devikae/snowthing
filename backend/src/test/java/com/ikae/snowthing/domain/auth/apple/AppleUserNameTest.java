package com.ikae.snowthing.domain.auth.apple;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AppleUserNameTest {

    @Test
    @DisplayName("한글 이름은 성과 이름을 붙이고, 그 밖은 이름 성 순서로 띄운다")
    void fromFormUser() {
        assertThat(
                        AppleUserName.fromFormUser(
                                "{\"name\":{\"firstName\":\"길동\",\"lastName\":\"홍\"},\"email\":\"a@b.c\"}"))
                .isEqualTo("홍길동");
        assertThat(
                        AppleUserName.fromFormUser(
                                "{\"name\":{\"firstName\":\"John\",\"lastName\":\"Smith\"}}"))
                .isEqualTo("John Smith");
    }

    @Test
    @DisplayName("이름이 없거나 깨진 값은 null이다")
    void missing() {
        assertThat(AppleUserName.fromFormUser(null)).isNull();
        assertThat(AppleUserName.fromFormUser("not json")).isNull();
        assertThat(AppleUserName.fromFormUser("{\"email\":\"a@b.c\"}")).isNull();
        assertThat(AppleUserName.clean("   ")).isNull();
        assertThat(AppleUserName.clean(null)).isNull();
    }
}
