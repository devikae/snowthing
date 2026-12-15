package com.ikae.snowthing.domain.firstcome.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.ikae.snowthing.domain.firstcome.service.FirstComeKeys;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.global.security.CustomUserDetails;

/**
 * 선착순 전체 흐름 (IKA-231): 관리자가 이벤트를 만들고, 회원이 신청하고, 스트림 소비자가 당첨을 MySQL에 적고, 내 결과와 관리자 당첨 목록에 보이는지 본다.
 * 글로벌 캐시도 레디스로 둔다.
 */
@SpringBootTest(
        properties = {
            "snowthing.first-come.enabled=true",
            "snowthing.first-come.poll-delay-ms=200",
            "snowthing.cache.store=redis"
        })
@AutoConfigureMockMvc
class FirstComeApiIntegrationTest {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    @Autowired MockMvc mockMvc;
    @Autowired MemberRepository members;
    @Autowired JdbcTemplate jdbc;
    @Autowired StringRedisTemplate redis;

    private final List<Long> memberIds = new ArrayList<>();
    private final List<Long> eventIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (Long eventId : eventIds) {
            redis.delete(FirstComeKeys.entrants(eventId));
            redis.delete("cache:first-come-event:v1:" + eventId);
            jdbc.update("DELETE FROM first_come_winner WHERE first_come_event_id = ?", eventId);
            jdbc.update(
                    "DELETE FROM admin_action_log WHERE target_type = 'FIRST_COME_EVENT' AND target_id = ?",
                    String.valueOf(eventId));
            jdbc.update("DELETE FROM first_come_event WHERE first_come_event_id = ?", eventId);
        }
        for (Long memberId : memberIds) {
            jdbc.update("DELETE FROM admin_action_log WHERE actor_member_id = ?", memberId);
            members.deleteById(memberId);
        }
    }

    @Test
    void membersEnterAndWinsAreRecordedThroughTheStream() throws Exception {
        Member admin = member(Role.ROLE_ADMIN);
        Member first = member(Role.ROLE_USER);
        Member second = member(Role.ROLE_USER);
        Member late = member(Role.ROLE_USER);
        LocalDateTime now = LocalDateTime.now(KST);
        long eventId = create(admin, 2, now.minusMinutes(1), now.plusHours(1));

        enter(eventId, first)
                .andExpect(jsonPath("$.result").value("WON"))
                .andExpect(jsonPath("$.rank").value(1));
        enter(eventId, second)
                .andExpect(jsonPath("$.result").value("WON"))
                .andExpect(jsonPath("$.rank").value(2));
        enter(eventId, late)
                .andExpect(jsonPath("$.result").value("SOLD_OUT"))
                .andExpect(jsonPath("$.rank").doesNotExist());
        enter(eventId, first)
                .andExpect(jsonPath("$.result").value("ALREADY_WON"))
                .andExpect(jsonPath("$.rank").value(1));

        mockMvc.perform(get("/api/v1/first-come-events/" + eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.taken").value(2))
                .andExpect(jsonPath("$.remaining").value(0))
                .andExpect(jsonPath("$.status").value("SOLD_OUT"));

        awaitRecorded(eventId, 2);

        mockMvc.perform(
                        get("/api/v1/admin/first-come-events/" + eventId + "/winners")
                                .with(user(new CustomUserDetails(admin))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].rank").value(1))
                .andExpect(jsonPath("$[0].memberId").value(first.getId()))
                .andExpect(jsonPath("$[1].rank").value(2))
                .andExpect(jsonPath("$[1].memberId").value(second.getId()));

        // 레디스 당첨 해시가 사라져도(마감 하루 뒤 만료) 기록으로 답한다.
        redis.delete(FirstComeKeys.entrants(eventId));
        me(eventId, second)
                .andExpect(jsonPath("$.won").value(true))
                .andExpect(jsonPath("$.rank").value(2));
        me(eventId, late).andExpect(jsonPath("$.won").value(false));
    }

    @Test
    void entryOutsideTheWindowIsRejected() throws Exception {
        Member admin = member(Role.ROLE_ADMIN);
        Member someone = member(Role.ROLE_USER);
        LocalDateTime now = LocalDateTime.now(KST);
        long upcoming = create(admin, 5, now.plusHours(1), now.plusHours(2));

        enter(upcoming, someone)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FIRST_COME_002"));
        mockMvc.perform(get("/api/v1/first-come-events/" + upcoming))
                .andExpect(jsonPath("$.status").value("UPCOMING"))
                .andExpect(jsonPath("$.remaining").value(5));
    }

    @Test
    void accountMadeAfterTheJoinCutoffCannotEnter() throws Exception {
        Member admin = member(Role.ROLE_ADMIN);
        Member veteran = member(Role.ROLE_USER);
        Member newcomer = member(Role.ROLE_USER);
        LocalDateTime now = LocalDateTime.now(KST);
        // 가입 기준을 이틀 전으로 둔다. 오래된 회원은 가입 시각을 사흘 전으로 옮긴다.
        jdbc.update(
                "UPDATE member SET created_at = ? WHERE member_id = ?",
                now.minusDays(3),
                veteran.getId());
        long eventId = create(admin, 5, now.minusMinutes(1), now.plusHours(1), now.minusDays(2));

        mockMvc.perform(get("/api/v1/first-come-events/" + eventId))
                .andExpect(jsonPath("$.joinedBefore").exists());
        enter(eventId, newcomer)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FIRST_COME_006"));
        enter(eventId, veteran)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("WON"));
    }

    @Test
    void joinCutoffAfterOpeningIsRejected() throws Exception {
        Member admin = member(Role.ROLE_ADMIN);
        LocalDateTime now = LocalDateTime.now(KST);
        mockMvc.perform(
                        post("/api/v1/admin/first-come-events")
                                .with(user(new CustomUserDetails(admin)))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        body(
                                                3,
                                                now.plusHours(1),
                                                now.plusHours(2),
                                                now.plusHours(1).plusMinutes(5))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FIRST_COME_005"));
    }

    @Test
    void entryNeedsLoginAndCreateNeedsAdmin() throws Exception {
        Member someone = member(Role.ROLE_USER);
        mockMvc.perform(post("/api/v1/first-come-events/1/entries").with(csrf()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(
                        post("/api/v1/admin/first-come-events")
                                .with(user(new CustomUserDetails(someone)))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        body(
                                                1,
                                                LocalDateTime.now(KST),
                                                LocalDateTime.now(KST).plusHours(1))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/first-come-events/999999999"))
                .andExpect(status().isNotFound());
    }

    @Test
    void invalidEventIsRejected() throws Exception {
        Member admin = member(Role.ROLE_ADMIN);
        LocalDateTime now = LocalDateTime.now(KST);
        mockMvc.perform(
                        post("/api/v1/admin/first-come-events")
                                .with(user(new CustomUserDetails(admin)))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body(3, now.plusHours(2), now.plusHours(1))))
                .andExpect(status().isBadRequest());
    }

    private long create(Member admin, int capacity, LocalDateTime opensAt, LocalDateTime closesAt)
            throws Exception {
        return create(admin, capacity, opensAt, closesAt, null);
    }

    private long create(
            Member admin,
            int capacity,
            LocalDateTime opensAt,
            LocalDateTime closesAt,
            LocalDateTime joinedBefore)
            throws Exception {
        MvcResult result =
                mockMvc.perform(
                                post("/api/v1/admin/first-come-events")
                                        .with(user(new CustomUserDetails(admin)))
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body(capacity, opensAt, closesAt, joinedBefore)))
                        .andExpect(status().isCreated())
                        .andReturn();
        String location = result.getResponse().getHeader("Location");
        long id = Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
        eventIds.add(id);
        return id;
    }

    private static String body(int capacity, LocalDateTime opensAt, LocalDateTime closesAt) {
        return body(capacity, opensAt, closesAt, null);
    }

    private static String body(
            int capacity,
            LocalDateTime opensAt,
            LocalDateTime closesAt,
            LocalDateTime joinedBefore) {
        String cutoff =
                joinedBefore == null
                        ? ""
                        : ",\"joinedBefore\":\"" + joinedBefore.withNano(0).format(ISO) + "\"";
        return "{\"title\":\"시즌권 할인 선착순\",\"capacity\":"
                + capacity
                + ",\"opensAt\":\""
                + opensAt.withNano(0).format(ISO)
                + "\",\"closesAt\":\""
                + closesAt.withNano(0).format(ISO)
                + "\""
                + cutoff
                + "}";
    }

    private org.springframework.test.web.servlet.ResultActions enter(long eventId, Member member)
            throws Exception {
        return mockMvc.perform(
                post("/api/v1/first-come-events/" + eventId + "/entries")
                        .with(user(new CustomUserDetails(member)))
                        .with(csrf()));
    }

    private org.springframework.test.web.servlet.ResultActions me(long eventId, Member member)
            throws Exception {
        return mockMvc.perform(
                        get("/api/v1/first-come-events/" + eventId + "/me")
                                .with(user(new CustomUserDetails(member))))
                .andExpect(status().isOk());
    }

    private void awaitRecorded(long eventId, int expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 15_000;
        Integer count = 0;
        while (System.currentTimeMillis() < deadline) {
            count =
                    jdbc.queryForObject(
                            "SELECT COUNT(*) FROM first_come_winner WHERE first_come_event_id = ?",
                            Integer.class,
                            eventId);
            if (count != null && count >= expected) {
                break;
            }
            Thread.sleep(100);
        }
        assertThat(count).isEqualTo(expected);
    }

    private Member member(Role role) {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        Member saved =
                members.save(
                        Member.builder()
                                .email("fc-" + unique + "@example.com")
                                .nickname("fc" + unique)
                                .role(role)
                                .build());
        memberIds.add(saved.getId());
        return saved;
    }
}
