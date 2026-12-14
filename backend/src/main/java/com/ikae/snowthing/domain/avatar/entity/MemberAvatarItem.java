package com.ikae.snowthing.domain.avatar.entity;

import java.io.Serializable;
import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 해금으로 얻은 아이템. 무료 아이템은 넣지 않는다. */
@Entity
@Table(name = "member_avatar_item")
@IdClass(MemberAvatarItem.Key.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberAvatarItem {
    @Id
    @Column(name = "member_id")
    private Long memberId;

    @Id
    @Column(name = "item_code", length = 60)
    private String itemCode;

    @Column(name = "acquired_at", nullable = false)
    private LocalDateTime acquiredAt;

    @Column(name = "source", nullable = false, length = 40)
    private String source;

    @EqualsAndHashCode
    @NoArgsConstructor
    public static class Key implements Serializable {
        private Long memberId;
        private String itemCode;

        public Key(Long memberId, String itemCode) {
            this.memberId = memberId;
            this.itemCode = itemCode;
        }
    }
}
