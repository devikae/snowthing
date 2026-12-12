package com.ikae.snowthing.domain.message.event;

/**
 * 쪽지가 저장됐다는 사실(IKA-149). 커밋 뒤 비동기로 앱 푸시를 보내는 리스너가 엔티티 없이 쓰도록 필요한 값만 담는다.
 *
 * <p>보낸 사람과 내용은 담지 않는다. 푸시는 잠금 화면에 그대로 보이므로 도착 사실과 이동 경로만 보낸다.
 */
public record DirectMessageSentEvent(Long receiverId, Long messageId) {}
