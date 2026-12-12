package com.ikae.snowthing.domain.post.event;

/**
 * 회원이 1:1 문의를 남겼다(IKA-154). 관리자 디스코드 알림에만 쓴다.
 *
 * <p>문의는 비공개 글이라 본문은 담지 않는다. 알림 채널을 보는 사람이 늘어도 문의 내용이 퍼지지 않게 한다.
 */
public record InquiryCreatedEvent(String publicId, String nickname, String title) {}
