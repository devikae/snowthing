package com.ikae.snowthing.domain.practice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.repository.MemberWithdrawalRepository;
import com.ikae.snowthing.domain.post.entity.Post;
import com.ikae.snowthing.domain.post.entity.PostCategory;
import com.ikae.snowthing.domain.post.repository.PostCategoryRepository;
import com.ikae.snowthing.domain.post.repository.PostRepository;
import com.ikae.snowthing.domain.practice.entity.PracticeCategory;
import com.ikae.snowthing.domain.practice.entity.PracticeSkill;
import com.ikae.snowthing.domain.practice.entity.PracticeSkillStatus;
import com.ikae.snowthing.domain.practice.entity.PracticeSport;
import com.ikae.snowthing.domain.practice.repository.PracticeSkillRepository;
import com.ikae.snowthing.global.security.CustomUserDetails;

/**
 * 연습 스티커북을 실제 보안 필터와 MySQL 제약으로 확인한다 (IKA-124).
 *
 * <p>날짜는 실제 오늘(KST)에서 계산한다. 동시 요청 테스트가 다른 트랜잭션의 커밋을 봐야 하므로 테스트 트랜잭션으로 감싸지 않고 만든 행을 직접 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PracticeApiIntegrationTest {

    private static final String ME = "/api/v1/practice/me";
    private static final String STAMPS = ME + "/stamps";
    private static final String ADMIN = "/api/v1/admin/practice/skills";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transactions;
    @Autowired MemberRepository members;
    @Autowired PracticeSkillRepository skills;
    @Autowired PostRepository posts;
    @Autowired PostCategoryRepository postCategories;
    @Autowired MemberWithdrawalRepository withdrawalRepository;

    private final List<Long> memberIds = new ArrayList<>();
    private final List<Long> postIds = new ArrayList<>();
    private final List<String> skillCodes = new ArrayList<>();
    private Member owner;
    private Member other;
    private PracticeSkill ollie;
    private PracticeSkill carving;
    private PracticeSkill closed;
    private LocalDate today;

    @BeforeEach
    void setUp() {
        owner = saveMember("연습왕", Role.ROLE_USER);
        other = saveMember("구경꾼", Role.ROLE_USER);
        ollie = saveSkill(PracticeCategory.TRICK, "알리", 10, PracticeSkillStatus.OPEN);
        carving = saveSkill(PracticeCategory.RIDING, "카빙 턴", 10, PracticeSkillStatus.OPEN);
        closed = saveSkill(PracticeCategory.TRICK, "닫힌 기술", 20, PracticeSkillStatus.HIDDEN);
        today = LocalDate.now(ZoneId.of("Asia/Seoul"));
    }

    @AfterEach
    void tearDown() {
        for (Long id : postIds) {
            jdbc.update("DELETE FROM post WHERE post_id = ?", id);
        }
        for (Long id : memberIds) {
            jdbc.update("DELETE FROM practice_stamp WHERE member_id = ?", id);
            jdbc.update("DELETE FROM practice_profile WHERE member_id = ?", id);
            jdbc.update("DELETE FROM admin_action_log WHERE actor_member_id = ?", id);
            jdbc.update("DELETE FROM member WHERE member_id = ?", id);
        }
        for (String code : skillCodes) {
            jdbc.update(
                    "DELETE FROM practice_stamp WHERE practice_skill_id IN"
                            + " (SELECT practice_skill_id FROM practice_skill WHERE code = ?)",
                    code);
            jdbc.update("DELETE FROM practice_skill WHERE code = ?", code);
        }
    }

    @Test
    void 비로그인도_열린_기술과_팁을_본다() throws Exception {
        String body =
                mvc.perform(get("/api/v1/practice/skills"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        JsonNode list = objectMapper.readTree(body);
        List<String> codes = new ArrayList<>();
        list.forEach(node -> codes.add(node.get("code").asText()));

        assertThat(codes).contains(ollie.getCode(), carving.getCode());
        assertThat(codes).doesNotContain(closed.getCode());
        JsonNode first = find(list, ollie.getCode());
        assertThat(first.get("tips").size()).isEqualTo(2);
        assertThat(first.get("category").asText()).isEqualTo("TRICK");
    }

    @Test
    void 비로그인은_내_스티커북과_도장을_쓸_수_없다() throws Exception {
        mvc.perform(get(ME)).andExpect(status().isUnauthorized());
        mvc.perform(
                        post(STAMPS)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(stampBody(ollie, today)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 같은_날_여러_번_찍어도_하루로_센다() throws Exception {
        stamp(owner, ollie, today).andExpect(status().isOk());
        stamp(owner, ollie, today)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.progress[0].code").value(ollie.getCode()))
                .andExpect(jsonPath("$.progress[0].days").value(1))
                .andExpect(jsonPath("$.progress[0].level").value(1));

        stamp(owner, ollie, today.minusDays(1)).andExpect(status().isOk());
        stamp(owner, ollie, today.minusDays(2))
                .andExpect(jsonPath("$.progress[0].days").value(3))
                .andExpect(jsonPath("$.progress[0].level").value(2))
                .andExpect(jsonPath("$.recentStamps.length()").value(3))
                .andExpect(jsonPath("$.practicedDays").value(3));

        assertThat(stampCount(owner)).isEqualTo(3);
    }

    @Test
    void 연습한_날은_기술_수가_아니라_서로_다른_날_수다() throws Exception {
        stamp(owner, ollie, today);
        stamp(owner, carving, today)
                .andExpect(jsonPath("$.progress.length()").value(2))
                .andExpect(jsonPath("$.practicedDays").value(1));
        stamp(owner, carving, today.minusDays(1)).andExpect(jsonPath("$.practicedDays").value(2));

        setStatus(carving, PracticeSkillStatus.HIDDEN);
        mvc.perform(get(ME).with(user(details(owner))))
                .andExpect(jsonPath("$.practicedDays").value(1));
    }

    @Test
    void 다른_회원은_내_도장을_취소할_수_없다() throws Exception {
        stamp(owner, ollie, today).andExpect(status().isOk());

        cancel(other, ollie, today).andExpect(status().isOk());

        assertThat(stampCount(owner)).isEqualTo(1);
        assertThat(stampCount(other)).isZero();
    }

    @Test
    void 동시에_찍어도_도장은_하나다() throws Exception {
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                Callable<Integer> call =
                        () -> {
                            start.await();
                            return stamp(owner, ollie, today).andReturn().getResponse().getStatus();
                        };
                results.add(pool.submit(call));
            }
            start.countDown();
            for (Future<Integer> result : results) {
                assertThat(result.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(stampCount(owner)).isEqualTo(1);
    }

    @Test
    void 오늘부터_3일_전까지만_찍고_취소한다() throws Exception {
        stamp(owner, ollie, today.minusDays(3)).andExpect(status().isOk());
        stamp(owner, ollie, today.minusDays(4))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRACTICE_003"));
        stamp(owner, ollie, today.plusDays(1))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRACTICE_003"));

        jdbc.update(
                "INSERT INTO practice_stamp (member_id, practice_skill_id, practiced_on, created_at)"
                        + " VALUES (?, ?, ?, NOW())",
                owner.getId(),
                ollie.getId(),
                today.minusDays(10));
        cancel(owner, ollie, today.minusDays(10))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRACTICE_003"));
        cancel(owner, ollie, today.minusDays(3))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recentStamps.length()").value(0))
                .andExpect(jsonPath("$.progress[0].days").value(1));
        assertThat(stampCount(owner)).isEqualTo(1);
    }

    @Test
    void 닫힌_기술은_새_도장을_받지_않고_기존_도장은_남는다() throws Exception {
        stamp(owner, closed, today)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRACTICE_002"));

        stamp(owner, ollie, today).andExpect(status().isOk());
        setStatus(ollie, PracticeSkillStatus.HIDDEN);

        stamp(owner, ollie, today.minusDays(1)).andExpect(jsonPath("$.code").value("PRACTICE_002"));
        mvc.perform(get(ME).with(user(details(owner))))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.progress.length()").value(0));
        assertThat(stampCount(owner)).isEqualTo(1);
    }

    @Test
    void 칭호는_연습한_기술만_고르고_익명_글에는_붙지_않는다() throws Exception {
        chooseTitle(owner, ollie.getCode())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRACTICE_004"));

        stamp(owner, ollie, today);
        chooseTitle(owner, ollie.getCode())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.titleSkillCode").value(ollie.getCode()));

        Post named = savePost(owner, false);
        Post anonymous = savePost(owner, true);
        mvc.perform(get("/api/v1/posts/" + named.getPublicId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.writer.practiceTitle.name").value(ollie.getName()))
                .andExpect(jsonPath("$.writer.practiceTitle.days").value(1));
        mvc.perform(get("/api/v1/posts/" + anonymous.getPublicId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.writer.practiceTitle").doesNotExist());

        setStatus(ollie, PracticeSkillStatus.HIDDEN);
        mvc.perform(get("/api/v1/posts/" + named.getPublicId()))
                .andExpect(jsonPath("$.writer.practiceTitle").doesNotExist());

        setStatus(ollie, PracticeSkillStatus.OPEN);
        chooseTitle(owner, null).andExpect(jsonPath("$.titleSkillCode").doesNotExist());
        mvc.perform(get("/api/v1/posts/" + named.getPublicId()))
                .andExpect(jsonPath("$.writer.practiceTitle").doesNotExist());
    }

    @Test
    void 공유를_켜면_날짜_없이_보이고_끄면_예전_링크가_죽는다() throws Exception {
        stamp(owner, ollie, today);
        stamp(owner, ollie, today.minusDays(1));
        stamp(owner, carving, today);
        chooseTitle(owner, carving.getCode());

        String token = enableShare(owner);
        assertThat(enableShare(owner)).isEqualTo(token);

        String body =
                mvc.perform(get("/api/v1/practice-shares/" + token))
                        .andExpect(status().isOk())
                        .andExpect(header().string("Cache-Control", "no-store"))
                        .andExpect(jsonPath("$.nickname").value(owner.getNickname()))
                        .andExpect(jsonPath("$.practicedDays").value(2))
                        .andExpect(jsonPath("$.titleSkillCode").value(carving.getCode()))
                        .andExpect(jsonPath("$.titles[0].code").value(carving.getCode()))
                        .andExpect(jsonPath("$.titles[1].code").value(ollie.getCode()))
                        .andExpect(jsonPath("$.titles[1].days").value(2))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(body).doesNotContain(today.toString());

        mvc.perform(get("/api/v1/practice/members/" + owner.getPublicId() + "/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shareToken").value(token))
                .andExpect(jsonPath("$.boardFilled").value(2))
                .andExpect(jsonPath("$.skiFilled").value(0))
                .andExpect(jsonPath("$.topSkillName").value(ollie.getName()))
                .andExpect(jsonPath("$.topSkillDays").value(2));

        mvc.perform(delete(ME + "/share").with(csrf()).with(user(details(owner))))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/practice-shares/" + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRACTICE_005"));
        mvc.perform(get("/api/v1/practice/members/" + owner.getPublicId() + "/summary"))
                .andExpect(status().isNotFound());

        assertThat(enableShare(owner)).isNotEqualTo(token);
    }

    @Test
    void 정지된_회원과_이상한_토큰은_404다() throws Exception {
        stamp(owner, ollie, today);
        String token = enableShare(owner);
        jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE member_id = ?", owner.getId());

        mvc.perform(get("/api/v1/practice-shares/" + token)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/practice/members/" + owner.getPublicId() + "/summary"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/practice-shares/not-a-token")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/practice/members/" + other.getPublicId() + "/summary"))
                .andExpect(status().isNotFound());
    }

    @Test
    void 탈퇴하면_도장과_설정_줄을_지운다() throws Exception {
        stamp(owner, ollie, today);
        enableShare(owner);

        transactions.executeWithoutResult(
                status ->
                        withdrawalRepository.erasePersonalData(
                                owner.getId(),
                                owner.getNickname(),
                                owner.getEmail(),
                                List.of(owner.getEmail()),
                                "withdrawn-" + owner.getId() + "@withdrawn.invalid",
                                LocalDateTime.now()));

        assertThat(stampCount(owner)).isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM practice_profile WHERE member_id = ?",
                                Integer.class,
                                owner.getId()))
                .isZero();
    }

    @Test
    void 관리자는_기술을_추가하고_옮기고_삭제하고_복구한다() throws Exception {
        Member admin = saveMember("관리자", Role.ROLE_ADMIN);
        String code =
                "T_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        skillCodes.add(code);
        String request =
                objectMapper.writeValueAsString(
                        Map.of(
                                "code", code,
                                "sport", "SKI",
                                "category", "PARK",
                                "name", "새 기술",
                                "tip1", "첫 팁",
                                "stickerImageUrl", "/images/practice/new.png"));

        mvc.perform(
                        post(ADMIN)
                                .with(csrf())
                                .with(user(details(other)))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(request))
                .andExpect(status().isForbidden());
        mvc.perform(
                        post(ADMIN)
                                .with(csrf())
                                .with(user(details(admin)))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(request))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sport").value("SKI"))
                .andExpect(jsonPath("$.category").value("PARK"))
                .andExpect(jsonPath("$.status").value("OPEN"));
        mvc.perform(
                        post(ADMIN)
                                .with(csrf())
                                .with(user(details(admin)))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(request))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADMIN_019"));

        // 같은 스티커북(스키 파크)의 이웃. 다른 종목, 다른 갈래 기술과는 순서를 바꾸지 않는다.
        String neighbor =
                "T_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        skillCodes.add(neighbor);
        skills.save(
                PracticeSkill.builder()
                        .sport(PracticeSport.SKI)
                        .category(PracticeCategory.PARK)
                        .code(neighbor)
                        .name("이웃 기술")
                        .tip1("첫 팁")
                        .sortOrder(-100)
                        .status(PracticeSkillStatus.OPEN)
                        .build());
        int before = skills.findByCode(code).orElseThrow().getSortOrder();
        mvc.perform(
                        post(ADMIN + "/" + code + "/move")
                                .param("direction", "UP")
                                .with(csrf())
                                .with(user(details(admin))))
                .andExpect(status().isOk());
        assertThat(skills.findByCode(code).orElseThrow().getSortOrder()).isLessThan(before);
        int moved = skills.findByCode(code).orElseThrow().getSortOrder();
        mvc.perform(
                        post(ADMIN + "/" + code + "/move")
                                .param("direction", "SIDEWAYS")
                                .with(csrf())
                                .with(user(details(admin))))
                .andExpect(status().isBadRequest());
        assertThat(skills.findByCode(code).orElseThrow().getSortOrder()).isEqualTo(moved);

        mvc.perform(delete(ADMIN + "/" + code).with(csrf()).with(user(details(admin))))
                .andExpect(status().isNoContent());
        stamp(owner, skills.findByCode(code).orElseThrow(), today).andExpect(status().isNotFound());
        mvc.perform(post(ADMIN + "/" + code + "/restore").with(csrf()).with(user(details(admin))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("HIDDEN"))
                .andExpect(jsonPath("$.deletedAt").doesNotExist());

        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM admin_action_log WHERE target_type = 'PRACTICE_SKILL'"
                                        + " AND target_id = ?",
                                Integer.class,
                                code))
                .isEqualTo(4);
    }

    private ResultActions stamp(Member member, PracticeSkill skill, LocalDate date)
            throws Exception {
        return mvc.perform(
                post(STAMPS)
                        .with(csrf())
                        .with(user(details(member)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(stampBody(skill, date)));
    }

    private ResultActions cancel(Member member, PracticeSkill skill, LocalDate date)
            throws Exception {
        return mvc.perform(
                delete(STAMPS + "/" + skill.getCode() + "/" + date)
                        .with(csrf())
                        .with(user(details(member))));
    }

    private ResultActions chooseTitle(Member member, String code) throws Exception {
        String body = code == null ? "{\"skillCode\":null}" : "{\"skillCode\":\"" + code + "\"}";
        return mvc.perform(
                put(ME + "/title")
                        .with(csrf())
                        .with(user(details(member)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body));
    }

    private String enableShare(Member member) throws Exception {
        String body =
                mvc.perform(put(ME + "/share").with(csrf()).with(user(details(member))))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return objectMapper.readTree(body).get("shareToken").asText();
    }

    private String stampBody(PracticeSkill skill, LocalDate date) throws Exception {
        return objectMapper.writeValueAsString(
                Map.of("skillCode", skill.getCode(), "date", date.toString()));
    }

    private void setStatus(PracticeSkill skill, PracticeSkillStatus status) {
        jdbc.update(
                "UPDATE practice_skill SET status = ? WHERE practice_skill_id = ?",
                status.name(),
                skill.getId());
    }

    private int stampCount(Member member) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM practice_stamp WHERE member_id = ?",
                Integer.class,
                member.getId());
    }

    private static JsonNode find(JsonNode list, String code) {
        for (JsonNode node : list) {
            if (node.get("code").asText().equals(code)) {
                return node;
            }
        }
        throw new AssertionError("기술이 없습니다: " + code);
    }

    private CustomUserDetails details(Member member) {
        return new CustomUserDetails(member);
    }

    private Member saveMember(String nicknamePrefix, Role role) {
        String unique = UUID.randomUUID().toString().replace("-", "");
        Member member =
                members.save(
                        Member.builder()
                                .publicId(UUID.randomUUID().toString())
                                .email(unique + "@test.invalid")
                                .nickname(nicknamePrefix + unique.substring(0, 6))
                                .role(role)
                                .build());
        memberIds.add(member.getId());
        return member;
    }

    private PracticeSkill saveSkill(
            PracticeCategory category, String name, int sortOrder, PracticeSkillStatus status) {
        String code =
                "T_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        skillCodes.add(code);
        return skills.save(
                PracticeSkill.builder()
                        .category(category)
                        .code(code)
                        .name(name)
                        .tip1("첫 팁")
                        .tip2("둘째 팁")
                        .sortOrder(sortOrder)
                        .status(status)
                        .build());
    }

    private Post savePost(Member writer, boolean anonymous) {
        return transactions.execute(
                status -> {
                    PostCategory category =
                            postCategories
                                    .findByCode("FREE")
                                    .orElseGet(
                                            () ->
                                                    postCategories.save(
                                                            PostCategory.builder()
                                                                    .name("자유게시판")
                                                                    .code("FREE")
                                                                    .build()));
                    Post saved =
                            posts.save(
                                    Post.builder()
                                            .member(writer)
                                            .category(category)
                                            .title("칭호 확인 글")
                                            .content("본문")
                                            .writerIp("192.0.2.1")
                                            .isAnonymous(anonymous)
                                            .build());
                    postIds.add(saved.getId());
                    return saved;
                });
    }
}
