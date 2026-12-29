package com.ikae.snowthing.domain.search.queue;

import org.springframework.scheduling.annotation.Scheduled;

import com.ikae.snowthing.domain.search.service.SearchEmbeddingIndexer;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * SQS 방식에서 빠진 벡터를 채운다. 소비자는 메시지가 올 때만 벡터를 만들므로, 임베딩 서비스가 실패한 뒤 새 글이 없으면 계속 비어 있게 된다. DB 방식은 폴링 처리기가
 * 이 일을 한다.
 */
@Slf4j
@RequiredArgsConstructor
public class SearchEmbeddingRefresher {

    private final SearchEmbeddingIndexer indexer;

    @Scheduled(
            fixedDelayString = "${snowthing.search.indexer.poll-interval-ms:1000}",
            initialDelayString = "${snowthing.search.indexer.initial-delay-ms:10000}")
    public void refresh() {
        try {
            indexer.refreshMissing(false);
        } catch (RuntimeException failure) {
            log.warn(
                    "search embedding refresh failed: error={}",
                    failure.getClass().getSimpleName());
        }
    }
}
