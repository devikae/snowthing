package com.ikae.snowthing.domain.push.service;

import java.io.IOException;
import java.net.URI;

/** Expo Push API로 JSON을 POST 한 번 보낸다. 테스트에서 실제 Expo 대신 끼워 넣으려고 나눴다. */
public interface ExpoPushClient {

    record Response(int status, String body) {}

    /** 연결 실패나 시간 초과는 예외로 던진다. */
    Response post(URI uri, String json) throws IOException, InterruptedException;
}
