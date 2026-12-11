"use client";

import { useEffect, useRef, useState, useSyncExternalStore } from "react";
import type { ResortCameraItem } from "./types";
import { toCamStreamUrl } from "./camStreamUrl";
import styles from "./resortCam.module.css";

interface CameraPlayerProps {
  camera: ResortCameraItem;
  autoPlay: boolean;
  focused?: boolean;
}

// 영상 송신량(CDN 전송량)은 시청 시간만큼 늘어난다. 오래 보는 사람은 드물어서
// 직접 고른 캠(목록에서 누른 캠, 크게 보기)은 조작 여부와 상관없이 5분 재생하면 멈추고 계속 볼지 묻는다.
const WATCH_LIMIT_MS = 5 * 60 * 1000;
// 목록에서는 보이는 캠이 동시에 자동 재생된다. 10분 뒤 마지막 화면에서 멈추고,
// 사용자가 고른 캠만 계속 받는다.
const LIST_PREVIEW_MS = 10 * 60 * 1000;

function subscribeVisibility(onChange: () => void) {
  document.addEventListener("visibilitychange", onChange);
  return () => document.removeEventListener("visibilitychange", onChange);
}

function usePageVisible() {
  return useSyncExternalStore(subscribeVisibility, () => document.visibilityState !== "hidden", () => true);
}

export function CameraPlayer({ camera, autoPlay, focused = false }: CameraPlayerProps) {
  const videoRef = useRef<HTMLVideoElement>(null);
  const iframeRef = useRef<HTMLIFrameElement>(null);
  const [manualPlay, setManualPlay] = useState(false);
  const [failed, setFailed] = useState(false);
  const [loading, setLoading] = useState(false);
  const [retryAttempt, setRetryAttempt] = useState(0);
  const [failureReason, setFailureReason] = useState("");

  const [idleStopped, setIdleStopped] = useState(false);
  // previewEnded: 목록 2분 미리보기가 끝남. frozen: HLS 영상을 지우지 않고 마지막 화면으로 남겨 둔 상태
  const [previewEnded, setPreviewEnded] = useState(false);
  const [frozen, setFrozen] = useState(false);
  const hlsRef = useRef<{ stopLoad: () => void } | null>(null);
  const pageVisible = usePageVisible();
  const previewMode = autoPlay && !focused && !manualPlay;

  // 탭이 가려지면 재생을 멈추고, 돌아오면 다시 연결한다.
  // 미리보기가 끝났으면 멈춘 화면(frozen)일 때만 플레이어를 남기고, 아니면 커버로 바꾼다.
  const active = (focused || manualPlay || autoPlay) && pageVisible && !idleStopped;
  // 멈춘 화면 상태에서 탭을 가리거나 카드가 화면 밖으로 나가면 플레이어가 정리된다.
  // 다시 보여도 재연결하지 않도록 렌더 중에 커버 상태로 바꾼다(이전 렌더 기준 상태 조정 패턴).
  if (!active && frozen) setFrozen(false);
  const shouldLoad = active && !(previewEnded && !frozen);
  const officialUrl = camera.externalPageUrl || camera.sourceUrl || "";

  useEffect(() => {
    const video = videoRef.current;
    if (camera.sourceType !== "HLS" || !video || !shouldLoad) return;
    const streamUrl = toCamStreamUrl(camera.sourceUrl);

    let disposed = false;
    let usingHls = false;
    let destroy: (() => void) | undefined;
    const fail = (reason = "connection-error") => {
      if (disposed) return;
      window.clearTimeout(startupTimer);
      destroy?.();
      destroy = undefined;
      setFailed(true);
      setFailureReason(reason);
      setLoading(false);
    };
    let startupTimer = window.setTimeout(() => fail("startup-timeout"), 18000);
    const onNativeError = () => { if (!usingHls) fail(`native-media-${video.error?.code ?? 0}`); };
    const onReady = () => {
      if (disposed) return;
      window.clearTimeout(startupTimer);
      setLoading(false);
    };
    video.addEventListener("loadeddata", onReady);
    video.addEventListener("error", onNativeError);
    setFailed(false);
    setLoading(true);

    void (async () => {
      try {
        const { default: Hls } = await import("hls.js");
        if (disposed) return;
        // Chromium can report native HLS support but stall on valid camera streams.
        if (Hls.isSupported()) {
          usingHls = true;
          // 하이원은 10초짜리 1080p 조각(약 5MB)이라, 조각을 다 받은 뒤에 재생하면 첫 화면까지 몇 초가 걸린다.
          // progressive는 조각을 fetch 스트림으로 받으며 도착한 만큼 바로 재생기에 넣는다(20Mbps에서 2.6초 -> 0.4초).
          // hls.js에서 실험 기능이고 휘닉스 일부 카메라는 이 방식으로 재생되지 않아서, 조각이 무거운 하이원에만 켠다.
          // 앞 버퍼는 기본 30초 대신 12초만 둔다. 실시간 영상이라 한 조각 남짓이면 충분하고, 목록에서 동시에 받는 양이 준다.
          const progressive = camera.sourceUrl.startsWith("/stream-proxy/high1/");
          const hls = new Hls({ enableWorker: true, lowLatencyMode: true, progressive, maxBufferLength: 12, maxMaxBufferLength: 24, backBufferLength: 10 });
          hlsRef.current = hls;
          destroy = () => {
            hlsRef.current = null;
            hls.destroy();
          };
          let mediaRecoveries = 0;
          let nativeFallback = false;
          hls.loadSource(streamUrl);
          hls.attachMedia(video);
          hls.on(Hls.Events.MANIFEST_PARSED, () => {
            if (disposed) return;
            void video.play().catch(() => undefined);
          });
          hls.on(Hls.Events.ERROR, (_, data) => {
            if (data.fatal) {
              if (data.type === Hls.ErrorTypes.MEDIA_ERROR && mediaRecoveries++ === 0) {
                hls.recoverMediaError();
              } else if (data.type === Hls.ErrorTypes.MEDIA_ERROR && !nativeFallback && video.canPlayType("application/vnd.apple.mpegurl")) {
                nativeFallback = true;
                usingHls = false;
                destroy?.();
                destroy = undefined;
                window.clearTimeout(startupTimer);
                startupTimer = window.setTimeout(() => fail("startup-timeout"), 18000);
                video.src = streamUrl;
                video.load();
                void video.play().catch(() => undefined);
              } else fail(data.details);
            }
          });
        } else if (video.canPlayType("application/vnd.apple.mpegurl")) video.src = streamUrl;
        else { fail("unsupported-browser"); return; }
        void video.play().catch(() => undefined);
      } catch {
        fail("initialization-failed");
      }
    })();

    return () => {
      disposed = true;
      window.clearTimeout(startupTimer);
      video.removeEventListener("loadeddata", onReady);
      video.removeEventListener("error", onNativeError);
      destroy?.();
      video.pause();
      video.removeAttribute("src");
      video.load();
    };
  }, [camera.sourceType, camera.sourceUrl, manualPlay, shouldLoad, retryAttempt]);

  // 목록 자동 재생(previewMode)은 아래 10분 미리보기 타이머가 맡는다.
  useEffect(() => {
    if (!shouldLoad || frozen || previewMode) return;
    const timer = window.setTimeout(() => setIdleStopped(true), WATCH_LIMIT_MS);
    return () => window.clearTimeout(timer);
  }, [shouldLoad, frozen, previewMode]);

  // 목록 미리보기 10분이 지나면 HLS는 받기를 멈추고 마지막 화면을 남긴다. 다른 형식은 커버로 바꾼다.
  useEffect(() => {
    if (!previewMode || !shouldLoad || previewEnded) return;
    const timer = window.setTimeout(() => {
      const video = videoRef.current;
      const canFreeze = camera.sourceType === "HLS" && !!video && video.readyState >= 2;
      if (canFreeze) {
        hlsRef.current?.stopLoad();
        video.pause();
      }
      setFrozen(canFreeze);
      setPreviewEnded(true);
    }, LIST_PREVIEW_MS);
    return () => window.clearTimeout(timer);
  }, [previewMode, shouldLoad, previewEnded, camera.sourceType]);

  const resumeLive = () => {
    setIdleStopped(false);
    setPreviewEnded(false);
    setFrozen(false);
    setManualPlay(true);
  };

  // 비발디 플레이어(vivaldi.html)는 재생 시작, 재연결, 실패를 postMessage로 알린다.
  // 끊김은 플레이어가 스스로 다시 붙으며 "신호 없음"을 띄우므로(reconnecting) 여기서는 기다린다.
  // 플레이어가 failed를 보내는 경우: 브라우저가 H.265를 못 풂, 영상 없이 6번 다시 연결해도 안 됨(no-signal, 약 1~2분).
  // 30초 시작 타이머는 플레이어 스크립트가 아예 뜨지 않아 아무 신호도 없을 때만 실패로 넘긴다.
  const isVivaldiFrame = camera.sourceType === "IFRAME" && camera.sourceUrl.startsWith("/vivaldi.html");
  useEffect(() => {
    if (!isVivaldiFrame || !shouldLoad || failed) return;
    const fail = (reason: string) => {
      window.clearTimeout(startupTimer);
      setFailed(true);
      setFailureReason(reason);
    };
    const startupTimer = window.setTimeout(() => fail("vivaldi-startup-timeout"), 30000);
    const onMessage = (event: MessageEvent) => {
      if (event.origin !== window.location.origin || event.source !== iframeRef.current?.contentWindow) return;
      const data = event.data as { type?: unknown; status?: unknown; reason?: unknown } | null;
      if (data?.type !== "snowthing-vivaldi") return;
      if (data.status === "playing" || data.status === "reconnecting") window.clearTimeout(startupTimer);
      else if (data.status === "failed") fail(`vivaldi-${typeof data.reason === "string" ? data.reason : "error"}`);
    };
    window.addEventListener("message", onMessage);
    return () => {
      window.clearTimeout(startupTimer);
      window.removeEventListener("message", onMessage);
    };
  }, [isVivaldiFrame, shouldLoad, failed, retryAttempt]);

  // 순수 영상 iframe 전용 (vivaldi.html, rtsp.me 등)
  const isDedicatedVideoIframe =
    camera.sourceType === "IFRAME" ||
    (camera.sourceType === "EXTERNAL_LINK" && camera.sourceUrl.includes("pop_webcam.do"));
  const showStatus = (camera.sourceType === "EXTERNAL_LINK" && !isDedicatedVideoIframe) || failed;

  return (
    <div className={`${styles.playerContainer} ${showStatus ? styles.statusContainer : ""}`} data-playback-error={failed ? failureReason : undefined}>
      {/* 1. HLS 비디오 스트림 (정상 작동 중) */}
      {camera.sourceType === "HLS" && shouldLoad && !failed && (
        <>
          <video
            ref={videoRef}
            muted
            controls
            playsInline
            className={styles.videoElement}
            aria-label={`${camera.name} 라이브 영상`}
          />
          {loading && (
            <div className={styles.loadingOverlay}>
              <span data-nosnippet className="material-symbols-outlined spin" aria-hidden="true">progress_activity</span>
              <span>실시간 스트림 연결 중</span>
            </div>
          )}
          {frozen && (
            <button
              type="button"
              className={`${styles.playCover} ${styles.frozenCover}`}
              onClick={resumeLive}
              aria-label={`${camera.name} 실시간 영상 계속 보기`}
            >
              <span data-nosnippet className="material-symbols-outlined playIcon" aria-hidden="true">play_circle</span>
              <span className={styles.playText}>10분이 지나 잠시 멈췄어요. 실시간으로 보기</span>
            </button>
          )}
        </>
      )}

      {/* 2. YouTube 스트림 */}
      {camera.sourceType === "YOUTUBE" && shouldLoad && !failed && (
        <iframe
          src={`${camera.sourceUrl}${camera.sourceUrl.includes("?") ? "&" : "?"}autoplay=${
            autoPlay || manualPlay ? "1" : "0"
          }&mute=1&playsinline=1`}
          title={`${camera.name} 라이브 영상`}
          className={styles.iframeElement}
          allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture"
          allowFullScreen
        />
      )}

      {/* 3. 순수 영상 전용 IFRAME 스트림 (Vivaldi WESP 등) */}
      {isDedicatedVideoIframe && shouldLoad && !failed && (
        <iframe
          key={retryAttempt}
          ref={iframeRef}
          src={camera.sourceUrl}
          title={`${camera.name} 라이브 영상`}
          className={styles.iframeElement}
          allow="autoplay; fullscreen"
          allowFullScreen
        />
      )}

      {/* 4. 현지 스트림 송출 대기 중 / 비시즌 점검 (깔끔한 프리뷰 카드) */}
      {showStatus && (
        <div className={styles.offlineCard} role="status">
          <div className={styles.offlineIconBox}>
            <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">videocam_off</span>
          </div>
          <div className={styles.offlineText}>
            <h4>{camera.sourceIssue === "upstream-unavailable" ? "원본 영상에 연결할 수 없습니다" : camera.sourceIssue === "provider-restricted" ? "제공처에서 재생을 제한하고 있습니다" : camera.sourceIssue === "not-published" ? "현재 공개된 영상이 없습니다" : failed ? "영상에 연결하지 못했습니다" : "공식 페이지에서 확인해 주세요"}</h4>
            <p>{failureReason === "vivaldi-unsupported-codec" ? "이 브라우저는 이 카메라의 영상 형식(H.265)을 재생하지 못합니다. 다른 브라우저나 리조트 공식 페이지에서 확인해 주세요." : failureReason === "vivaldi-no-signal" ? "카메라에서 영상이 오지 않습니다. 잠시 뒤 다시 연결하거나 리조트 공식 페이지에서 확인해 주세요." : camera.availabilityNote || (failed ? "영상 주소가 변경되었거나 제공처 연결에 문제가 있을 수 있습니다." : "이 카메라는 리조트 공식 페이지에서 확인할 수 있습니다.")}</p>
            {camera.availabilityCheckedAt && <small>원본 확인: {camera.availabilityCheckedAt}</small>}
          </div>
          <div className={styles.offlineActions}>{failed && <button type="button" className={styles.officialSiteBtn} onClick={() => {
            setFailed(false);
            setRetryAttempt(attempt => attempt + 1);
          }}>다시 연결</button>}
          {officialUrl && (
            <a
              href={officialUrl}
              target="_blank"
              rel="noopener noreferrer"
              className={styles.officialSiteBtn}
            >
              <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">open_in_new</span>
              리조트 공식 현황 보기
            </a>
          )}
          </div>
        </div>
      )}

      {/* 5. 로드 전 클릭 커버 */}
      {!shouldLoad && !failed && !((camera.sourceType === "EXTERNAL_LINK" && !isDedicatedVideoIframe)) && (
        <button
          type="button"
          className={styles.playCover}
          onClick={resumeLive}
          aria-label={`${camera.name} 라이브 영상 ${idleStopped || previewEnded ? "계속 보기" : "재생"}`}
        >
          <span data-nosnippet className="material-symbols-outlined playIcon" aria-hidden="true">play_circle</span>
          <span className={styles.playText}>{idleStopped ? "5분이 지나 잠시 멈췄어요. 계속 볼까요?" : previewEnded ? "10분이 지나 잠시 멈췄어요. 실시간으로 보기" : "실시간 영상 재생"}</span>
        </button>
      )}
    </div>
  );
}
