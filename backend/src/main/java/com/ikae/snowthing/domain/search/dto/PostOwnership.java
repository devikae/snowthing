package com.ikae.snowthing.domain.search.dto;

/** 회원과 글의 관계. 직접 쓰고 스크랩도 했으면 쓴 글로 본다. */
public enum PostOwnership {
    WRITTEN,
    SCRAPPED
}
