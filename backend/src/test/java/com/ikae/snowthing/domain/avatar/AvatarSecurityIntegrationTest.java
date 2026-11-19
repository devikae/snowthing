package com.ikae.snowthing.domain.avatar;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.ikae.snowthing.domain.image.service.ImageService;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.repository.MemberRepository;

@SpringBootTest
@AutoConfigureMockMvc
class AvatarSecurityIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired MemberRepository members;
    @MockitoBean ImageService images;

    @Test
    void cardIsPublicButWardrobeAndSaveRequireLogin() throws Exception {
        Member member =
                members.saveAndFlush(
                        Member.builder()
                                .email("avatar-sec-" + UUID.randomUUID() + "@example.test")
                                .nickname("sec-" + UUID.randomUUID().toString().substring(0, 8))
                                .build());
        try {
            mvc.perform(get("/api/v1/members/" + member.getPublicId() + "/avatar-card"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.nickname").value(member.getNickname()))
                    .andExpect(jsonPath("$.fullImageUrl").doesNotExist());
            mvc.perform(get("/api/v1/members/" + UUID.randomUUID() + "/avatar-card"))
                    .andExpect(status().isNotFound());

            mvc.perform(get("/api/v1/members/me/avatar/wardrobe"))
                    .andExpect(status().isUnauthorized());
            mvc.perform(
                            put("/api/v1/members/me/avatar")
                                    .with(csrf())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"items\":{}}"))
                    .andExpect(status().isUnauthorized());
        } finally {
            members.deleteById(member.getId());
        }
    }
}
