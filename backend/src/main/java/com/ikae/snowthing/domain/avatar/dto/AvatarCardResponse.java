package com.ikae.snowthing.domain.avatar.dto;

/** 닉네임을 눌렀을 때 뜨는 카드. 아바타가 없으면 fullImageUrl은 null이다. */
public record AvatarCardResponse(
        String publicId, String nickname, String profileImageUrl, String fullImageUrl) {}
