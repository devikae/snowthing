"use client";

import Link from "next/link";
import Image from "next/image";
import { useCallback, useEffect, useMemo, useRef, useState, useSyncExternalStore, type CSSProperties } from "react";
import { useRouter } from "next/navigation";
import { Footer, TopNav } from "./components/SiteChrome";
import LiveChatSection, { MemberProfile } from "./components/LiveChatSection";
import { RotatingWordmark } from "./components/RotatingWordmark";
import { SnowflakeMark } from "./components/SnowflakeMark";
import { isAppWebView } from "./lib/appBridge";
import { CompactSelect } from "./components/CompactSelect";
import { HomeSlotWeather, HomeTopBanner } from "./components/HomeTopBanner";
import { PostImageIcon } from "./components/PostImageIcon";
import { PostListAuthor } from "./components/PostListAuthor";
import { API_ENDPOINTS, OffsetPage, ResortReportItem } from "./lib/api";
import { fetchViewer } from "./lib/viewer";
import { RESORT_MAP } from "./lib/resortTags";
import { formatKoreanCalendarDate, formatReportTime, getResortReportDisplayName, isResortReportSeason } from "./lib/resortReports";
import { apiFetch, csrfFetch } from "./lib/csrfFetch";
import { IDEMPOTENCY_HEADER, useIdempotencyKey } from "./lib/idempotencyKey";
import { formatCompactTime, formatShortDateTime } from "./lib/koreanDate";
import { HOME_CARPOOL_SIZE, HOME_FEED_SIZE, HOME_MARKET_SIZE, type HomeCarpoolItem, type HomeInitialData, type HomePost, type MarketPreviewItem } from "./lib/homeFeed";
import { readErrorMessage } from "./lib/http";
import { toast } from "./lib/feedback";
import { categoryLabel, findBoard, type Board } from "./lib/boards";
import { useBoards } from "./components/BoardsProvider";
import { track } from "./lib/analytics";

// 홈 탭 키는 "all" 또는 게시판 코드다 (IKA-114). 탭은 관리자가 홈 탭에 켠 게시판을 순서대로 보인다.
type HomeFeedKey = string;

interface HomeFeedTab {
  key: HomeFeedKey;
  label: string;
  moreHref: string;
  query: Record<string, string>;
}

const ALL_FEED_TAB: HomeFeedTab = { key: "all", label: "전체글", moreHref: "/posts", query: {} };

// PC 홈 왼쪽 칸에 탭과 더보기, 글쓰기가 한 줄에 들어가도록 글 목록의 분류 표시와 같은 짧은 이름을 쓴다.
function homeFeedTabs(boards: Board[]): HomeFeedTab[] {
  return [
    ALL_FEED_TAB,
    ...boards
      .filter((board) => board.showOnHome)
      .map((board) => ({
        key: board.code,
        label: board.shortName,
        moreHref: `/posts?category=${encodeURIComponent(board.code)}`,
        query: { categoryCode: board.code },
      })),
  ];
}

// 모바일 홈 탭 격자 칸 수. 탭을 2줄에 넣되 5칸을 넘기지 않는다. 한 줄에 밀어 넣으면 글자가 작고 칸 폭이 들쭉날쭉해 보인다.
type WidgetStatus = "loading" | "error" | "ready";

function mobileTabColumns(tabCount: number): number {
  return Math.min(5, Math.max(1, Math.ceil(tabCount / 2)));
}


const subscribeNothing = () => () => {};

/** 앱 웹뷰면 홈 라이브채팅을 띄우지 않는다. 앱에는 라이브톡 탭이 따로 있어 같은 채팅 연결을 두 번 열 필요가 없다. */
function useInAppWebView(): boolean {
  return useSyncExternalStore(subscribeNothing, isAppWebView, () => false);
}

export default function HomePageClient({ initial }: { initial: HomeInitialData }) {
  const inApp = useInAppWebView();
  const router = useRouter();
  const [profile, setProfile] = useState<MemberProfile | null>(null);
  const [activeFeed, setActiveFeed] = useState<HomeFeedKey>("all");
  const boards = useBoards();
  const feedTabs = useMemo(() => homeFeedTabs(boards), [boards]);
  const [feeds, setFeeds] = useState<Record<HomeFeedKey, HomePost[]>>(() => (initial.posts ? { all: initial.posts } : {}) as Record<HomeFeedKey, HomePost[]>);
  const [feedErrors, setFeedErrors] = useState<Record<HomeFeedKey, boolean>>({});
  // 탭마다 처음 열 때 한 번만 요청한다. 홈 첫 화면은 "전체" 탭만 받고, 서버가 받아 왔으면 다시 부르지 않는다.
  const [feedLoading, setFeedLoading] = useState<Record<HomeFeedKey, boolean>>(() => ({ all: !initial.posts }));
  const requestedFeeds = useRef(new Set<HomeFeedKey>(initial.posts ? ["all"] : []));
  const [marketPreviews, setMarketPreviews] = useState<MarketPreviewItem[]>(initial.marketPreviews ?? []);
  const [marketStatus, setMarketStatus] = useState<WidgetStatus>(initial.marketPreviews ? "ready" : "loading");

  const [carpools, setCarpools] = useState<HomeCarpoolItem[]>(initial.carpools ?? []);
  const [carpoolStatus, setCarpoolStatus] = useState<WidgetStatus>(initial.carpools ? "ready" : "loading");
  const [snowReportResort, setSnowReportResort] = useState("1");
  const [snowReportContent, setSnowReportContent] = useState("");
  const [todayReports, setTodayReports] = useState<ResortReportItem[]>([]);
  const [reportStatus, setReportStatus] = useState<WidgetStatus>("loading");
  const [resortMasterList, setResortMasterList] = useState<{ id: number; name: string }[]>([]);
  const [resortMasterError, setResortMasterError] = useState(false);
  const [submittingReport, setSubmittingReport] = useState(false);
  const isSubmittingReportRef = useRef(false);
  const reportIdempotencyKey = useIdempotencyKey();
  const [koreanToday, setKoreanToday] = useState(() => formatKoreanCalendarDate(new Date()));
  const reportSeasonOpen = isResortReportSeason(new Date());
  const activeFeedConfig = feedTabs.find((tab) => tab.key === activeFeed) ?? ALL_FEED_TAB;
  const activePosts = feeds[activeFeed] ?? [];
  // 관리자 전용 게시판(공지 등)은 일반 글쓰기로 보내고, 나머지 탭은 해당 게시판을 미리 골라 둔다.
  const writeCategory = activeFeedConfig.query.categoryCode;
  const writeHref = writeCategory && findBoard(boards, writeCategory)?.writePermission !== "ADMIN" ? `/posts/create?category=${encodeURIComponent(writeCategory)}` : "/posts/create";

  // 첫 로드와 다시 시도는 불러오는 중을 보여 준다. 제보 등록 뒤 새로 고칠 때는 목록을 둔 채 조용히 바꾸고,
  // 그 요청이 실패해도 이미 보이는 목록을 지우지 않는다.
  const loadTodayReports = useCallback(async ({ quiet = false }: { quiet?: boolean } = {}) => {
    if (!quiet) setReportStatus("loading");
    try {
      const response = await apiFetch(API_ENDPOINTS.resortReports.today(undefined, 1, 10), { credentials: "include" });
      if (!response.ok) throw new Error(`설질 제보 응답 오류: ${response.status}`);
      const data: OffsetPage<ResortReportItem> = await response.json();
      setTodayReports(Array.isArray(data.content) ? data.content : []);
      setReportStatus("ready");
    } catch {
      if (!quiet) setReportStatus("error");
    }
  }, []);

  useEffect(() => {
    const timer = window.setTimeout(() => void loadTodayReports(), 0);
    return () => window.clearTimeout(timer);
  }, [loadTodayReports]);

  useEffect(() => {
    void apiFetch(API_ENDPOINTS.master.resorts, { credentials: "include" })
      .then((res) => (res.ok ? res.json() : Promise.reject()))
      .then((data: { id: number; name: string }[]) => {
        if (Array.isArray(data) && data.length > 0) {
          setResortMasterList(data);
          setSnowReportResort(String(data[0].id));
          setResortMasterError(false);
        } else {
          setResortMasterError(true);
        }
      })
      .catch(() => setResortMasterError(true));
  }, []);

  const handleSnowReportSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!snowReportContent.trim() || submittingReport || isSubmittingReportRef.current) return;
    if (!reportSeasonOpen) {
      toast.info("설질 제보는 10월부터 다음 해 4월까지만 등록할 수 있습니다.");
      return;
    }
    if (!profile) {
      router.push("/login");
      return;
    }
    const resortId = Number(snowReportResort);
    if (!resortId) {
      toast.error("리조트를 선택해 주세요.");
      return;
    }

    isSubmittingReportRef.current = true;
    setSubmittingReport(true);
    try {
      const body = JSON.stringify({
        resortId,
        content: snowReportContent.trim(),
      });
      const res = await csrfFetch(API_ENDPOINTS.resortReports.create, {
        method: "POST",
        headers: { "Content-Type": "application/json", [IDEMPOTENCY_HEADER]: reportIdempotencyKey.keyFor(body) },
        body,
      });
      if (res.ok) {
        reportIdempotencyKey.reset();
        track("resort_report_create");
        setSnowReportContent("");
        await loadTodayReports({ quiet: true });
      } else {
        toast.error(await readErrorMessage(res, "설질 제보를 등록하지 못했습니다. 잠시 후 다시 시도해 주세요."));
      }
    } catch {
      toast.error("서버에 연결하지 못했습니다. 인터넷 연결을 확인한 뒤 다시 시도해 주세요.");
    } finally {
      isSubmittingReportRef.current = false;
      setSubmittingReport(false);
    }
  };

  useEffect(() => {
    void fetchViewer().then(setProfile);
  }, []);

  // 불러오는 중이거나 실패했을 때 "등록된 글이 없습니다"로 보이지 않게 상태를 따로 둔다.
  const loadCarpools = useCallback(async () => {
    setCarpoolStatus("loading");
    try {
      const response = await apiFetch(`${API_ENDPOINTS.carpool.list}?page=0&size=${HOME_CARPOOL_SIZE}`, { credentials: "include" });
      if (!response.ok) throw new Error();
      const data = await response.json();
      setCarpools(Array.isArray(data.content) ? data.content : []);
      setCarpoolStatus("ready");
    } catch {
      setCarpoolStatus("error");
    }
  }, []);

  const loadMarketPreviews = useCallback(async () => {
    setMarketStatus("loading");
    try {
      const response = await apiFetch(API_ENDPOINTS.market.preview, { credentials: "include" });
      if (!response.ok) throw new Error();
      const data: { items?: MarketPreviewItem[] } = await response.json();
      setMarketPreviews(Array.isArray(data.items) ? data.items.slice(0, HOME_MARKET_SIZE) : []);
      setMarketStatus("ready");
    } catch {
      setMarketStatus("error");
    }
  }, []);

  const hasInitialCarpools = initial.carpools !== null;
  const hasInitialMarket = initial.marketPreviews !== null;
  useEffect(() => {
    const timer = window.setTimeout(() => {
      if (!hasInitialCarpools) void loadCarpools();
      if (!hasInitialMarket) void loadMarketPreviews();
    }, 0);
    return () => window.clearTimeout(timer);
  }, [hasInitialCarpools, hasInitialMarket, loadCarpools, loadMarketPreviews]);

  useEffect(() => {
    const timer = window.setInterval(() => setKoreanToday(formatKoreanCalendarDate(new Date())), 60_000);
    return () => window.clearInterval(timer);
  }, []);

  const loadFeed = useCallback(async (tab: HomeFeedTab) => {
    requestedFeeds.current.add(tab.key);
    setFeedErrors((current) => ({ ...current, [tab.key]: false }));
    setFeedLoading((current) => ({ ...current, [tab.key]: true }));
    const params = new URLSearchParams({ page: "1", size: String(HOME_FEED_SIZE), ...tab.query });
    try {
      const response = await apiFetch(`${API_ENDPOINTS.posts.list}?${params}`, { credentials: "include" });
      if (!response.ok) throw new Error(`${tab.key} 게시글 목록 응답 오류: ${response.status}`);
      const data = await response.json();
      setFeeds((current) => ({ ...current, [tab.key]: Array.isArray(data.content) ? data.content.slice(0, HOME_FEED_SIZE) : [] }));
    } catch {
      setFeedErrors((current) => ({ ...current, [tab.key]: true }));
    } finally {
      setFeedLoading((current) => ({ ...current, [tab.key]: false }));
    }
  }, []);

  useEffect(() => {
    if (requestedFeeds.current.has("all")) return;
    const timer = window.setTimeout(() => void loadFeed(ALL_FEED_TAB), 0);
    return () => window.clearTimeout(timer);
  }, [loadFeed]);

  // 서버가 그린 첫 목록은 로그인 정보 없이 만든다. 로그인한 회원이면 차단한 회원의 글이 빠진 목록으로 조용히 한 번 다시 읽는다 (IKA-151).
  // 불러오는 중 표시를 띄우지 않고, 실패하면 서버가 그린 목록을 그대로 둔다.
  const hasInitialPosts = initial.posts !== null;
  useEffect(() => {
    if (!hasInitialPosts) return;
    let cancelled = false;
    const params = new URLSearchParams({ page: "1", size: String(HOME_FEED_SIZE), ...ALL_FEED_TAB.query });
    void fetchViewer()
      .then(async (viewer) => {
        if (cancelled || !viewer) return;
        const response = await apiFetch(`${API_ENDPOINTS.posts.list}?${params}`, { credentials: "include" });
        if (!response.ok) return;
        const data = await response.json();
        if (!cancelled && Array.isArray(data.content)) {
          setFeeds((current) => ({ ...current, all: data.content.slice(0, HOME_FEED_SIZE) }));
        }
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, [hasInitialPosts]);

  const showFeed = useCallback((tab: HomeFeedTab) => {
    setActiveFeed(tab.key);
    if (!requestedFeeds.current.has(tab.key)) void loadFeed(tab);
  }, [loadFeed]);

  // 고른 탭을 주소(?tab=)에 남긴다. 글을 보고 뒤로가기하면 같은 탭으로 돌아오고, 주소를 공유해도 그 탭이 열린다.
  const selectFeed = (tab: HomeFeedTab) => {
    showFeed(tab);
    const url = new URL(window.location.href);
    if (tab.key === "all") url.searchParams.delete("tab");
    else url.searchParams.set("tab", tab.key);
    window.history.replaceState(null, "", url);
  };

  // 서버는 전체글 탭으로 그리므로, 주소에 탭이 있으면 화면이 뜬 뒤 그 탭으로 바꾼다. 없는 게시판 코드는 무시한다.
  const restoredTab = useRef(false);
  useEffect(() => {
    if (restoredTab.current) return;
    restoredTab.current = true;
    const key = new URLSearchParams(window.location.search).get("tab");
    const tab = key ? feedTabs.find((item) => item.key === key) : undefined;
    if (!tab || tab.key === "all") return;
    const timer = window.setTimeout(() => showFeed(tab), 0);
    return () => window.clearTimeout(timer);
  }, [feedTabs, showFeed]);

  return (
    <div className="community-page">
      <TopNav />
      <main className="community-container home-main">
        {/* 소개 문구는 헤더 로고 옆에 보인다. 홈 제목은 화면 낭독기와 검색엔진용으로 둔다. */}
        <h1 className="sr-only">윈터스포츠 커뮤니티 눈팅</h1>
        {/* 앱 웹뷰는 사이트 헤더를 숨기므로 홈 맨 위에만 로고와 글쓰기를 둔다. 메뉴는 앱 하단 탭이 맡는다. */}
        <div className="app-home-header app-only">
          <span className="alpine-logo" aria-hidden="true">
            <SnowflakeMark />
            <RotatingWordmark />
          </span>
          <Link href={writeHref} className="btn-outline-pill">
            글쓰기
          </Link>
        </div>
        <HomeTopBanner />
        {/* TIER 1: Left Board Feed + Right Live Chat */}
        <div className="home-tier-1">
          <section className="home-feed tier-1-left">
            <div className="post-board">
              {/* 모바일 전용 제목 줄. 아래 카풀과 동행과 같은 버튼, 링크 모양으로 글쓰기와 전체 보기를 둔다. PC는 탭 옆 버튼을 그대로 쓴다. */}
              {/* 앱 전용 제목 줄. 게시판 탭이 따로 있어 카테고리 버튼 없이 최신 글 몇 개와 전체 보기만 둔다. */}
              <div className="section-head app-home-feed-head app-only">
                <div className="section-head-title">
                  <h2>최신 글</h2>
                </div>
                <div className="section-actions">
                  <Link href="/posts" className="board-tabs-more">
                    전체 보기 →
                  </Link>
                </div>
              </div>
              <div className="section-head home-board-head">
                <div className="section-head-title">
                  <h2>게시판</h2>
                </div>
                <div className="section-actions">
                  <Link href={writeHref} className="btn-outline-pill">
                    글쓰기
                  </Link>
                  <Link href={activeFeedConfig.moreHref} className="board-tabs-more">
                    전체 보기 →
                  </Link>
                </div>
              </div>
              <nav className="board-tabs" aria-label="홈 게시판 선택">
                <div className="filter-pills" style={{ "--home-tab-cols": mobileTabColumns(feedTabs.length) } as CSSProperties}>
                  {feedTabs.map((tab) => (
                    <button
                      key={tab.key}
                      type="button"
                      className={activeFeed === tab.key ? "active" : ""}
                      aria-pressed={activeFeed === tab.key}
                      onClick={() => selectFeed(tab)}
                    >
                      {tab.label}
                    </button>
                  ))}
                </div>
                <div className="board-tabs-actions">
                  <Link href={activeFeedConfig.moreHref} className="board-tabs-more">
                    더보기 →
                  </Link>
                  <Link href={writeHref} className="board-tabs-write">
                    <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">edit</span>
                    글쓰기
                  </Link>
                </div>
              </nav>

              {/* 게시판 목록처럼 최신 공지 하나만 피드 위에 고정한다. 공지 탭에서는 목록과 겹치므로 숨긴다. */}
              {initial.latestNotice && activeFeed !== "NOTICE" && (
                <section className="board-notices home-latest-notice" aria-label="최신 공지">
                  <article className="m-row">
                    <div className="m-row-left">
                      <span className="m-cat notice">공지사항</span>
                      <Link href={`/posts/${initial.latestNotice.publicId}`} className="m-title-link">
                        <strong className="m-title">{initial.latestNotice.title}</strong>
                      </Link>
                    </div>
                    <div className="m-row-right">
                      <span className="m-author">
                        <b>{initial.latestNotice.writerNickname}</b>
                      </span>
                      <span className="m-stats">
                        <span className="m-stat">
                          <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">visibility</span>
                          {initial.latestNotice.viewCount.toLocaleString("ko-KR")}
                        </span>
                      </span>
                      <time className="m-time" suppressHydrationWarning>{formatCompactTime(initial.latestNotice.createdAt)}</time>
                    </div>
                  </article>
                </section>
              )}

              <div className="compact-post-list" key={activeFeed}>
                {feedLoading[activeFeed] ? (
                  <div className="home-feed-state">
                    <span data-nosnippet className="material-symbols-outlined spin" aria-hidden="true">progress_activity</span>
                    <strong>게시글을 불러오는 중입니다.</strong>
                  </div>
                ) : feedErrors[activeFeed] ? (
                  <div className="home-feed-state error">
                    <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">cloud_off</span>
                    <strong>게시글을 불러오지 못했습니다.</strong>
                    <button type="button" onClick={() => void loadFeed(activeFeedConfig)}>
                      다시 시도
                    </button>
                  </div>
                ) : activePosts.length === 0 ? (
                  <div className="home-feed-state">
                    <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">edit_note</span>
                    <strong>등록된 게시글이 없습니다.</strong>
                  </div>
                ) : (
                  activePosts.map((post) => {
                    return (
                      <Link href={`/posts/${post.publicId}`} className="compact-post m-row" key={post.publicId}>
                        <div className="m-row-left">
                          {activeFeed === "all" && (
                            <span className={`m-cat ${post.categoryCode === "NOTICE" ? "notice" : post.categoryCode === "QNA" ? "accent" : ""}`}>
                              {categoryLabel(boards, post.categoryCode, post.categoryName)}
                            </span>
                          )}
                          <PostImageIcon hasImage={post.hasImage} />
                          <strong className="m-title">{post.title}</strong>
                        </div>
                        <div className="m-row-right">
                          <PostListAuthor nickname={post.writerNickname} profileImageUrl={post.writerProfileImageUrl} publicId={post.writerPublicId} />
                          <span className="m-stats">
                            {post.commentCount > 0 ? (
                              <span className="m-stat m-stat-comment hot" title={`댓글 ${post.commentCount}`}>
                                <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">
                                  chat_bubble
                                </span>
                                {post.commentCount}
                              </span>
                            ) : (
                              <span className="m-stat m-stat-comment is-empty" aria-hidden="true" />
                            )}
                            <span className="m-stat m-stat-view" title={`조회 ${post.viewCount.toLocaleString("ko-KR")}`}>
                              <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">
                                visibility
                              </span>
                              {post.viewCount.toLocaleString("ko-KR")}
                            </span>
                          </span>
                          <time className="m-time" suppressHydrationWarning>{formatCompactTime(post.createdAt)}</time>
                        </div>
                      </Link>
                    );
                  })
                )}
              </div>
              {/* 홈은 15개까지만 보인다. 더 볼 글은 페이지가 있는 게시판 목록으로 보낸다. */}
              {!feedLoading[activeFeed] && !feedErrors[activeFeed] && activePosts.length >= HOME_FEED_SIZE && (
                <Link href={activeFeedConfig.moreHref} className="home-feed-more">
                  {activeFeed === "all" ? "전체글" : `${activeFeedConfig.label} 글`} 더 보기 →
                </Link>
              )}
            </div>
          </section>

          {!inApp && (
            <div className="home-live-chat tier-1-right">
              <LiveChatSection currentMember={profile} />
            </div>
          )}
        </div>

        {/* TIER 2: Full-Width Wide Snow Report Section */}
        {/* 관리자가 날씨 자리를 중간으로 골랐을 때만 게시판 아래, 오늘의 설질 위에 주간 날씨가 나온다 (IKA-144). */}
        <HomeSlotWeather placement="MIDDLE" />

        <section className="snow-report-widget home-tier-2">
          <div className="section-head">
            <div className="section-head-title">
              <div className="section-title-inline">
                <h2>오늘의 설질</h2>
                <time className="snow-date-badge">{koreanToday}</time>
              </div>
            </div>
            <div className="section-actions">
              <Link href="/resort-reports" className="board-tabs-more">
                전체 제보 보기 →
              </Link>
            </div>
          </div>

          <form className="snow-report-compose unified-capsule-form" onSubmit={handleSnowReportSubmit}>
            <CompactSelect
              value={snowReportResort}
              options={resortMasterList.map((resort) => ({
                value: String(resort.id),
                label: getResortReportDisplayName(resort.name),
              }))}
              onChange={setSnowReportResort}
              ariaLabel="리조트 선택"
              disabled={resortMasterError || resortMasterList.length === 0 || !reportSeasonOpen}
            />
            <input
              value={snowReportContent}
              onChange={(event) => setSnowReportContent(event.target.value)}
              onClick={() => {
                if (!profile) {
                  router.push("/login");
                }
              }}
              readOnly={!profile}
              maxLength={100}
              placeholder={
                !reportSeasonOpen
                  ? "설질 제보는 10월부터 4월까지 받습니다"
                  : profile
                    ? "지금 설질과 대기 시간을 한 줄로 알려 주세요"
                    : "로그인하고 설질 제보하기"
              }
              aria-label="설질 제보 내용"
              className={!profile ? "cursor-pointer" : undefined}
              disabled={!reportSeasonOpen || resortMasterError}
            />
            <button
              type="submit"
              className="capsule-send-btn"
              disabled={profile ? (!snowReportContent.trim() || submittingReport || !reportSeasonOpen || resortMasterError || resortMasterList.length === 0) : false}
            >
              {profile ? (submittingReport ? "등록 중" : "제보 등록") : "로그인"}
            </button>
          </form>

          {resortMasterError && (
            <p className="snow-report-empty">리조트 목록을 불러오지 못해 제보를 등록할 수 없습니다.</p>
          )}

          <div className="snow-report-list snow-wide-list">
            {reportStatus === "loading" ? (
              <div className="snow-empty-state" role="status">
                <span className="snow-empty-icon">
                  <span data-nosnippet className="material-symbols-outlined spin" aria-hidden="true">progress_activity</span>
                </span>
                <div className="snow-empty-copy">
                  <strong>오늘의 설질 제보를 불러오는 중입니다.</strong>
                </div>
              </div>
            ) : reportStatus === "error" ? (
              <div className="snow-empty-state">
                <span className="snow-empty-icon">
                  <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">cloud_off</span>
                </span>
                <div className="snow-empty-copy">
                  <strong>설질 제보를 불러오지 못했습니다.</strong>
                </div>
                <button type="button" className="home-widget-retry" onClick={() => void loadTodayReports()}>
                  다시 시도
                </button>
              </div>
            ) : todayReports.length === 0 ? (
              <div className="snow-empty-state">
                <div className="snow-empty-copy">
                  <strong>오늘 등록된 설질 제보가 아직 없습니다</strong>
                  <span>위 입력창에서 리조트를 선택하고 첫 번째 현장 설질, 대기열 소식을 공유해 보세요.</span>
                </div>
              </div>
            ) : (
              todayReports.map((report) => {
                const resort = RESORT_MAP[report.resortCode];
                return (
                  <article className="snow-report-row snow-wide-row" key={report.reportId}>
                    <span className={`snow-report-tag ${resort?.markerClass ?? "bg-[#3f6f8f]"}`}>
                      {getResortReportDisplayName(report.resortName)}
                    </span>
                    <strong className="snow-report-content" title={report.content}>
                      {report.content}
                    </strong>
                    <span className="snow-report-author">{report.authorNickname}</span>
                    <time className="snow-report-time">{formatReportTime(report.createdAt)}</time>
                  </article>
                );
              })
            )}
          </div>
        </section>

        {/* TIER 3: 50:50 Carpool & Used Market */}
        <div className="home-tier-3">
          <section className="carpool-widget tier-3-left" id="carpool">
            <div className="section-head">
              <div className="section-head-title">
                <h2>카풀과 동행</h2>
              </div>
              <div className="section-actions">
                <Link href="/carpool/new" className="btn-outline-pill">
                  + 모집 등록
                </Link>
                <Link href="/carpool" className="board-tabs-more">
                  전체 보기 →
                </Link>
              </div>
            </div>

            <div className="carpool-compact-list">
              {carpoolStatus === "loading" ? (
                <div className="carpool-widget-empty">
                  <span data-nosnippet className="material-symbols-outlined spin" aria-hidden="true">
                    progress_activity
                  </span>
                  <p>카풀 모집글을 불러오는 중입니다.</p>
                </div>
              ) : carpoolStatus === "error" ? (
                <div className="carpool-widget-empty">
                  <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">
                    cloud_off
                  </span>
                  <p>카풀 모집글을 불러오지 못했습니다.</p>
                  <button type="button" className="home-widget-retry" onClick={() => void loadCarpools()}>
                    다시 시도
                  </button>
                </div>
              ) : carpools.length === 0 ? (
                <div className="carpool-widget-empty">
                  <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">
                    directions_car
                  </span>
                  <p>등록된 카풀 모집글이 없습니다.</p>
                </div>
              ) : (
                carpools.map((item) => (
                  <Link href={`/carpool/${item.publicId}`} className="carpool-row" key={item.publicId}>
                    <div className="cp-left">
                      <span className={`cp-equip ${item.equipmentLoadAvailable ? "ok" : "no"}`}>
                        {item.equipmentLoadAvailable ? "장비가능" : "장비불가"}
                      </span>
                      <div className="cp-route">
                        <b>{item.departureRegion}</b>
                        <span className="arr">→</span>
                        <em>{item.destinationResortName}</em>
                      </div>
                      <span className="cp-date">{item.departureAt ? formatShortDateTime(item.departureAt) : ""}</span>
                    </div>
                    <div className="cp-right">
                      <span className="cp-seat">{item.passengerCapacity}명</span>
                      <strong className="cp-price">{item.estimatedCostPerPerson.toLocaleString("ko-KR")}원</strong>
                    </div>
                  </Link>
                ))
              )}
            </div>
          </section>

          <section className="market-widget tier-3-right" id="market">
            <div className="section-head">
              <div className="section-head-title">
                <h2>중고장터</h2>
              </div>
              <div className="section-actions">
                <Link href="/market" className="board-tabs-more">
                  장터 바로가기 →
                </Link>
              </div>
            </div>

            {marketStatus === "loading" ? (
              <div className="market-preview-empty">
                <span data-nosnippet className="material-symbols-outlined spin" aria-hidden="true">progress_activity</span>
                <p>판매 상품을 불러오는 중입니다.</p>
              </div>
            ) : marketStatus === "error" ? (
              <div className="market-preview-empty">
                <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">cloud_off</span>
                <p>판매 상품을 불러오지 못했습니다.</p>
                <button type="button" className="home-widget-retry" onClick={() => void loadMarketPreviews()}>
                  다시 시도
                </button>
              </div>
            ) : marketPreviews.length > 0 ? (
              <div className="market-grid market-preview-grid market-lookbook-4">
                {marketPreviews.map((item, index) => {
                  const detailHref = `/market/${item.publicId}`;
                  const href = profile ? detailHref : `/login?returnUrl=${encodeURIComponent(detailHref)}`;
                  // 공개 미리보기는 제목까지 준다(IKA-153). 제목이 없으면 링크마다 이름이 달라지게 순서를 넣는다.
                  const title = item.title?.trim();
                  return (
                    <Link href={href} key={item.publicId} className="lookbook-item" aria-label={title ? `${title} 매물 보기` : `중고장터 최신 판매글 ${index + 1}번째 보기`}>
                      <div className="lookbook-media">
                        {item.thumbnailImageUrl ? (
                          <Image src={item.thumbnailImageUrl} alt="" width={240} height={192} unoptimized />
                        ) : (
                          <span data-nosnippet className="market-image-placeholder material-symbols-outlined" aria-hidden="true">inventory_2</span>
                        )}
                        <div className="lookbook-glass">
                          <span>매물 보기</span>
                          <i aria-hidden="true">→</i>
                        </div>
                      </div>
                      {title && <p className="lookbook-title">{title}</p>}
                    </Link>
                  );
                })}
              </div>
            ) : (
              <div className="market-preview-empty">
                <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">inventory_2</span>
                <p>등록된 판매 상품이 없습니다.</p>
              </div>
            )}
          </section>
        </div>
        {/* 관리자가 날씨 자리를 하단으로 골랐을 때만 맨 끝에 주간 날씨가 나온다 (IKA-144). */}
        <HomeSlotWeather placement="BOTTOM" />
      </main>
      <Footer />
    </div>
  );
}
