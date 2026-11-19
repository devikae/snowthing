package com.ikae.snowthing.domain.avatar.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ikae.snowthing.domain.avatar.entity.MemberAvatarItem;

public interface MemberAvatarItemRepository
        extends JpaRepository<MemberAvatarItem, MemberAvatarItem.Key> {
    List<MemberAvatarItem> findByMemberId(Long memberId);
}
