export const API_BASE_URL = process.env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8080";
export const API_V1_URL = `${API_BASE_URL}/api/v1`;

export type SocialLoginProvider = "google" | "naver" | "kakao" | "apple";

export const API_ENDPOINTS = {
  csrf: `${API_V1_URL}/csrf`,
  auth: {
    login: `${API_V1_URL}/auth/login`,
    logout: `${API_V1_URL}/auth/logout`,
    refresh: `${API_V1_URL}/auth/refresh`,
    // 앱 액세스 토큰(Bearer)으로 앱 웹뷰에 웹 로그인 쿠키를 만든다 (IKA-147).
    appWebSession: `${API_V1_URL}/auth/app/web-session`,
    // 웹뷰 로그인 쿠키로 앱용 1회용 교환 코드를 받는다. 앱은 /auth/app/exchange로 토큰을 받는다.
    appCode: `${API_V1_URL}/auth/app/code`,
    oauth2Authorize: (provider: SocialLoginProvider, returnUrl?: string | null) =>
      `${API_V1_URL}/auth/oauth2/authorize/${provider}${returnUrl ? `?returnUrl=${encodeURIComponent(returnUrl)}` : ""}`,
    oauth2Link: (provider: SocialLoginProvider) => `${API_V1_URL}/auth/oauth2/link/${provider}`,
    // 켜진 소셜 로그인 수단 (IKA-150).
    providers: `${API_V1_URL}/auth/providers`,
    oauth2SignUpPending: `${API_V1_URL}/auth/oauth2/signup/pending`,
    oauth2SignUp: `${API_V1_URL}/auth/oauth2/signup`,
    // 다른 앱(파우더스) 계정 연결. 동의 화면과 마이페이지의 연결된 앱 목록이 쓴다.
    partnerRequest: (requestId: string) => `${API_V1_URL}/auth/partner/requests/${encodeURIComponent(requestId)}`,
    partnerApprove: (requestId: string) => `${API_V1_URL}/auth/partner/requests/${encodeURIComponent(requestId)}/approve`,
    partnerDeny: (requestId: string) => `${API_V1_URL}/auth/partner/requests/${encodeURIComponent(requestId)}/deny`,
    partnerConnections: `${API_V1_URL}/auth/partner/connections`,
    partnerConnection: (clientId: string) => `${API_V1_URL}/auth/partner/connections/${encodeURIComponent(clientId)}`,
    requestSignUpVerification: `${API_V1_URL}/auth/email-verifications/sign-up`,
    confirmSignUpVerification: `${API_V1_URL}/auth/email-verifications/sign-up/confirm`,
    requestPasswordReset: `${API_V1_URL}/auth/password-reset/requests`,
    confirmPasswordReset: `${API_V1_URL}/auth/password-reset/confirm`,
    resetPassword: `${API_V1_URL}/auth/password-reset`,
  },
  members: {
    settings: `${API_V1_URL}/members/me/settings`,
    marketingConsent: `${API_V1_URL}/members/me/marketing-consent`,
    nicknameAvailability: `${API_V1_URL}/members/me/nickname-availability`,
    changePassword: `${API_V1_URL}/members/me/password`,
    withdrawal: `${API_V1_URL}/members/me/withdrawal`,
    resetProfileImage: `${API_V1_URL}/members/me/profile-image`,
    socialAccounts: `${API_V1_URL}/members/me/social-accounts`,
    socialAccount: (provider: SocialLoginProvider) => `${API_V1_URL}/members/me/social-accounts/${provider}`,
    scraps: (cursor?: string | null, size = 20) =>
      `${API_V1_URL}/members/me/scraps?size=${size}${cursor ? `&cursor=${encodeURIComponent(cursor)}` : ""}`,
    me: `${API_V1_URL}/members/me`,
    signup: `${API_V1_URL}/members`,
    emailAvailability: `${API_V1_URL}/members/email-availability`,
  },
  images: {
    profileUpload: `${API_V1_URL}/images/profile`,
    upload: `${API_V1_URL}/images`,
  },
  master: {
    resorts: `${API_V1_URL}/master/resorts`,
    ridingStyles: `${API_V1_URL}/master/riding-styles`,
  },
  posts: {
    list: `${API_V1_URL}/posts`,
    create: `${API_V1_URL}/posts`,
    detail: (publicId: string) => `${API_V1_URL}/posts/${publicId}`,
    update: (publicId: string) => `${API_V1_URL}/posts/${publicId}`,
    delete: (publicId: string) => `${API_V1_URL}/posts/${publicId}`,
    reaction: (publicId: string, type: "LIKE" | "DISLIKE") =>
      `${API_V1_URL}/posts/${publicId}/reaction?type=${type}`,
    scrap: (publicId: string) => `${API_V1_URL}/posts/${publicId}/scrap`,
    adjacent: (publicId: string) => `${API_V1_URL}/posts/${publicId}/adjacent`,
    comments: (publicId: string, cursor?: string | null, size = 20) =>
      `${API_V1_URL}/posts/${publicId}/comments?${
        cursor != null ? `cursor=${cursor}&size=${size}` : `size=${size}`
      }`,
  },
  comments: {
    replies: (commentId: string, cursor?: string | null, size = 20) =>
      `${API_V1_URL}/comments/${commentId}/replies?${
        cursor != null ? `cursor=${cursor}&size=${size}` : `size=${size}`
      }`,
    delete: (commentId: string) => `${API_V1_URL}/comments/${commentId}`,
  },
  chat: {
    recent: `${API_V1_URL}/chat/recent`,
    me: `${API_V1_URL}/chat/me`,
    report: (messageId: string) => `${API_V1_URL}/chat/messages/${encodeURIComponent(messageId)}/reports`,
  },
  resortCams: {
    list: `${API_V1_URL}/resort-cams`,
    weather: (resortCode: string) => `${API_V1_URL}/resort-cams/${encodeURIComponent(resortCode)}/weather`,
  },
  slopeSpecs: {
    resorts: `${API_V1_URL}/slopes/resorts`,
  },
  market: {
    categories: `${API_V1_URL}/market/categories`,
    preview: `${API_V1_URL}/market-listings/preview`,
    list: `${API_V1_URL}/market-listings`,
    create: `${API_V1_URL}/market-listings`,
    detail: (publicId: string) => `${API_V1_URL}/market-listings/${publicId}`,
    update: (publicId: string) => `${API_V1_URL}/market-listings/${publicId}`,
    delete: (publicId: string) => `${API_V1_URL}/market-listings/${publicId}`,
    tradeStatus: (publicId: string) => `${API_V1_URL}/market-listings/${publicId}/trade-status`,
  },
  carpool: {
    list: `${API_V1_URL}/carpools`,
    detail: (publicId: string) => `${API_V1_URL}/carpools/${publicId}`,
    create: `${API_V1_URL}/carpools`,
    update: (publicId: string) => `${API_V1_URL}/carpools/${publicId}`,
    delete: (publicId: string) => `${API_V1_URL}/carpools/${publicId}`,
    autoPreview: `${API_V1_URL}/carpools/auto-preview`,
    places: (query: string) => `${API_V1_URL}/carpools/places?query=${encodeURIComponent(query)}`,
    participation: (publicId: string) => `${API_V1_URL}/carpools/${publicId}/participation`,
    requestRide: (publicId: string) => `${API_V1_URL}/carpools/${publicId}/riders`,
    decideRide: (publicId: string, memberPublicId: string, action: "confirm" | "reject") =>
      `${API_V1_URL}/carpools/${publicId}/riders/${encodeURIComponent(memberPublicId)}/${action}`,
    reviews: (publicId: string) => `${API_V1_URL}/carpools/${publicId}/reviews`,
    reviewSummary: (memberPublicId: string) =>
      `${API_V1_URL}/carpools/members/${encodeURIComponent(memberPublicId)}/review-summary`,
    myReviews: `${API_V1_URL}/carpools/reviews/me`,
  },
  resortReports: {
    today: (resortId?: number, page = 1, size = 20) =>
      `${API_V1_URL}/resort-reports/today?page=${page}&size=${size}${resortId ? `&resortId=${resortId}` : ""}`,
    create: `${API_V1_URL}/resort-reports`,
    delete: (reportId: number) => `${API_V1_URL}/resort-reports/${reportId}`,
  },
  reports: {
    create: `${API_V1_URL}/reports`,
  },
  seasonLogs: {
    me: (season?: number) => `${API_V1_URL}/season-logs/me${season ? `?season=${season}` : ""}`,
    visits: `${API_V1_URL}/season-logs/me/visits`,
    visit: (visitDate: string) => `${API_V1_URL}/season-logs/me/visits/${visitDate}`,
    share: (seasonStartYear: number) => `${API_V1_URL}/season-logs/me/shares/${seasonStartYear}`,
    shared: (shareToken: string) => `${API_V1_URL}/season-shares/${encodeURIComponent(shareToken)}`,
  },
  practice: {
    skills: `${API_V1_URL}/practice/skills`,
    me: `${API_V1_URL}/practice/me`,
    stamps: `${API_V1_URL}/practice/me/stamps`,
    stamp: (skillCode: string, date: string) => `${API_V1_URL}/practice/me/stamps/${encodeURIComponent(skillCode)}/${date}`,
    title: `${API_V1_URL}/practice/me/title`,
    share: `${API_V1_URL}/practice/me/share`,
    shared: (shareToken: string) => `${API_V1_URL}/practice-shares/${encodeURIComponent(shareToken)}`,
    summary: (memberPublicId: string) => `${API_V1_URL}/practice/members/${encodeURIComponent(memberPublicId)}/summary`,
  },
  admin: {
    reports: (status: string, page: number) => `${API_V1_URL}/admin/reports?status=${status}&page=${page}`,
    reportAction: (reportId: number) => `${API_V1_URL}/admin/reports/${reportId}/actions`,
    answerDrafts: (status: string, page: number, size = 20) =>
      `${API_V1_URL}/admin/answer-drafts?page=${page}&size=${size}${status ? `&status=${encodeURIComponent(status)}` : ""}`,
    answerDraft: (draftId: string) => `${API_V1_URL}/admin/answer-drafts/${encodeURIComponent(draftId)}`,
    answerDraftAction: (draftId: string, action: "approve" | "reject" | "publish") =>
      `${API_V1_URL}/admin/answer-drafts/${encodeURIComponent(draftId)}/${action}`,
    apiTokens: `${API_V1_URL}/admin/api-tokens`,
    revokeApiToken: (tokenId: string) => `${API_V1_URL}/admin/api-tokens/${encodeURIComponent(tokenId)}/revoke`,
    members: (query: string, page: number, size = 20) =>
      `${API_V1_URL}/admin/members?page=${page}&size=${size}${query ? `&query=${encodeURIComponent(query)}` : ""}`,
    memberStatusAction: (publicId: string, action: "suspend" | "reinstate") =>
      `${API_V1_URL}/admin/members/${encodeURIComponent(publicId)}/${action}`,
    memberRoleAction: (publicId: string, action: "grant-admin" | "revoke-admin") =>
      `${API_V1_URL}/admin/members/${encodeURIComponent(publicId)}/${action}`,
    searchReconcile: `${API_V1_URL}/admin/search/reconcile`,
    searchOutboxSummary: `${API_V1_URL}/admin/search/outbox/summary`,
    dmMailSwitches: `${API_V1_URL}/admin/dm-mail/switches`,
    dmMailOutboxSummary: `${API_V1_URL}/admin/dm-mail/outbox/summary`,
    stats: `${API_V1_URL}/admin/dashboard/stats`,
    configs: `${API_V1_URL}/admin/configs`,
    updateConfig: (key: string) => `${API_V1_URL}/admin/configs/${encodeURIComponent(key)}`,
    posts: (filter: AdminPostFilter, page = 0, size = 20, category?: string) =>
      `${API_V1_URL}/admin/posts?filter=${filter}&page=${page}&size=${size}${category ? `&category=${encodeURIComponent(category)}` : ""}`,
    overview: (days: 7 | 30) => `${API_V1_URL}/admin/dashboard/overview?days=${days}`,
    memberDetail: (publicId: string) => `${API_V1_URL}/admin/members/${encodeURIComponent(publicId)}`,
    comments: (params: { filter: string; query: string; author: string; page: number; size?: number }) =>
      `${API_V1_URL}/admin/comments?${new URLSearchParams({
        filter: params.filter,
        page: String(params.page),
        size: String(params.size ?? 20),
        ...(params.query ? { query: params.query } : {}),
        ...(params.author ? { author: params.author } : {}),
      }).toString()}`,
    blindComment: (commentId: number | string) => `${API_V1_URL}/admin/comments/${commentId}/blind`,
    deleteComment: (commentId: number) => `${API_V1_URL}/admin/comments/${commentId}`,
    inquiries: (status: string, page: number, size = 20) =>
      `${API_V1_URL}/admin/inquiries?status=${status}&page=${page}&size=${size}`,
    resortReports: (status: string, page: number, size = 20) =>
      `${API_V1_URL}/admin/resort-reports?status=${status}&page=${page}&size=${size}`,
    resortReportModeration: (reportId: number) => `${API_V1_URL}/admin/resort-reports/${reportId}/moderation-status`,
    marketModeration: (publicId: string) =>
      `${API_V1_URL}/admin/market-listings/${encodeURIComponent(publicId)}/moderation-status`,
    actionLogs: (params: { action: string; targetType: string; targetId: string; page: number; size?: number }) =>
      `${API_V1_URL}/admin/action-logs?${new URLSearchParams({
        page: String(params.page),
        size: String(params.size ?? 20),
        ...(params.action ? { action: params.action } : {}),
        ...(params.targetType ? { targetType: params.targetType } : {}),
        ...(params.targetId ? { targetId: params.targetId } : {}),
      }).toString()}`,
    blindPost: (publicId: string) => `${API_V1_URL}/admin/posts/${encodeURIComponent(publicId)}/blind`,
    deletePost: (publicId: string) => `${API_V1_URL}/admin/posts/${encodeURIComponent(publicId)}`,
    bannedIps: `${API_V1_URL}/admin/chat/banned-ips`,
    unbanIp: (id: number) => `${API_V1_URL}/admin/chat/banned-ips/${id}`,
    banMessageIp: (messageId: string) => `${API_V1_URL}/admin/chat/messages/${encodeURIComponent(messageId)}/ban-ip`,
    hideChatMessage: (messageId: string) => `${API_V1_URL}/admin/chat/messages/${encodeURIComponent(messageId)}`,
    banners: `${API_V1_URL}/admin/banners`,
    bannerDetail: (id: number) => `${API_V1_URL}/admin/banners/${id}`,
    seasonOpenings: `${API_V1_URL}/admin/season-openings`,
    boards: `${API_V1_URL}/admin/boards`,
    board: (code: string) => `${API_V1_URL}/admin/boards/${encodeURIComponent(code)}`,
    boardStatus: (code: string, status: "OPEN" | "HIDDEN") => `${API_V1_URL}/admin/boards/${encodeURIComponent(code)}/status?status=${status}`,
    boardMove: (code: string, direction: "UP" | "DOWN") => `${API_V1_URL}/admin/boards/${encodeURIComponent(code)}/move?direction=${direction}`,
    boardRestore: (code: string) => `${API_V1_URL}/admin/boards/${encodeURIComponent(code)}/restore`,
    practiceSkills: `${API_V1_URL}/admin/practice/skills`,
    practiceSkill: (code: string) => `${API_V1_URL}/admin/practice/skills/${encodeURIComponent(code)}`,
    practiceSkillStatus: (code: string, status: "OPEN" | "HIDDEN") => `${API_V1_URL}/admin/practice/skills/${encodeURIComponent(code)}/status?status=${status}`,
    practiceSkillMove: (code: string, direction: "UP" | "DOWN") => `${API_V1_URL}/admin/practice/skills/${encodeURIComponent(code)}/move?direction=${direction}`,
    practiceSkillRestore: (code: string) => `${API_V1_URL}/admin/practice/skills/${encodeURIComponent(code)}/restore`,
    bannedWords: `${API_V1_URL}/admin/banned-words`,
    bannedWord: (id: number) => `${API_V1_URL}/admin/banned-words/${id}`,
    filterHolds: (page: number, size = 20) => `${API_V1_URL}/admin/filter-holds?page=${page}&size=${size}`,
    filterHold: (id: string) => `${API_V1_URL}/admin/filter-holds/${encodeURIComponent(id)}`,
    filterHoldAction: (id: string, action: "release" | "ban-ip") =>
      `${API_V1_URL}/admin/filter-holds/${encodeURIComponent(id)}/${action}`,
    moderations: (page: number, size = 20) => `${API_V1_URL}/admin/moderations?page=${page}&size=${size}`,
    moderation: (id: string) => `${API_V1_URL}/admin/moderations/${encodeURIComponent(id)}`,
    moderationAction: (id: string, action: "pass" | "keep") =>
      `${API_V1_URL}/admin/moderations/${encodeURIComponent(id)}/${action}`,
  },
  public: {
    configs: `${API_V1_URL}/public/configs`,
    banners: `${API_V1_URL}/public/banners`,
    seasonOpenings: `${API_V1_URL}/public/season-openings`,
    weeklyWeather: `${API_V1_URL}/public/weekly-weather`,
  },
} as const;

export interface ResortReportItem {
  reportId: number;
  resortId: number;
  resortName: string;
  resortCode: string;
  authorNickname: string;
  content: string;
  createdAt: string;
  canDelete: boolean;
}

export interface OffsetPage<T> {
  content: T[];
  pageInfo: {
    page: number;
    totalPages: number;
    totalElements: number;
    hasNext: boolean;
    pageSize: number;
  };
}


export interface AdminDashboardStats {
  totalMembers: number;
  todayNewMembers: number;
  /** 라이브톡 비상 닫기 스위치. false면 관리자만 보낼 수 있다. */
  chatEnabled: boolean;
  anonymousChatEnabled: boolean;
  marketGuestAccessEnabled: boolean;
  /** AI 회원 활동 스위치. installed가 false면 서버 설정으로 기능 전체가 꺼져 있어 스위치가 효과가 없다. */
  aiMembers: {
    installed: boolean;
    postEnabled: boolean;
    commentEnabled: boolean;
    chatEnabled: boolean;
  };
}

/** 쪽지 메일 스위치 하나. serverAllowed가 false면 서버 설정(환경변수)에서 막혀 있어 switchOn이어도 동작하지 않는다. */
export interface AdminDmMailSwitchState {
  configKey: string;
  serverAllowed: boolean;
  switchOn: boolean;
  effective: boolean;
}

export interface AdminDmMailSwitches {
  enqueue: AdminDmMailSwitchState;
  send: AdminDmMailSwitchState;
  mailProviderReady: boolean;
  deadlineHours: number;
}

export interface AdminDmMailOutboxSummary {
  counts: Record<"PENDING" | "PROCESSING" | "ACCEPTED" | "RETRY_WAIT" | "FAILED" | "UNKNOWN" | "SKIPPED", number>;
  oldestOpenCreatedAt: string | null;
  oldestOpenAgeSeconds: number | null;
  attentionCount: number;
  checkedAt: string;
}

export interface SystemConfigItem {
  key: string;
  value: string;
  valueType: string;
  description: string;
  updatedAt: string;
  updatedBy: string;
}

export type AdminPostFilter = "ALL" | "DELETED" | "BLINDED" | "HIDDEN" | "HELD";

export interface AdminPostItem {
  publicId: string;
  title: string;
  content: string;
  writerNickname: string | null;
  writerEmail: string | null;
  isAnonymous: boolean;
  isDeleted: boolean;
  deletedAt: string | null;
  deleterNickname: string | null;
  deleterRole: string | null;
  isDeletedByAuthor: boolean;
  isBlinded: boolean;
  status: string;
  createdAt: string;
  categoryName: string;
}

export interface ChatBannedIpItem {
  id: number;
  bannedIp: string;
  reason: string;
  bannedUntil: string | null;
  createdAt: string;
  createdBy: string;
}

export interface BannerItem {
  id: number;
  title: string;
  imageUrl: string;
  linkUrl: string | null;
  displayOrder: number;
  isActive: boolean;
  startAt: string | null;
  endAt: string | null;
}
