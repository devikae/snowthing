export type AnswerDraftStatus = "DRAFT" | "REVIEW_REQUIRED" | "APPROVED" | "PUBLISHED" | "REJECTED";

export const ANSWER_DRAFT_STATUS_LABEL: Record<AnswerDraftStatus, string> = {
  DRAFT: "작성 중",
  REVIEW_REQUIRED: "검토 대기",
  APPROVED: "승인됨",
  PUBLISHED: "게시됨",
  REJECTED: "거절됨",
};

export interface AnswerDraftListItem {
  draftId: string;
  status: AnswerDraftStatus;
  targetPostPublicId: string;
  bodyPreview: string;
  evidenceCount: number;
  createdByNickname: string;
  createdByToken: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface AnswerDraftListResponse {
  items: AnswerDraftListItem[];
  page: number;
  size: number;
  hasNext: boolean;
  publishEnabled: boolean;
}

export interface AnswerDraftEvidence {
  evidenceId: string;
  chunkHash: string;
  currentStatus: "MATCH" | "CHANGED" | "UNAVAILABLE";
  title: string | null;
  url: string | null;
  text: string | null;
}

export interface AnswerDraftAudit {
  action: "SAVE" | "APPROVE" | "REJECT" | "PUBLISH" | "PUBLISH_REJECTED";
  actorNickname: string | null;
  viaToken: boolean;
  reasonCode: string | null;
  createdAt: string;
}

export interface AnswerDraftDetail {
  draftId: string;
  status: AnswerDraftStatus;
  version: number;
  target: {
    postPublicId: string;
    visible: boolean;
    title: string | null;
    url: string | null;
    contentVersion: number | null;
  };
  body: string;
  evidence: AnswerDraftEvidence[];
  createdByNickname: string;
  createdByToken: boolean;
  createdAt: string;
  reviewedByNickname: string | null;
  reviewedAt: string | null;
  approvedByNickname: string | null;
  approvedAt: string | null;
  approvedPostContentVersion: number | null;
  rejectReason: string | null;
  publishedCommentId: string | null;
  publishedByNickname: string | null;
  publishedAt: string | null;
  publishEnabled: boolean;
  audits: AnswerDraftAudit[];
}

export interface ApiTokenItem {
  tokenId: string;
  name: string;
  tokenPrefix: string;
  scopes: Array<"READ" | "DRAFT">;
  createdAt: string;
  expiresAt: string;
  revokedAt: string | null;
  lastUsedAt: string | null;
  active: boolean;
}

export type AdminMemberStatus = "ACTIVE" | "SUSPENDED" | "WITHDRAWN";

export const MEMBER_STATUS_LABEL: Record<AdminMemberStatus, string> = {
  ACTIVE: "정상",
  SUSPENDED: "정지",
  WITHDRAWN: "탈퇴",
};

/** admin.css의 상태 배지 색을 그대로 쓴다. */
export const MEMBER_STATUS_BADGE: Record<AdminMemberStatus, string> = {
  ACTIVE: "APPROVED",
  SUSPENDED: "REJECTED",
  WITHDRAWN: "DRAFT",
};

export const MEMBER_ROLE_LABEL: Record<AdminMember["role"], string> = {
  ROLE_USER: "일반 회원",
  ROLE_ADMIN: "운영자",
};

export interface AdminMember {
  publicId: string;
  email: string;
  nickname: string;
  status: AdminMemberStatus;
  role: "ROLE_USER" | "ROLE_ADMIN";
  createdAt: string;
  /** 정지가 끝나는 시각(KST). 무기한 정지거나 정지가 아니면 null. */
  suspendedUntil: string | null;
  suspendReason: string | null;
}

export interface AdminMemberListResponse {
  items: AdminMember[];
  page: number;
  size: number;
  hasNext: boolean;
}

export interface AdminPage<T> {
  items: T[];
  page: number;
  size: number;
  hasNext: boolean;
}

export interface AdminDailyCount {
  date: string;
  signups: number;
  posts: number;
  comments: number;
}

export interface AdminOverview {
  days: number;
  today: AdminDailyCount;
  series: AdminDailyCount[];
  pendingReports: number;
  unansweredInquiries: number;
}

export interface AdminActionLogItem {
  id: number;
  action: string;
  targetType: string;
  targetId: string;
  reason: string | null;
  actorNickname: string | null;
  actorPublicId: string | null;
  createdAt: string;
}

export interface AdminMemberDetail {
  publicId: string;
  maskedEmail: string;
  nickname: string;
  status: AdminMemberStatus;
  role: AdminMember["role"];
  createdAt: string;
  suspendedUntil: string | null;
  suspendReason: string | null;
  emailVerified: boolean;
  hasPassword: boolean;
  socialProviders: string[];
  postCount: number;
  commentCount: number;
  recentPosts: {
    publicId: string;
    title: string;
    categoryCode: string;
    categoryName: string;
    status: string;
    isDeleted: boolean;
    createdAt: string;
  }[];
  recentComments: {
    commentId: number;
    contentPreview: string;
    postPublicId: string;
    postTitle: string;
    postCategoryCode: string;
    isDeleted: boolean;
    isHeld: boolean;
    createdAt: string;
  }[];
  history: AdminActionLogItem[];
}

export interface AdminCommentItem {
  commentId: number;
  contentPreview: string;
  writerNickname: string | null;
  writerPublicId: string | null;
  isAnonymous: boolean;
  isDeleted: boolean;
  isHeld: boolean;
  postPublicId: string;
  postTitle: string;
  postCategoryCode: string;
  createdAt: string;
}

export interface AdminInquiryItem {
  publicId: string;
  title: string;
  writerNickname: string | null;
  answered: boolean;
  commentCount: number;
  createdAt: string;
}

export interface AdminResortReportItem {
  reportId: number;
  resortName: string;
  content: string;
  writerNickname: string | null;
  status: "NORMAL" | "HIDDEN" | "BLOCKED" | "DELETED";
  createdAt: string;
}

export const ACTION_LABEL: Record<string, string> = {
  MEMBER_SUSPEND: "회원 정지",
  MEMBER_REINSTATE: "정지 해제",
  ADMIN_GRANT: "운영자 지정",
  ADMIN_REVOKE: "운영자 해제",
  POST_BLIND: "글 블라인드",
  POST_UNBLIND: "글 블라인드 해제",
  POST_DELETE: "글 삭제",
  COMMENT_BLIND: "댓글 블라인드",
  COMMENT_UNBLIND: "댓글 블라인드 해제",
  COMMENT_DELETE: "댓글 삭제",
  MARKET_MODERATION: "시장 글 상태 변경",
  RESORT_REPORT_MODERATION: "설질 제보 상태 변경",
  CONTENT_REPORT_ACTION: "신고 처리",
  BANNER_CREATE: "배너 추가",
  BANNER_UPDATE: "배너 수정",
  BANNER_DELETE: "배너 삭제",
  CHAT_IP_BAN: "IP 차단",
  CHAT_IP_UNBAN: "IP 차단 해제",
  CHAT_MESSAGE_HIDE: "라이브톡 메시지 가리기",
  CONFIG_UPDATE: "운영 설정 변경",
  SEASON_OPENING_UPDATE: "개장일 변경",
  BANNED_WORD_CREATE: "금칙어 추가",
  BANNED_WORD_DELETE: "금칙어 삭제",
  FILTER_HOLD_RELEASE: "금칙어 보류 공개 전환",
  FILTER_HOLD_DELETE: "금칙어 보류 삭제",
  MODERATION_PASS: "자동 검열 문제없음",
  MODERATION_KEEP: "자동 검열 숨김 유지",
  MODERATION_DELETE: "자동 검열 삭제",
  BOARD_CREATE: "게시판 추가",
  BOARD_UPDATE: "게시판 수정",
  BOARD_STATUS: "게시판 열기, 닫기",
  BOARD_MOVE: "게시판 순서 변경",
  BOARD_DELETE: "게시판 삭제",
  BOARD_RESTORE: "게시판 복구",
  PRACTICE_SKILL_CREATE: "연습 기술 추가",
  PRACTICE_SKILL_UPDATE: "연습 기술 수정",
  PRACTICE_SKILL_STATUS: "연습 기술 열기, 닫기",
  PRACTICE_SKILL_MOVE: "연습 기술 순서 변경",
  PRACTICE_SKILL_DELETE: "연습 기술 삭제",
  PRACTICE_SKILL_RESTORE: "연습 기술 복구",
};

export const TARGET_LABEL: Record<string, string> = {
  MEMBER: "회원",
  POST: "글",
  COMMENT: "댓글",
  RESORT_REPORT: "설질 제보",
  CONTENT_REPORT: "신고",
  BANNER: "배너",
  CHAT_BAN: "IP 차단",
  CHAT_MESSAGE: "라이브톡 메시지",
  CONFIG: "설정",
  SEASON_OPENING: "개장일",
  BANNED_WORD: "금칙어",
  CONTENT_MODERATION: "자동 검열",
  BOARD: "게시판",
  PRACTICE_SKILL: "연습 기술",
};

/** 자동 검열 검토 대기 항목 (IKA-80). 숨김(HIDE)과 검토 대기(REVIEW) 판정만 온다. */
export interface ModerationItem {
  id: string;
  targetType: "POST" | "COMMENT" | "MARKET" | "CARPOOL" | "RESORT_REPORT";
  targetId: string;
  verdict: "HIDE" | "REVIEW";
  stage: "RULE" | "MODERATION_API" | "LLM" | null;
  failed: boolean;
  reasons: string[];
  postPublicId: string | null;
  categoryCode: string | null;
  title: string | null;
  excerpt: string;
  targetState: "VISIBLE" | "HIDDEN" | "DELETED";
  writerNickname: string | null;
  createdAt: string;
  processedAt: string | null;
}

/** 금칙어 보류 검토 항목 (IKA-96). 관리자 화면 전용이라 작성자 IP를 그대로 받는다. */
export interface FilterHoldItem {
  id: string;
  targetType: "POST" | "COMMENT";
  postPublicId: string;
  commentId: string | null;
  categoryCode: string;
  postTitle: string;
  excerpt: string;
  matchedWord: string;
  writerNickname: string | null;
  writerPublicId: string | null;
  anonymous: boolean;
  writerIp: string;
  heldAt: string;
}

export interface BannedWordItem {
  id: number;
  word: string;
  createdAt: string;
}

/** 게시판 코드에 맞는 공개 상세 주소. 시장과 카풀은 전용 화면이 있다. */
export function postHref(categoryCode: string, publicId: string) {
  if (categoryCode === "MARKET") return `/market/${publicId}`;
  if (categoryCode === "CARPOOL") return `/carpool/${publicId}`;
  return `/posts/${publicId}`;
}

export interface ApiErrorBody {
  code?: string;
  message?: string;
}

export { readErrorMessage } from "../lib/http";

export function formatDateTime(value: string | null) {
  if (!value) return "-";
  return value.replace("T", " ").slice(0, 16);
}
