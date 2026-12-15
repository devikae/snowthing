package com.ikae.snowthing.domain.firstcome.service;

import java.time.Duration;

import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.firstcome.repository.FirstComeEventRepository;
import com.ikae.snowthing.global.cache.GlobalCache;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

/**
 * 이벤트 정보를 글로벌 캐시에서 읽는다 (IKA-231). 신청이 몰리는 순간에도 MySQL은 이벤트당 한 번만 읽는다.
 *
 * <p>없는 이벤트는 캐시하지 않는다. 만든 직후에도 바로 보이게 하려는 것이다.
 */
@Component
public class FirstComeEventLookup {

    static final Duration TTL = Duration.ofMinutes(10);

    private final FirstComeEventRepository repository;
    private final GlobalCache cache;

    public FirstComeEventLookup(FirstComeEventRepository repository, GlobalCache cache) {
        this.repository = repository;
        this.cache = cache;
    }

    public FirstComeEventView get(long eventId) {
        FirstComeEventView view =
                cache.getOrLoad(
                        key(eventId),
                        FirstComeEventView.class,
                        TTL,
                        () ->
                                repository
                                        .findById(eventId)
                                        .map(FirstComeEventView::from)
                                        .orElse(null));
        if (view == null) {
            throw new CustomException(ErrorCode.FIRST_COME_EVENT_NOT_FOUND);
        }
        return view;
    }

    static String key(long eventId) {
        return "first-come-event:v1:" + eventId;
    }
}
