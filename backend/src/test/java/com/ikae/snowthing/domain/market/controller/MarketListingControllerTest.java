package com.ikae.snowthing.domain.market.controller;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ikae.snowthing.domain.admin.entity.SystemConfig;
import com.ikae.snowthing.domain.admin.repository.SystemConfigRepository;
import com.ikae.snowthing.domain.admin.service.SystemConfigService;
import com.ikae.snowthing.domain.market.dto.MarketListingCreateRequest;
import com.ikae.snowthing.domain.market.entity.MarketCategory;
import com.ikae.snowthing.domain.market.entity.ProductCondition;
import com.ikae.snowthing.domain.market.entity.TransactionMethod;
import com.ikae.snowthing.domain.market.repository.MarketCategoryRepository;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.post.entity.PostCategory;
import com.ikae.snowthing.domain.post.repository.PostCategoryRepository;
import com.ikae.snowthing.global.security.BotDelegatedUserDetails;
import com.ikae.snowthing.global.security.CustomUserDetails;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MarketListingControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private MemberRepository memberRepository;
    @Autowired private PostCategoryRepository postCategoryRepository;
    @Autowired private MarketCategoryRepository marketCategoryRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private SystemConfigRepository systemConfigRepository;
    @Autowired private SystemConfigService systemConfigService;

    private CustomUserDetails userDetails;

    @BeforeEach
    void setUp() {
        postCategoryRepository
                .findByCode("MARKET")
                .orElseGet(
                        () ->
                                postCategoryRepository.save(
                                        PostCategory.builder()
                                                .code("MARKET")
                                                .name("중고장터")
                                                .build()));
        marketCategoryRepository
                .findByCode("SNOWBOARD")
                .orElseGet(
                        () ->
                                marketCategoryRepository.save(
                                        MarketCategory.builder()
                                                .code("SNOWBOARD")
                                                .name("스노보드")
                                                .sortOrder(1)
                                                .active(true)
                                                .build()));
        Member member =
                memberRepository.save(
                        Member.builder()
                                .email("market-controller@test.com")
                                .nickname("장터판매자")
                                .role(Role.ROLE_USER)
                                .build());
        userDetails = new CustomUserDetails(member);
    }

    @Test
    void delegatedBotCannotReadSellerContactOrReceiveWriterPrivileges() throws Exception {
        String publicId = createListing();
        var delegated = new BotDelegatedUserDetails(userDetails.getMember());
        mockMvc.perform(get("/api/v1/market-listings/{publicId}", publicId).with(user(delegated)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contact").doesNotExist())
                .andExpect(jsonPath("$.canEdit").value(false))
                .andExpect(jsonPath("$.canDelete").value(false));
        mockMvc.perform(get("/api/v1/market-listings/{publicId}", publicId).with(user(userDetails)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contact").value("010-1234-5678"))
                .andExpect(jsonPath("$.canEdit").value(true));
    }

    @Test
    void 한_글자나_50자를_넘는_검색어는_게시판_검색과_같은_400() throws Exception {
        mockMvc.perform(
                        get("/api/v1/market-listings")
                                .param("keyword", "보")
                                .with(user(userDetails)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("POST_010"));
        mockMvc.perform(
                        get("/api/v1/market-listings")
                                .param("keyword", "가".repeat(51))
                                .with(user(userDetails)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("POST_010"));
    }

    @Test
    void 두_글자_검색어와_검색어_없는_목록은_200() throws Exception {
        mockMvc.perform(
                        get("/api/v1/market-listings")
                                .param("keyword", "보드")
                                .with(user(userDetails)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/market-listings").with(user(userDetails)))
                .andExpect(status().isOk());
    }

    @Test
    void 공개_미리보기는_비로그인도_조회할_수_있다() throws Exception {
        mockMvc.perform(get("/api/v1/market-listings/preview").with(anonymous()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());
    }

    @Test
    void 공유_미리보기는_비로그인도_제목과_가격만_조회한다() throws Exception {
        String publicId = createListing();
        mockMvc.perform(
                        get("/api/v1/market-listings/{publicId}/share-preview", publicId)
                                .with(anonymous()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").isNotEmpty())
                .andExpect(jsonPath("$.price").isNumber())
                .andExpect(jsonPath("$.content").doesNotExist())
                .andExpect(jsonPath("$.contact").doesNotExist());
    }

    @Test
    void 비회원_열람을_허용하면_비로그인도_목록과_상세와_댓글을_본다() throws Exception {
        setMarketGuestAccess(true);
        String publicId = createListing();

        mockMvc.perform(get("/api/v1/market-listings").with(anonymous()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/market-listings/{publicId}", publicId).with(anonymous()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contact").value("010-1234-5678"))
                .andExpect(jsonPath("$.canEdit").value(false));
        mockMvc.perform(get("/api/v1/posts/{publicId}/comments", publicId).with(anonymous()))
                .andExpect(status().isOk());
    }

    @Test
    void 비회원_열람을_끄면_비로그인_목록과_상세와_댓글을_거부한다() throws Exception {
        setMarketGuestAccess(false);
        String publicId = createListing();

        mockMvc.perform(get("/api/v1/market-listings").with(anonymous()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/market-listings/{publicId}", publicId).with(anonymous()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/posts/{publicId}/comments", publicId).with(anonymous()))
                .andExpect(status().isUnauthorized());
    }

    /** 설정 캐시는 트랜잭션과 함께 되돌아가지 않으므로 기본값으로 돌려 둔다. */
    @AfterEach
    void resetMarketGuestAccess() {
        setMarketGuestAccess(true);
    }

    private void setMarketGuestAccess(boolean enabled) {
        systemConfigRepository.save(
                new SystemConfig(
                        SystemConfigService.KEY_MARKET_GUEST_ACCESS_ENABLED,
                        String.valueOf(enabled),
                        "BOOLEAN",
                        "중고장터 비로그인 열람 허용 여부",
                        "TEST"));
        systemConfigService.updateConfig(
                SystemConfigService.KEY_MARKET_GUEST_ACCESS_ENABLED,
                String.valueOf(enabled),
                "TEST");
    }

    @Test
    void 판매글_등록은_CSRF_토큰이_없으면_거부한다() throws Exception {
        MarketListingCreateRequest request = validRequest();

        mockMvc.perform(
                        post("/api/v1/market-listings")
                                .with(user(userDetails))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }

    @Test
    void 회원은_판매글을_등록하고_상세를_조회할_수_있다() throws Exception {
        MarketListingCreateRequest request = validRequest();

        String response =
                mockMvc.perform(
                                post("/api/v1/market-listings")
                                        .with(csrf())
                                        .with(user(userDetails))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(objectMapper.writeValueAsString(request)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.tradeStatus").value("ON_SALE"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String publicId = objectMapper.readTree(response).get("publicId").asText();

        mockMvc.perform(get("/api/v1/market-listings/{publicId}", publicId).with(user(userDetails)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.title").value("데크 판매합니다"))
                .andExpect(jsonPath("$.contact").value("010-1234-5678"))
                .andExpect(jsonPath("$.canEdit").value(true));
    }

    @Test
    void 일반_게시글_상세와_추천_API로_판매글_정책을_우회할_수_없다() throws Exception {
        String publicId = createListing();

        mockMvc.perform(get("/api/v1/posts/{publicId}", publicId).with(user(userDetails)))
                .andExpect(status().isNotFound());

        mockMvc.perform(
                        put("/api/v1/posts/{publicId}/reaction", publicId)
                                .queryParam("type", "LIKE")
                                .with(csrf())
                                .with(user(userDetails)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MARKET_007"));
    }

    @Test
    void 판매글_댓글은_익명_작성을_거부한다() throws Exception {
        String publicId = createListing();

        mockMvc.perform(
                        post("/api/v1/posts/{publicId}/comments", publicId)
                                .with(csrf())
                                .with(user(userDetails))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "content": "익명 댓글",
                                          "isAnonymous": true
                                        }
                                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MARKET_008"));
    }

    @Test
    void 공개_미리보기는_제목까지만_노출한다() throws Exception {
        createListing();

        mockMvc.perform(get("/api/v1/market-listings/preview").with(anonymous()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].publicId").isString())
                .andExpect(jsonPath("$.items[0].title").isString())
                .andExpect(jsonPath("$.items[0].price").doesNotExist())
                .andExpect(jsonPath("$.items[0].productCondition").doesNotExist())
                .andExpect(jsonPath("$.items[0].tradeStatus").doesNotExist())
                .andExpect(jsonPath("$.items[0].contact").doesNotExist())
                .andExpect(jsonPath("$.items[0].seller").doesNotExist());
    }

    @Test
    void 이천만원을_넘는_가격은_거부한다() throws Exception {
        MarketListingCreateRequest request =
                new MarketListingCreateRequest(
                        "SNOWBOARD",
                        "비정상 가격",
                        "본문",
                        ProductCondition.GOOD,
                        TransactionMethod.DIRECT,
                        20_000_001L,
                        false,
                        false,
                        "contact",
                        List.of());

        mockMvc.perform(
                        post("/api/v1/market-listings")
                                .with(csrf())
                                .with(user(userDetails))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MARKET_004"));
    }

    @Test
    void 작성자는_새_영속성_컨텍스트에서_판매글을_삭제할_수_있다() throws Exception {
        String publicId = createListing();
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(
                        delete("/api/v1/market-listings/{publicId}", publicId)
                                .with(csrf())
                                .with(user(userDetails)))
                .andExpect(status().isNoContent());
        entityManager.flush();
        entityManager.clear();
        mockMvc.perform(get("/api/v1/market-listings/{publicId}", publicId).with(user(userDetails)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/market-listings").with(user(userDetails)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void 다른_회원은_판매글을_삭제할_수_없다() throws Exception {
        String publicId = createListing();
        Member other =
                memberRepository.save(
                        Member.builder()
                                .email("market-other@test.com")
                                .nickname("다른판매자")
                                .role(Role.ROLE_USER)
                                .build());
        CustomUserDetails otherUser = new CustomUserDetails(other);
        entityManager.flush();
        entityManager.clear();
        mockMvc.perform(
                        delete("/api/v1/market-listings/{publicId}", publicId)
                                .with(csrf())
                                .with(user(otherUser)))
                .andExpect(status().isForbidden());
    }

    @Test
    void 관리자는_판매글을_삭제할_수_있다() throws Exception {
        String publicId = createListing();
        Member admin =
                memberRepository.save(
                        Member.builder()
                                .email("market-admin@test.com")
                                .nickname("장터관리자")
                                .role(Role.ROLE_ADMIN)
                                .build());
        CustomUserDetails adminUser = new CustomUserDetails(admin);
        entityManager.flush();
        entityManager.clear();
        mockMvc.perform(
                        delete("/api/v1/market-listings/{publicId}", publicId)
                                .with(csrf())
                                .with(user(adminUser)))
                .andExpect(status().isNoContent());
    }

    @Test
    void 거래상태_변경은_카테고리에_낙관적_잠금을_전파하지_않는다() throws Exception {
        String publicId = createListing();
        entityManager.flush();
        entityManager.clear();
        mockMvc.perform(
                        patch("/api/v1/market-listings/{publicId}/trade-status", publicId)
                                .with(csrf())
                                .with(user(userDetails))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"tradeStatus\":\"SOLD\",\"version\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tradeStatus").value("SOLD"));
    }

    @Test
    void 판매_완료_글은_기본_목록에서_빠지고_includeSold면_보인다() throws Exception {
        String publicId = createListing();
        mockMvc.perform(
                        patch("/api/v1/market-listings/{publicId}/trade-status", publicId)
                                .with(csrf())
                                .with(user(userDetails))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"tradeStatus\":\"SOLD\",\"version\":0}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/market-listings").param("size", "50").with(user(userDetails)))
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.content[*].publicId")
                                .value(
                                        org.hamcrest.Matchers.not(
                                                org.hamcrest.Matchers.hasItem(publicId))));
        mockMvc.perform(
                        get("/api/v1/market-listings")
                                .param("size", "50")
                                .param("includeSold", "true")
                                .with(user(userDetails)))
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.content[*].publicId")
                                .value(org.hamcrest.Matchers.hasItem(publicId)));
    }

    private String createListing() throws Exception {
        String response =
                mockMvc.perform(
                                post("/api/v1/market-listings")
                                        .with(csrf())
                                        .with(user(userDetails))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(objectMapper.writeValueAsString(validRequest())))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return objectMapper.readTree(response).get("publicId").asText();
    }

    private MarketListingCreateRequest validRequest() {
        return new MarketListingCreateRequest(
                "SNOWBOARD",
                "데크 판매합니다",
                "사용감이 조금 있습니다.",
                ProductCondition.GOOD,
                TransactionMethod.BOTH,
                350_000L,
                true,
                false,
                "010-1234-5678",
                List.of());
    }
}
