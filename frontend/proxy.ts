import { createHash } from "node:crypto";
import { NextResponse, type NextRequest } from "next/server";
import { appBootScript, themeBootScript } from "./app/lib/bootScripts";

// 스크립트 CSP를 지금은 보고 전용(Content-Security-Policy-Report-Only)으로만 건다. 막지 않고 브라우저 콘솔에 위반만 남긴다.
// 기존 frame-ancestors 'self'(next.config.ts)는 그대로 강제다.
// 요청마다 nonce를 새로 만들고 요청 헤더에도 같은 정책을 실어 보낸다. Next는 요청 헤더의 'nonce-...'를 읽어
// 동적 렌더(ƒ) 화면의 프레임워크 스크립트에 nonce를 붙인다. 정적(○, ●) 화면은 빌드 때 만든 HTML이라 nonce가 없다.
// <head>의 테마, 앱 판별 스크립트는 글자가 고정이라 nonce 대신 해시로 허용한다. 레이아웃이 요청 헤더를 읽지 않아야
// 정적 화면이 동적 렌더로 바뀌지 않는다.
// 카카오 지도(dapi.kakao.com이 t1.daumcdn.net을 다시 부른다), 카카오 공유(t1.kakaocdn.net), GA(googletagmanager)는
// 화면이 직접 넣는 바깥 스크립트라 주소로 허용한다.

const scriptHash = (source: string) => `'sha256-${createHash("sha256").update(source, "utf8").digest("base64")}'`;
const BOOT_SCRIPT_HASHES = [themeBootScript, appBootScript].map(scriptHash).join(" ");
const EXTERNAL_SCRIPT_HOSTS = [
  "https://www.googletagmanager.com",
  "https://dapi.kakao.com",
  "https://t1.daumcdn.net",
  "https://t1.kakaocdn.net",
].join(" ");
// 개발 서버의 React는 오류 스택을 eval로 다시 만든다. 운영 빌드에는 넣지 않는다.
const DEV_EVAL = process.env.NODE_ENV === "development" ? " 'unsafe-eval'" : "";

export function proxy(request: NextRequest) {
  const nonce = Buffer.from(crypto.randomUUID()).toString("base64");
  const policy = `script-src 'self' 'nonce-${nonce}' ${BOOT_SCRIPT_HASHES} ${EXTERNAL_SCRIPT_HOSTS}${DEV_EVAL}; object-src 'none'; base-uri 'self'`;

  const requestHeaders = new Headers(request.headers);
  requestHeaders.set("x-nonce", nonce);
  requestHeaders.set("Content-Security-Policy-Report-Only", policy);
  const response = NextResponse.next({ request: { headers: requestHeaders } });
  response.headers.set("Content-Security-Policy-Report-Only", policy);
  return response;
}

export const config = {
  matcher: [
    {
      // 화면 문서에만 건다. 빌드 결과물, 이미지 최적화, 캠 영상 중계, 확장자가 있는 정적 파일은 뺀다.
      source: "/((?!_next/static|_next/image|stream-proxy|favicon.ico|.*\\.[a-zA-Z0-9]+$).*)",
      // next/link 미리 받기는 화면에 붙지 않아 건너뛴다.
      missing: [
        { type: "header", key: "next-router-prefetch" },
        { type: "header", key: "purpose", value: "prefetch" },
      ],
    },
  ],
};
