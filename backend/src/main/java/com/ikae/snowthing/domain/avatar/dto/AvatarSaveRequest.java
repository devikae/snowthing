package com.ikae.snowthing.domain.avatar.dto;

import java.util.Map;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.ikae.snowthing.domain.avatar.catalog.AvatarSlot;

/** 칸별 아이템 코드. 비니와 고글은 null로 비울 수 있다. 값 검증은 아이템 목록이 한다. */
public record AvatarSaveRequest(@NotNull @Size(max = 11) Map<AvatarSlot, String> items) {}
