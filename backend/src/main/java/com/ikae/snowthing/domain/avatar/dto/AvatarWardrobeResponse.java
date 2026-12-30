package com.ikae.snowthing.domain.avatar.dto;

import java.util.List;
import java.util.Map;

import com.ikae.snowthing.domain.avatar.catalog.AvatarItem.UnlockType;
import com.ikae.snowthing.domain.avatar.catalog.AvatarSlot;

/**
 * 옷장 화면. wearing은 저장된 착용 상태(없으면 기본 조합), ownedCodes는 해금으로 얻은 아이템, newCodes는 마지막 방문 뒤 새로 얻은 아이템,
 * progress는 해금 조건별 현재 활동 수다.
 */
public record AvatarWardrobeResponse(
        int catalogVersion,
        boolean saved,
        boolean usingAvatar,
        String iconUrl,
        String fullUrl,
        Map<AvatarSlot, String> wearing,
        List<String> ownedCodes,
        List<String> newCodes,
        Map<UnlockType, Integer> progress) {}
