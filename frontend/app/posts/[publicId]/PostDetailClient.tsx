"use client";

import { Fragment, use, useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import Image from "next/image";
import { useRouter } from "next/navigation";
import { Footer, TopNav } from "../../components/SiteChrome";
import { CommentProfileAvatar } from "../../components/CommentProfileAvatar";
import { AvatarCardTrigger } from "../../components/AvatarCardPopup";
import { ReplyComposer } from "../../components/ReplyComposer";
import { PostAdjacentNav } from "./PostAdjacentNav";
import { AuthorMenu } from "../../components/AuthorMenu";
import { DeleteConfirmModal } from "../../components/DeleteConfirmModal";
import dynamic from "next/dynamic";
import { apiFetch, csrfFetch } from "../../lib/csrfFetch";
import { IDEMPOTENCY_HEADER, useIdempotencyKey } from "../../lib/idempotencyKey";
import { API_ENDPOINTS } from "../../lib/api";
import { fetchViewer, isAdminViewer } from "../../lib/viewer";
import { ReportButton } from "../../components/ReportButton";
import KakaoShareButton from "../../components/KakaoShareButton";
import { firstImageUrl, plainTextSummary } from "../../lib/sharePreview";
import { errorText } from "../../lib/errorText";
import { KOREAN_DATE_TIME, formatKoreanDate, formatShortDateTime } from "../../lib/koreanDate";
import { markdownToPlainText } from "../../lib/markdownText";
import { mentionPrefix, mergeReplies, replyCursor } from "../../lib/commentReplies";
// 서버가 넣은 본문 HTML이 첫 화면부터 뷰어와 같은 모양이 되도록 뷰어 스타일을 이 화면 첫 CSS에 싣는다.
import "@toast-ui/editor/dist/toastui-editor-viewer.css";
import { getJson, readApiError, readErrorMessage } from "../../lib/http";
import { confirm, toast } from "../../lib/feedback";
import { track } from "../../lib/analytics";
import { shareInApp } from "../../lib/appBridge";

// 뷰어 코드를 받는 동안에는 서버가 만든 본문 HTML(없으면 평문 본문)이 자리를 채운다.
const ToastViewer = dynamic(() => import("../../components/ToastViewer"), { ssr: false });

const POST_LOAD_TIMEOUT_MS = 10_000;
const COMMENT_MAX_LENGTH = 1000;

interface WriterInfo {
  publicId: string | null;
  nickname: string;
  profileImageUrl: string | null;
}

export interface PostDetail {
  publicId: string;
  categoryName: string;
  categoryCode: string;
  title: string;
  content: string;
  status: string;
  isAnonymous: boolean;
  isAuthor: boolean;
  requiresPassword: boolean;
  viewCount: number;
  commentCount: number;
  likeCount: number;
  dislikeCount: number;
  activeReactionTypes: ("LIKE" | "DISLIKE")[];
  scrapped: boolean;
  writer: WriterInfo;
  images: string[];
  createdAt: string;
}

interface CommentItem {
  commentId: string;
  parentId: string | null;
  writer: WriterInfo | null;
  isAnonymous: boolean;
  writerIp: string;
  content: string;
  isDeleted: boolean;
  /** 내가 차단한 회원의 댓글이면 true. 내용은 서버가 가려서 보낸다 (IKA-151). */
  blockedWriter?: boolean;
  replyCount: number;
  previewReplies: CommentItem[];
  hasMoreReplies: boolean;
  canEdit: boolean;
  requiresPassword: boolean;
  canDelete: boolean;
  requiresDeletePassword: boolean;
  createdAt: string;
  // 관리자 응답에만 온다. 일반 사용자 응답에는 없다.
  blinded?: boolean;
}

interface CommentListResponse {
  publicId: string;
  totalCommentCount: number;
  comments: CommentItem[];
  nextCursor: string | null;
  hasNext: boolean;
}

interface CommentReplyListResponse {
  rootCommentId: string;
  totalReplyCount: number;
  replies: CommentItem[];
  nextCursor: string | null;
  hasNext: boolean;
}

interface ReplyPagingState {
  nextCursor: string | null;
  hasNext: boolean;
  loading: boolean;
}

interface CommentUpdateResponse {
  commentId: string;
  content: string;
  updatedAt: string;
}

export default function PostDetailClient({
  params,
  initialPost,
  initialBodyHtml = null,
}: {
  params: Promise<{ publicId: string }>;
  initialPost: PostDetail | null;
  /** 서버가 initialPost 본문으로 만든 정화된 HTML. 뷰어가 그리기 전까지 보여 준다. */
  initialBodyHtml?: string | null;
}) {
  const router = useRouter();
  const { publicId } = use(params);
  // 서버가 비로그인 기준으로 받은 글을 먼저 그린다. 작성자 여부, 추천 여부, 조회수 반영은 아래 브라우저 요청이 덮어쓴다.
  const [post, setPost] = useState<PostDetail | null>(initialPost);
  const [bodyRendered, setBodyRendered] = useState(false);
  const handleBodyRendered = useCallback(() => setBodyRendered(true), []);
  useEffect(() => {
    if (post) document.title = `${post.title} | 눈팅 SnowThing`;
  }, [post]);
  const [comments, setComments] = useState<CommentItem[]>([]);
  const [totalCommentCount, setTotalCommentCount] = useState(0);
  const [commentNextCursor, setCommentNextCursor] = useState<string | null>(null);
  const [hasNextComments, setHasNextComments] = useState(false);
  const [isLoadingComments, setIsLoadingComments] = useState(true);
  const [commentLoadError, setCommentLoadError] = useState("");
  const [loadMoreCommentError, setLoadMoreCommentError] = useState("");
  const [isLoadingMoreComments, setIsLoadingMoreComments] = useState(false);
  const [replyPagingByRootId, setReplyPagingByRootId] = useState<Record<string, ReplyPagingState>>({});
  const [loading, setLoading] = useState(!initialPost);
  const [errorMsg, setErrorMsg] = useState("");
  const [reactionMsg, setReactionMsg] = useState("");
  const [scrapBusy, setScrapBusy] = useState(false);
  // 추천 아이콘이 튕기는 움직임은 직접 누른 뒤에만 보인다. 이미 추천한 글을 열 때는 움직이지 않는다.
  const [reactionTouched, setReactionTouched] = useState(false);
  const reactionBusyRef = useRef(false);
  const [newCommentText, setNewCommentText] = useState("");
  const [commentAnonPassword, setCommentAnonPassword] = useState("");
  const [submittingComment, setSubmittingComment] = useState(false);
  const isSubmittingCommentRef = useRef(false);
  // 방금 단 답글 id. 더보기 커서로 쓰면 사이 답글을 건너뛰므로 구분해 둔다.
  const localReplyIdsRef = useRef<Set<string>>(new Set());
  const commentIdempotencyKey = useIdempotencyKey();
  const [activeReplyParentId, setActiveReplyParentId] = useState<string | null>(null);
  const [replyText, setReplyText] = useState("");
  const [replyAnonPassword, setReplyAnonPassword] = useState("");
  const [activeEditCommentId, setActiveEditCommentId] = useState<string | null>(null);
  const [editCommentText, setEditCommentText] = useState("");
  const [editCommentPassword, setEditCommentPassword] = useState("");
  const [editCommentError, setEditCommentError] = useState("");
  const [submittingEditComment, setSubmittingEditComment] = useState(false);
  const [activeDeleteCommentId, setActiveDeleteCommentId] = useState<string | null>(null);
  const [deleteCommentPassword, setDeleteCommentPassword] = useState("");
  const [deleteCommentError, setDeleteCommentError] = useState("");
  const [submittingDeleteComment, setSubmittingDeleteComment] = useState(false);
  const [currentUserPublicId, setCurrentUserPublicId] = useState<string | null>(null);
  const [isAdmin, setIsAdmin] = useState(false);
  const [isDeleteModalOpen, setIsDeleteModalOpen] = useState(false);
  const [blindBusy, setBlindBusy] = useState(false);
  const [deleteModalConfig, setDeleteModalConfig] = useState({
    title: "게시글 삭제 확인",
    description: "이 게시글을 삭제할까요?",
    requirePassword: false,
  });

  const handleOpenDeleteModal = () => {
    if (isAdmin) {
      setDeleteModalConfig({
        title: "관리자 게시글 삭제",
        description: "관리자 권한으로 이 게시글을 즉시 삭제 처리합니다.",
        requirePassword: false,
      });
    } else if (post?.requiresPassword) {
      setDeleteModalConfig({
        title: "익명 게시글 삭제",
        description: "익명 게시글 삭제를 위해 작성 시 설정한 비밀번호를 입력해 주세요.",
        requirePassword: true,
      });
    } else {
      setDeleteModalConfig({
        title: "게시글 삭제 확인",
        description: "이 게시글을 삭제할까요?",
        requirePassword: false,
      });
    }
    setIsDeleteModalOpen(true);
  };

  const handleConfirmDelete = async (password: string) => {
    const res = await csrfFetch(API_ENDPOINTS.posts.delete(publicId), {
      method: "DELETE",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        anonymousPassword: password || null,
      }),
    });

    if (res.ok) {
      setIsDeleteModalOpen(false);
      toast.success("글을 삭제했습니다.");
      router.push(post?.categoryCode ? `/posts?category=${encodeURIComponent(post.categoryCode)}` : "/posts");
    } else {
      throw new Error((await readApiError(res, "글을 삭제하지 못했습니다. 잠시 후 다시 시도해 주세요.")).message);
    }
  };

  const fetchComments = useCallback(async (cursor: string | null = null, append = false) => {
    if (append) {
      setLoadMoreCommentError("");
    } else {
      setIsLoadingComments(true);
      setCommentLoadError("");
    }

    try {
      const res = await apiFetch(API_ENDPOINTS.posts.comments(publicId, cursor), { credentials: "include" });

      if (!res.ok) {
        throw new Error(await readErrorMessage(res, "댓글을 불러오지 못했습니다."));
      }

      const data: CommentListResponse = await res.json();
      setComments((current) => {
        if (!append) return data.comments || [];
        const merged = [...current, ...(data.comments || [])];
        return merged.filter(
          (comment, index) => merged.findIndex((candidate) => candidate.commentId === comment.commentId) === index,
        );
      });
      setTotalCommentCount(data.totalCommentCount || 0);
      setCommentNextCursor(data.nextCursor ?? null);
      setHasNextComments(Boolean(data.hasNext));
    } catch (error) {
      console.error("댓글 로드 실패:", error);
      const message = errorText(error, "서버에 연결하지 못했습니다. 인터넷 연결을 확인한 뒤 다시 시도해 주세요.");
      if (append) {
        setLoadMoreCommentError(message);
      } else {
        setCommentLoadError(message);
      }
    } finally {
      if (!append) setIsLoadingComments(false);
    }
  }, [publicId]);

  const handleLoadMoreComments = async () => {
    if (isLoadingMoreComments || !hasNextComments || commentNextCursor == null) return;

    setIsLoadingMoreComments(true);
    try {
      await fetchComments(commentNextCursor, true);
    } finally {
      setIsLoadingMoreComments(false);
    }
  };

  const handleLoadMoreReplies = async (rootCommentId: string) => {
    const root = comments.find((comment) => comment.commentId === rootCommentId);
    if (!root) return;

    const paging = replyPagingByRootId[rootCommentId];
    if (paging?.loading) return;

    const cursor = paging?.nextCursor ?? replyCursor(root.previewReplies, localReplyIdsRef.current);
    setReplyPagingByRootId((current) => ({
      ...current,
      [rootCommentId]: {
        nextCursor: cursor,
        hasNext: paging?.hasNext ?? root.hasMoreReplies,
        loading: true,
      },
    }));

    try {
      const data = await getJson<CommentReplyListResponse>(API_ENDPOINTS.comments.replies(rootCommentId, cursor), "답글을 불러오지 못했습니다.");
      setComments((current) =>
        current.map((comment) => {
          if (comment.commentId !== rootCommentId) return comment;
          return {
            ...comment,
            replyCount: data.totalReplyCount,
            previewReplies: mergeReplies(comment.previewReplies, data.replies || []),
            hasMoreReplies: data.hasNext,
          };
        }),
      );
      setReplyPagingByRootId((current) => ({
        ...current,
        [rootCommentId]: {
          nextCursor: data.nextCursor ?? null,
          hasNext: data.hasNext,
          loading: false,
        },
      }));
    } catch (error) {
      console.error("답글 로드 실패:", error);
      setReplyPagingByRootId((current) => ({
        ...current,
        [rootCommentId]: {
          nextCursor: current[rootCommentId]?.nextCursor ?? cursor,
          hasNext: current[rootCommentId]?.hasNext ?? root.hasMoreReplies,
          loading: false,
        },
      }));
    }
  };

  useEffect(() => {
    const timer = window.setTimeout(() => {
      void (async () => {
        let movingToCarpool = false;
        try {
          // 로그인 정보, 글, 댓글을 함께 요청한다. 본문은 댓글을 기다리지 않고 먼저 보여 주고,
          // 댓글 실패는 댓글 영역에만 표시한다. 백엔드가 멈춰도 로딩 화면에 머물지 않게 시간 제한을 둔다.
          void fetchViewer().then((viewer) => {
            setCurrentUserPublicId(viewer?.publicId ?? null);
            setIsAdmin(isAdminViewer(viewer));
          });
          void fetchComments();

          const res = await apiFetch(API_ENDPOINTS.posts.detail(publicId), { credentials: "include", signal: AbortSignal.timeout(POST_LOAD_TIMEOUT_MS) });
          if (res.ok) {
            const data: PostDetail = await res.json();
            if (data.categoryCode === "CARPOOL") {
              movingToCarpool = true;
              router.replace(`/carpool/${publicId}`);
              return;
            }
            setPost(data);
          } else if (initialPost && res.status >= 500) {
            // 일시 장애면 서버가 그린 글을 그대로 둔다. 삭제(404)와 임시조치(403)는 아래처럼 안내로 바꾼다.
          } else {
            const body = res.status === 403 ? await readApiError(res, "") : null;
            setErrorMsg(body?.code === "POST_009" ? body.message : res.status === 404 ? "게시글을 찾을 수 없거나 삭제되었습니다." : "게시글을 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.");
          }
        } catch {
          // 서버가 그린 글이 있으면 연결 오류로 본문을 지우지 않는다. 로그인 상태만 반영되지 않는다.
          if (!initialPost) setErrorMsg("게시글을 불러오지 못했습니다. 연결 상태를 확인하고 잠시 후 다시 시도해 주세요.");
        } finally {
          if (!movingToCarpool) setLoading(false);
        }
      })();
    }, 0);

    return () => window.clearTimeout(timer);
  }, [fetchComments, initialPost, publicId, router]);

  // 관리자가 글 화면에서 바로 가리거나 가리기를 푼다. 권한은 서버의 관리자 API가 다시 확인한다.
  const handleTogglePostBlind = async () => {
    if (!post || blindBusy) return;
    const blinded = post.status !== "BLOCKED";
    if (!(await confirm(blinded ? { title: "이 글을 가릴까요?", description: "일반 사용자는 목록과 상세 화면에서 볼 수 없게 됩니다.", confirmLabel: "가리기", danger: true } : { title: "이 글의 가리기를 해제할까요?", confirmLabel: "해제" }))) return;
    setBlindBusy(true);
    try {
      const res = await csrfFetch(API_ENDPOINTS.admin.blindPost(post.publicId), {
        method: "PATCH",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ blinded }),
      });
      if (!res.ok) {
        throw new Error(await readErrorMessage(res, "가리기 상태를 바꾸지 못했습니다."));
      }
      setPost((current) => (current ? { ...current, status: blinded ? "BLOCKED" : "NORMAL" } : current));
    } catch (error) {
      toast.error(errorText(error, "서버에 연결하지 못했습니다. 인터넷 연결을 확인한 뒤 다시 시도해 주세요."));
    } finally {
      setBlindBusy(false);
    }
  };

  const handleToggleCommentBlind = async (comment: CommentItem) => {
    const blinded = !comment.blinded;
    if (!(await confirm(blinded ? { title: "이 댓글을 가릴까요?", description: "일반 사용자에게는 내용이 보이지 않게 됩니다.", confirmLabel: "가리기", danger: true } : { title: "이 댓글의 가리기를 해제할까요?", description: "신고로 가린 댓글이면 신고 처리 화면에서 해제해야 합니다.", confirmLabel: "해제" }))) return;
    try {
      const res = await csrfFetch(API_ENDPOINTS.admin.blindComment(comment.commentId), {
        method: "PATCH",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ blinded }),
      });
      if (!res.ok) {
        throw new Error(await readErrorMessage(res, "댓글 가리기 상태를 바꾸지 못했습니다."));
      }
      setReplyPagingByRootId({});
      await fetchComments();
    } catch (error) {
      toast.error(errorText(error, "서버에 연결하지 못했습니다. 인터넷 연결을 확인한 뒤 다시 시도해 주세요."));
    }
  };

  const askLoginForReaction = async () => {
    if (await confirm({ title: "로그인이 필요합니다", description: "추천과 비추천은 로그인해야 할 수 있어요. 로그인 화면으로 이동할까요?", confirmLabel: "로그인" })) {
      router.push(`/login?returnUrl=${encodeURIComponent(`/posts/${publicId}`)}`);
    }
  };

  const handleReaction = async (type: "LIKE" | "DISLIKE") => {
    // 비회원 추천과 비추천은 익명게시판에서만 받는다(서버도 같은 규칙으로 AUTH_020을 준다).
    if (!currentUserPublicId && post?.categoryCode !== "ANONYMOUS") {
      void askLoginForReaction();
      return;
    }
    setReactionTouched(true);
    // 응답 전에 다시 누르면 같은 상태(isActive)로 요청이 한 번 더 나간다. 응답이 올 때까지 받지 않는다.
    if (reactionBusyRef.current) return;
    reactionBusyRef.current = true;
    try {
      const isActive = post?.activeReactionTypes.includes(type) ?? false;
      const res = await csrfFetch(API_ENDPOINTS.posts.reaction(publicId, type), {
        method: isActive ? "DELETE" : "PUT",
      });

      if (res.ok) {
        const data = await res.json();
        setReactionMsg(data.message);
        if (data.active) track("vote", { type });
        setPost((current) => {
          if (!current) return current;
          return {
            ...current,
            likeCount: data.likeCount,
            dislikeCount: data.dislikeCount,
            activeReactionTypes: data.active
              ? Array.from(new Set([...current.activeReactionTypes, type]))
              : current.activeReactionTypes.filter((activeType) => activeType !== type),
          };
        });
        return;
      }

      const errorData = await readApiError(res, "반응을 저장하지 못했습니다. 잠시 후 다시 시도해 주세요.");
      if (errorData.code === "AUTH_020") {
        void askLoginForReaction();
        return;
      }
      setReactionMsg(errorData.message);
    } catch {
      setReactionMsg("서버에 연결하지 못했습니다. 인터넷 연결을 확인한 뒤 다시 시도해 주세요.");
    } finally {
      reactionBusyRef.current = false;
    }
  };

  // 로그인 여부는 서버 응답(401)으로 판단한다. 화면의 로그인 정보가 늦게 오더라도 로그인한 회원을 로그인 화면으로 보내지 않는다.
  const handleScrap = async () => {
    if (!post || scrapBusy) return;
    setScrapBusy(true);
    try {
      const res = await csrfFetch(API_ENDPOINTS.posts.scrap(publicId), {
        method: post.scrapped ? "DELETE" : "PUT",
      });
      if (res.ok) {
        const data: { scrapped: boolean } = await res.json();
        setPost((current) => (current ? { ...current, scrapped: data.scrapped } : current));
        setReactionMsg(data.scrapped ? "스크랩했습니다. 내 정보에서 다시 볼 수 있습니다." : "스크랩을 취소했습니다.");
        return;
      }
      if (res.status === 401) {
        if (await confirm({ title: "로그인이 필요합니다", description: "스크랩하려면 로그인이 필요해요. 로그인 화면으로 이동할까요?", confirmLabel: "로그인" })) {
          router.push(`/login?returnUrl=${encodeURIComponent(`/posts/${publicId}`)}`);
        }
        return;
      }
      setReactionMsg(await readErrorMessage(res, "스크랩하지 못했습니다."));
    } catch {
      setReactionMsg("서버에 연결하지 못했습니다. 인터넷 연결을 확인한 뒤 다시 시도해 주세요.");
    } finally {
      setScrapBusy(false);
    }
  };

  const handleShare = async () => {
    const url = window.location.href;
    if (shareInApp({ url, title: post?.title ?? document.title })) return;
    // 휴대폰에서는 카카오톡 등으로 바로 보낼 수 있는 공유 창을 먼저 연다. 데스크톱은 기존처럼 주소를 복사한다.
    if (typeof navigator.share === "function" && window.matchMedia("(pointer: coarse)").matches) {
      try {
        await navigator.share({ title: post?.title ?? document.title, url });
        return;
      } catch (error) {
        if (error instanceof DOMException && error.name === "AbortError") return;
      }
    }
    try {
      await navigator.clipboard.writeText(url);
      // 안내를 본문 아래 문구가 아니라 토스트로 띄운다. 공유 버튼은 글 위쪽에 있어 아래 문구는 보이지 않았다.
      toast.success("게시글 주소를 복사했습니다.");
    } catch {
      toast.error("주소를 복사하지 못했습니다.");
    }
  };

  const isAnonymousPost = Boolean(post?.isAnonymous || post?.categoryCode === "ANONYMOUS");
  const canWriteComment = isAnonymousPost || Boolean(currentUserPublicId);

  const handleCreateComment = async (parentId: string | null) => {
    if (isSubmittingCommentRef.current || submittingComment) return;
    const text = parentId ? replyText : newCommentText;
    if (!text.trim()) {
      toast.error("댓글 내용을 입력해 주세요.");
      return;
    }

    let isAnonymous = false;
    let anonymousPassword: string | null = null;

    if (isAnonymousPost) {
      isAnonymous = true;
      if (!currentUserPublicId) {
        const pwd = parentId ? replyAnonPassword : commentAnonPassword;
        if (!pwd.trim()) {
          toast.error("비밀번호를 입력해 주세요.");
          return;
        }
        if (pwd.trim().length < 4 || pwd.trim().length > 20) {
          toast.error("비밀번호는 4~20자로 입력해 주세요.");
          return;
        }
        anonymousPassword = pwd.trim();
      }
    } else {
      if (!currentUserPublicId) {
        if (await confirm({ title: "로그인이 필요합니다", description: "댓글을 작성하려면 로그인이 필요합니다. 로그인 화면으로 이동할까요?", confirmLabel: "로그인" })) {
          router.push(`/login?returnUrl=${encodeURIComponent(`/posts/${publicId}`)}`);
        }
        return;
      }
      isAnonymous = false;
      anonymousPassword = null;
    }

    isSubmittingCommentRef.current = true;
    setSubmittingComment(true);
    try {
      const body = JSON.stringify({
        parentId,
        content: text.trim(),
        isAnonymous,
        anonymousPassword,
      });
      const res = await csrfFetch(API_ENDPOINTS.posts.comments(publicId), {
        method: "POST",
        headers: { "Content-Type": "application/json", [IDEMPOTENCY_HEADER]: commentIdempotencyKey.keyFor(body) },
        body,
      });

      if (res.ok) {
        commentIdempotencyKey.reset();
        const createdComment: CommentItem = await res.json();
        if (parentId) {
          setReplyText("");
          setReplyAnonPassword("");
          setActiveReplyParentId(null);
          setComments((current) =>
            current.map((comment) => {
              if (comment.commentId !== parentId) return comment;
              // 답글이 많아도 방금 단 답글은 바로 보이게 목록 끝에 붙인다.
              localReplyIdsRef.current.add(String(createdComment.commentId));
              return {
                ...comment,
                replyCount: comment.replyCount + 1,
                previewReplies: mergeReplies(comment.previewReplies, [createdComment]),
              };
            }),
          );
          setTotalCommentCount((current) => current + 1);
        } else {
          setNewCommentText("");
          setCommentAnonPassword("");
          if (hasNextComments) {
            await fetchComments();
          } else {
            setComments((current) => [...current, createdComment]);
            setTotalCommentCount((current) => current + 1);
          }
        }
        setPost((current) => (current ? { ...current, commentCount: current.commentCount + 1 } : current));
        return;
      }

      toast.error((await readApiError(res, "댓글을 등록하지 못했습니다. 잠시 후 다시 시도해 주세요.")).message);
    } catch {
      toast.error("서버에 연결하지 못했습니다. 인터넷 연결을 확인한 뒤 다시 시도해 주세요.");
    } finally {
      isSubmittingCommentRef.current = false;
      setSubmittingComment(false);
    }
  };

  const handleStartEditComment = (comment: CommentItem) => {
    setActiveReplyParentId(null);
    setActiveEditCommentId(comment.commentId);
    setEditCommentText(comment.content);
    setEditCommentPassword("");
    setEditCommentError("");
  };

  const handleCancelEditComment = () => {
    if (submittingEditComment) return;
    setActiveEditCommentId(null);
    setEditCommentText("");
    setEditCommentPassword("");
    setEditCommentError("");
  };

  const handleUpdateComment = async (comment: CommentItem) => {
    const content = editCommentText.trim();
    const requiresPassword = comment.requiresPassword;
    if (!content) {
      setEditCommentError("댓글 내용을 입력해 주세요.");
      return;
    }
    if (content.length > 1000) {
      setEditCommentError("댓글은 1,000자 이하로 입력해 주세요.");
      return;
    }
    if (requiresPassword && !editCommentPassword.trim()) {
      setEditCommentError("익명 댓글 비밀번호를 입력해 주세요.");
      return;
    }
    if (content === comment.content) {
      setEditCommentError("변경된 내용이 없습니다.");
      return;
    }

    setSubmittingEditComment(true);
    setEditCommentError("");
    try {
      const res = await csrfFetch(API_ENDPOINTS.comments.delete(comment.commentId), {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          content,
          anonymousPassword: editCommentPassword.trim() || null,
        }),
      });
      if (!res.ok) {
        throw new Error((await readApiError(res, "댓글을 수정하지 못했습니다. 잠시 후 다시 시도해 주세요.")).message);
      }

      const updated: CommentUpdateResponse = await res.json();
      setComments((current) => updateCommentContent(current, updated.commentId, updated.content));
      setActiveEditCommentId(null);
      setEditCommentText("");
      setEditCommentPassword("");
      setEditCommentError("");
    } catch (error) {
      setEditCommentError(errorText(error, "서버에 연결하지 못했습니다. 인터넷 연결을 확인한 뒤 다시 시도해 주세요."));
    } finally {
      setSubmittingEditComment(false);
    }
  };

  const handleStartDeleteComment = (commentId: string) => {
    setActiveDeleteCommentId(commentId);
    setDeleteCommentPassword("");
    setDeleteCommentError("");
  };

  const handleCancelDeleteComment = () => {
    setActiveDeleteCommentId(null);
    setDeleteCommentPassword("");
    setDeleteCommentError("");
  };

  const handleConfirmDeleteComment = async (comment: CommentItem) => {
    if (comment.requiresDeletePassword && !deleteCommentPassword.trim()) {
      setDeleteCommentError("비밀번호를 입력해 주세요.");
      return;
    }

    setSubmittingDeleteComment(true);
    setDeleteCommentError("");
    try {
      const res = await csrfFetch(API_ENDPOINTS.comments.delete(comment.commentId), {
        method: "DELETE",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ anonymousPassword: deleteCommentPassword.trim() || null }),
      });

      if (!res.ok) {
        throw new Error((await readApiError(res, "댓글을 삭제하지 못했습니다. 잠시 후 다시 시도해 주세요.")).message);
      }

      handleCancelDeleteComment();
      setReplyPagingByRootId({});
      await fetchComments();
      setPost((current) => (current ? { ...current, commentCount: Math.max(0, current.commentCount - 1) } : current));
    } catch (error) {
      setDeleteCommentError(errorText(error, "서버에 연결하지 못했습니다. 인터넷 연결을 확인한 뒤 다시 시도해 주세요."));
    } finally {
      setSubmittingDeleteComment(false);
    }
  };

  if (loading) {
    return (
      <div className="min-h-screen bg-[var(--snow-background)]">
        <TopNav />
        <div className="p-12 text-center text-sm text-[var(--snow-muted)]">불러오는 중입니다.</div>
      </div>
    );
  }

  if (errorMsg || !post) {
    return (
      <div className="min-h-screen bg-[var(--snow-background)]">
        <TopNav />
        <main className="snow-container px-5 py-12 text-center">
          <p className="text-[var(--snow-error)]">{errorMsg || "게시글이 존재하지 않습니다."}</p>
          <Link href="/posts" className="snow-btn-secondary mt-5">
            목록으로 돌아가기
          </Link>
        </main>
      </div>
    );
  }

  return (
    <div className="min-h-screen bg-[var(--snow-background)]">
      <TopNav />
      <main className="post-detail-page community-container content-detail-page">
        <div className="post-detail-toolbar">
          <Link href={`/posts?category=${post.categoryCode}`}><span data-nosnippet className="material-symbols-outlined" aria-hidden="true">arrow_back</span> 목록으로 돌아가기</Link>
        </div>
        <div className="post-detail-layout">
          <div className="post-detail-primary">
          <article className="post-detail-card">
            <div className="post-detail-meta-top">
              <span>#{post.categoryCode === "QNA" ? "질문게시판" : post.categoryName}</span>
              <div><span data-nosnippet className="material-symbols-outlined" aria-hidden="true">visibility</span><span className="sr-only">조회</span>{post.viewCount}<span data-nosnippet className="material-symbols-outlined" aria-hidden="true">chat_bubble</span><span className="sr-only">댓글</span>{post.commentCount}<span data-nosnippet className="material-symbols-outlined" aria-hidden="true">thumb_up</span><span className="sr-only">추천</span>{post.likeCount}</div>
            </div>

            {isAdmin && post.status === "BLOCKED" && (
              <p role="status" className="mt-3 rounded border border-[var(--snow-border)] px-3 py-2 text-sm text-[var(--snow-muted)]">
                가린 글입니다. 일반 사용자에게는 보이지 않고 관리자에게만 보입니다.
              </p>
            )}
            {isAdmin && post.status === "TEMPORARY_HOLD" && (
              <p role="status" className="mt-3 rounded border border-[var(--snow-border)] px-3 py-2 text-sm text-[var(--snow-muted)]">
                신고로 임시조치된 글입니다. 해제는 신고 처리 화면에서 합니다.
              </p>
            )}

            <h1>{post.title}</h1>

            <div className="post-detail-author">
                {isAnonymousPost ? null : (
                <AvatarCardTrigger publicId={post.writer.publicId} nickname={post.writer.nickname} profileImageUrl={post.writer.profileImageUrl}>
                  <CommentProfileAvatar
                    className="post-detail-author-avatar"
                    nickname={post.writer.nickname}
                    profileImageUrl={post.writer.profileImageUrl}
                    size={32}
                  />
                </AvatarCardTrigger>
              )}
              <div><AuthorMenu publicId={isAnonymousPost ? null : post.writer.publicId} nickname={post.writer.nickname} /><small>{formatPostDateTime(post.createdAt)}</small></div>
              {post.categoryCode !== "INQUIRY" && (
                <div className="post-detail-tools">
                  <button type="button" onClick={() => void handleScrap()} disabled={scrapBusy} className={post.scrapped ? "active" : ""} aria-pressed={post.scrapped} title={post.scrapped ? "스크랩됨" : "스크랩"}>
                    <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">bookmark</span>
                    <span className="sr-only">{post.scrapped ? "스크랩됨" : "스크랩"}</span>
                  </button>
                  <button type="button" onClick={() => void handleShare()} title="공유">
                    <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">share</span>
                    <span className="sr-only">공유</span>
                  </button>
                  <KakaoShareButton
                    title={post.title}
                    description={plainTextSummary(post.content, 80) || post.categoryName}
                    url={`/posts/${post.publicId}`}
                    imageUrl={firstImageUrl(post.images, post.content)}
                    buttonTitle="글 보기"
                    iconOnly
                    onFallback={handleShare}
                  />
                  <ReportButton targetType="POST" targetId={publicId} className="post-report-button" />
                </div>
              )}
              {(() => {
                const canEdit = post.isAuthor || post.requiresPassword;
                const canDelete = Boolean(isAdmin || canEdit);
                if (!canEdit && !canDelete) return null;

                return (
                  <div className="post-detail-owner-actions">
                    {canEdit && (
                      <Link href={`/posts/${publicId}/edit`}>
                        수정
                      </Link>
                    )}
                    {isAdmin && (post.status === "NORMAL" || post.status === "BLOCKED") && (
                      <button type="button" disabled={blindBusy} onClick={() => void handleTogglePostBlind()}>
                        {post.status === "BLOCKED" ? "가리기 해제" : "가리기"}
                      </button>
                    )}
                    {canDelete && (
                      <button onClick={handleOpenDeleteModal}>
                        삭제
                      </button>
                    )}
                  </div>
                );
              })()}
            </div>

            <section className="post-detail-content-panel" aria-label="게시글 내용">
              <div className="post-detail-content">
                {/* 서버가 뷰어와 같은 방법으로 만든 HTML을 같은 감싸개 클래스로 먼저 보여 준다. 뷰어가 그리면 같은 화면 갱신에서 치운다. */}
                {!bodyRendered &&
                  (initialBodyHtml && post.content === initialPost?.content ? (
                    <div
                      className="toast-viewer-wrapper text-base leading-8 text-[var(--snow-ink)]"
                      // 서버에서 sanitizeHtml.ts와 같은 규칙으로 정화한 HTML이다(lib/markdownHtml.server.ts).
                      dangerouslySetInnerHTML={{ __html: initialBodyHtml }}
                    />
                  ) : (
                    <div className="whitespace-pre-line text-base leading-8 text-[var(--snow-ink)]">{markdownToPlainText(post.content)}</div>
                  ))}
                <ToastViewer content={post.content} onRendered={handleBodyRendered} />
              </div>
            </section>

            {post.images?.length > 0 && (
              <div className="post-detail-images">
                {post.images.map((imageUrl) => (
                  <Image key={imageUrl} src={imageUrl} alt="첨부 이미지" width={1200} height={900} unoptimized />
                ))}
              </div>
            )}

            {post.categoryCode !== "INQUIRY" && (
            <div className="post-detail-reactions" data-touched={reactionTouched || undefined}>
              {/* 본문 아래에는 추천과 비추천만 둔다. 스크랩, 공유, 신고는 작성자 줄 오른쪽 도구에 있다. */}
              <div className="post-vote">
                <button type="button" onClick={() => handleReaction("LIKE")} className={post.activeReactionTypes.includes("LIKE") ? "active" : ""} aria-pressed={post.activeReactionTypes.includes("LIKE")}>
                  <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">thumb_up</span>
                  <span>추천</span>
                  <strong>{post.likeCount}</strong>
                </button>
                <button type="button" onClick={() => handleReaction("DISLIKE")} className={post.activeReactionTypes.includes("DISLIKE") ? "active" : ""} aria-pressed={post.activeReactionTypes.includes("DISLIKE")}>
                  <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">thumb_down</span>
                  <span>비추천</span>
                  <strong>{post.dislikeCount}</strong>
                </button>
              </div>
              {reactionMsg && <p className="text-sm font-semibold text-[var(--snow-muted)]">{reactionMsg}</p>}
            </div>
            )}
          </article>

          {/* 댓글이 길어도 바로 넘어갈 수 있게 본문 바로 아래에 둔다. */}
          {post.categoryCode !== "INQUIRY" && <PostAdjacentNav publicId={post.publicId} />}

          <section id="comments" className="post-comments-card">
            <header><h2>댓글 <span>{totalCommentCount}</span></h2></header>

            <div className="post-comment-compose">
              <textarea
                rows={3}
                placeholder={canWriteComment ? "댓글을 작성해 보세요." : "로그인 후 댓글을 작성할 수 있습니다."}
                disabled={!canWriteComment}
                maxLength={COMMENT_MAX_LENGTH}
                value={newCommentText}
                onChange={(event) => setNewCommentText(event.target.value)}
                className="post-comment-textarea"
                aria-label="댓글 입력"
              />
              {canWriteComment && <div className="px-3 pb-1 text-right text-xs text-[var(--snow-muted)]">{newCommentText.length}/{COMMENT_MAX_LENGTH}</div>}
              <div className="post-comment-compose-footer">
                {isAnonymousPost && !currentUserPublicId && (
                  <label className="post-comment-password">
                    <span>비밀번호</span>
                    <input
                      type="password"
                      placeholder="비밀번호 (4~20자)"
                      minLength={4}
                      maxLength={20}
                      value={commentAnonPassword}
                      onChange={(event) => setCommentAnonPassword(event.target.value)}
                    />
                  </label>
                )}
                {canWriteComment ? (
                  <button className="post-comment-submit-button" disabled={submittingComment} onClick={() => void handleCreateComment(null)}>
                    댓글 등록 <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">send</span>
                  </button>
                ) : (
                  <Link className="post-comment-submit-button" href={`/login?returnUrl=${encodeURIComponent(`/posts/${publicId}`)}`}>
                    로그인하고 댓글 쓰기
                  </Link>
                )}
              </div>
            </div>

            <div className="post-comment-list">
              {isLoadingComments ? (
                <p role="status" className="py-8 text-center text-sm text-[var(--snow-muted)]">
                  댓글을 불러오는 중입니다.
                </p>
              ) : commentLoadError ? (
                <div role="alert" className="grid justify-items-center gap-3 py-8 text-center">
                  <p className="text-sm text-red-600">{commentLoadError}</p>
                  <button
                    type="button"
                    onClick={() => void fetchComments()}
                    className="snow-btn-secondary"
                  >
                    다시 시도
                  </button>
                </div>
              ) : comments.length === 0 ? (
                <p className="py-8 text-center text-sm text-[var(--snow-muted)]">첫 댓글을 작성해 보세요.</p>
              ) : (
                comments.map((comment) => (
                  <CommentRow
                    key={comment.commentId}
                    item={comment}
                    isAnonymousPost={isAnonymousPost}
                    currentUserPublicId={currentUserPublicId}
                    activeReplyParentId={activeReplyParentId}
                    setActiveReplyParentId={setActiveReplyParentId}
                    replyText={replyText}
                    setReplyText={setReplyText}
                    replyAnonPassword={replyAnonPassword}
                    setReplyAnonPassword={setReplyAnonPassword}
                    handleCreateComment={handleCreateComment}
                    activeEditCommentId={activeEditCommentId}
                    editCommentText={editCommentText}
                    setEditCommentText={setEditCommentText}
                    editCommentPassword={editCommentPassword}
                    setEditCommentPassword={setEditCommentPassword}
                    editCommentError={editCommentError}
                    submittingEditComment={submittingEditComment}
                    handleStartEditComment={handleStartEditComment}
                    handleCancelEditComment={handleCancelEditComment}
                    handleUpdateComment={handleUpdateComment}
                    activeDeleteCommentId={activeDeleteCommentId}
                    deleteCommentPassword={deleteCommentPassword}
                    setDeleteCommentPassword={setDeleteCommentPassword}
                    deleteCommentError={deleteCommentError}
                    submittingDeleteComment={submittingDeleteComment}
                    handleStartDeleteComment={handleStartDeleteComment}
                    handleCancelDeleteComment={handleCancelDeleteComment}
                    handleConfirmDeleteComment={handleConfirmDeleteComment}
                    submittingComment={submittingComment}
                    handleLoadMoreReplies={handleLoadMoreReplies}
                    isLoadingReplies={Boolean(replyPagingByRootId[comment.commentId]?.loading)}
                    onToggleBlind={isAdmin ? (target) => void handleToggleCommentBlind(target) : undefined}
                  />
                ))
              )}
            </div>

            {!isLoadingComments && !commentLoadError && hasNextComments && (
              <div className="post-comments-more">
                {loadMoreCommentError && (
                  <p role="alert" className="text-center text-sm text-red-600">
                    {loadMoreCommentError}
                  </p>
                )}
                <button
                  type="button"
                  disabled={isLoadingMoreComments}
                  onClick={() => void handleLoadMoreComments()}
                  className="post-comments-more-button"
                >
                  {isLoadingMoreComments
                    ? "댓글을 불러오는 중"
                    : loadMoreCommentError
                      ? "댓글 더보기 다시 시도"
                      : "댓글 더보기 (20개)"}
                </button>
              </div>
            )}
          </section>

          </div>
        </div>
      </main>

      <DeleteConfirmModal
        isOpen={isDeleteModalOpen}
        onClose={() => setIsDeleteModalOpen(false)}
        onConfirm={handleConfirmDelete}
        title={deleteModalConfig.title}
        description={deleteModalConfig.description}
        requirePassword={deleteModalConfig.requirePassword}
      />
      <Footer />
    </div>
  );
}

function CommentRow({
  item,
  isAnonymousPost,
  currentUserPublicId,
  activeReplyParentId,
  setActiveReplyParentId,
  replyText,
  setReplyText,
  replyAnonPassword,
  setReplyAnonPassword,
  handleCreateComment,
  submittingComment,
  activeEditCommentId,
  editCommentText,
  setEditCommentText,
  editCommentPassword,
  setEditCommentPassword,
  editCommentError,
  submittingEditComment,
  handleStartEditComment,
  handleCancelEditComment,
  handleUpdateComment,
  activeDeleteCommentId,
  deleteCommentPassword,
  setDeleteCommentPassword,
  deleteCommentError,
  submittingDeleteComment,
  handleStartDeleteComment,
  handleCancelDeleteComment,
  handleConfirmDeleteComment,
  handleLoadMoreReplies,
  isLoadingReplies,
  onToggleBlind,
}: {
  item: CommentItem;
  isAnonymousPost: boolean;
  currentUserPublicId: string | null;
  activeReplyParentId: string | null;
  setActiveReplyParentId: (id: string | null) => void;
  replyText: string;
  setReplyText: (text: string) => void;
  replyAnonPassword: string;
  setReplyAnonPassword: (value: string) => void;
  handleCreateComment: (parentId: string | null) => Promise<void>;
  submittingComment: boolean;
  activeEditCommentId: string | null;
  editCommentText: string;
  setEditCommentText: (text: string) => void;
  editCommentPassword: string;
  setEditCommentPassword: (password: string) => void;
  editCommentError: string;
  submittingEditComment: boolean;
  handleStartEditComment: (comment: CommentItem) => void;
  handleCancelEditComment: () => void;
  handleUpdateComment: (comment: CommentItem) => Promise<void>;
  activeDeleteCommentId: string | null;
  deleteCommentPassword: string;
  setDeleteCommentPassword: (password: string) => void;
  deleteCommentError: string;
  submittingDeleteComment: boolean;
  handleStartDeleteComment: (commentId: string) => void;
  handleCancelDeleteComment: () => void;
  handleConfirmDeleteComment: (comment: CommentItem) => Promise<void>;
  handleLoadMoreReplies: (rootCommentId: string) => Promise<void>;
  isLoadingReplies: boolean;
  onToggleBlind?: (comment: CommentItem) => void;
}) {
  const canEdit = canEditComment(item);
  const canDelete = canDeleteComment(item);
  const isEditing = activeEditCommentId === item.commentId;
  // 답글 입력창은 답글 버튼을 누른 댓글 바로 아래에 연다. 답글의 답글이면 @닉네임을 넣어 둔다. 저장은 최상위 댓글에 단다.
  const [replyTarget, setReplyTarget] = useState<{ commentId: string } | null>(null);
  const replyInputRef = useRef<HTMLTextAreaElement>(null);
  const isReplyOpen = activeReplyParentId === item.commentId && replyTarget !== null;
  const displayName = (comment: CommentItem) => (isAnonymousPost ? `익명 (${comment.writerIp})` : getWriterName(comment));
  const openReply = (target: CommentItem) => {
    const targetId = String(target.commentId);
    if (isReplyOpen && replyTarget?.commentId === targetId) {
      setActiveReplyParentId(null);
      setReplyTarget(null);
      return;
    }
    const isRoot = target.commentId === item.commentId;
    setReplyTarget({ commentId: targetId });
    // 익명 글은 모두 "익명 (IP 일부)"로 보여 호출 문구가 누구인지 구분해 주지 못하므로 넣지 않는다.
    setReplyText(isRoot || isAnonymousPost ? "" : mentionPrefix(displayName(target)));
    setActiveReplyParentId(item.commentId);
  };
  const closeReply = () => {
    setActiveReplyParentId(null);
    setReplyTarget(null);
  };
  const isReplyingTo = (comment: CommentItem) => isReplyOpen && replyTarget?.commentId === String(comment.commentId);
  const renderReplyComposer = (nested: boolean) => (
    <ReplyComposer
      inputRef={replyInputRef}
      value={replyText}
      onChange={setReplyText}
      onCancel={closeReply}
      onSubmit={() => void handleCreateComment(item.commentId)}
      submitting={submittingComment}
      loginRequired={!isAnonymousPost && !currentUserPublicId}
      anonymous={isAnonymousPost}
      password={isAnonymousPost && !currentUserPublicId ? { value: replyAnonPassword, onChange: setReplyAnonPassword } : undefined}
      nested={nested}
    />
  );

  useEffect(() => {
    if (!isReplyOpen) return;
    const input = replyInputRef.current;
    if (!input) return;
    input.focus({ preventScroll: true });
    input.setSelectionRange(input.value.length, input.value.length);
    input.scrollIntoView({ block: "nearest", behavior: "smooth" });
    // 대상이 바뀔 때만 다시 맞춘다.
  }, [isReplyOpen, replyTarget?.commentId]);

  return (
    <div className="post-comment-item">
      <div className={`comment-youtube-row ${isAnonymousPost ? "anonymous-comment-row" : ""}`}>
        {!isAnonymousPost && <AvatarCardTrigger publicId={item.isAnonymous || item.isDeleted ? null : item.writer?.publicId} nickname={getWriterName(item)} profileImageUrl={item.writer?.profileImageUrl}><CommentProfileAvatar nickname={getWriterName(item)} profileImageUrl={item.writer?.profileImageUrl} /></AvatarCardTrigger>}
        <div className="comment-youtube-body">
          <header>
            <AuthorMenu
              className={item.isDeleted ? "deleted" : ""}
              publicId={isAnonymousPost || item.isAnonymous || item.isDeleted ? null : item.writer?.publicId}
              nickname={isAnonymousPost ? `익명 (${item.writerIp})` : getWriterName(item)}
            />
            <time>{formatShortDateTime(item.createdAt)}</time>
            {canDelete && (
              <CommentDeleteInline
                comment={item}
                isActive={activeDeleteCommentId === item.commentId}
                onOpen={() => handleStartDeleteComment(item.commentId)}
                onClose={handleCancelDeleteComment}
                password={deleteCommentPassword}
                setPassword={setDeleteCommentPassword}
                error={activeDeleteCommentId === item.commentId ? deleteCommentError : ""}
                submitting={submittingDeleteComment}
                onConfirm={() => void handleConfirmDeleteComment(item)}
              />
            )}
          </header>
          {isEditing ? (
            <CommentEditForm
              comment={item}
              content={editCommentText}
              setContent={setEditCommentText}
              password={editCommentPassword}
              setPassword={setEditCommentPassword}
              error={editCommentError}
              submitting={submittingEditComment}
              requiresPassword={item.requiresPassword}
              onCancel={handleCancelEditComment}
              onSubmit={() => void handleUpdateComment(item)}
            />
          ) : (
            <>
              <p className={item.isDeleted || item.blockedWriter ? "deleted" : ""}>{item.content}</p>
              <div className="comment-youtube-actions">
                <button type="button" onClick={() => openReply(item)}>{isReplyingTo(item) ? "답글 취소" : "답글"}</button>
                {canEdit && <button type="button" onClick={() => handleStartEditComment(item)}>수정</button>}
                {!item.isDeleted && <ReportButton targetType="COMMENT" targetId={item.commentId} />}
                <CommentBlindButton comment={item} onToggleBlind={onToggleBlind} />
              </div>
            </>
          )}
        </div>
      </div>
      {isReplyingTo(item) && renderReplyComposer(false)}

      {item.previewReplies.length > 0 && (
          <div className="comment-reply-list">
            {item.previewReplies.map((reply) => (
              <Fragment key={reply.commentId}>
              <ReplyRow
                item={reply}
                isAnonymousPost={isAnonymousPost}
                onReply={() => openReply(reply)}
                isReplying={isReplyingTo(reply)}
                isEditing={activeEditCommentId === reply.commentId}
                editCommentText={editCommentText}
                setEditCommentText={setEditCommentText}
                editCommentPassword={editCommentPassword}
                setEditCommentPassword={setEditCommentPassword}
                editCommentError={editCommentError}
                submittingEditComment={submittingEditComment}
                handleStartEditComment={handleStartEditComment}
                handleCancelEditComment={handleCancelEditComment}
                handleUpdateComment={handleUpdateComment}
                activeDeleteCommentId={activeDeleteCommentId}
                deleteCommentPassword={deleteCommentPassword}
                setDeleteCommentPassword={setDeleteCommentPassword}
                deleteCommentError={deleteCommentError}
                submittingDeleteComment={submittingDeleteComment}
                handleStartDeleteComment={handleStartDeleteComment}
                handleCancelDeleteComment={handleCancelDeleteComment}
                handleConfirmDeleteComment={handleConfirmDeleteComment}
                onToggleBlind={onToggleBlind}
              />
              {isReplyingTo(reply) && renderReplyComposer(true)}
              </Fragment>
            ))}
          </div>
      )}

      {item.hasMoreReplies && (
          <div className="comment-reply-more">
            <button
              type="button"
              disabled={isLoadingReplies}
              onClick={() => void handleLoadMoreReplies(item.commentId)}
              className="text-black disabled:text-[var(--snow-muted)]"
            >
              {isLoadingReplies ? "답글을 불러오는 중" : `답글 더보기 (총 ${item.replyCount}개)`}
            </button>
          </div>
      )}

    </div>
  );
}

function ReplyRow({
  item,
  isAnonymousPost,
  onReply,
  isReplying,
  isEditing,
  editCommentText,
  setEditCommentText,
  editCommentPassword,
  setEditCommentPassword,
  editCommentError,
  submittingEditComment,
  handleStartEditComment,
  handleCancelEditComment,
  handleUpdateComment,
  activeDeleteCommentId,
  deleteCommentPassword,
  setDeleteCommentPassword,
  deleteCommentError,
  submittingDeleteComment,
  handleStartDeleteComment,
  handleCancelDeleteComment,
  handleConfirmDeleteComment,
  onToggleBlind,
}: {
  item: CommentItem;
  isAnonymousPost: boolean;
  onReply: () => void;
  isReplying: boolean;
  isEditing: boolean;
  editCommentText: string;
  setEditCommentText: (text: string) => void;
  editCommentPassword: string;
  setEditCommentPassword: (password: string) => void;
  editCommentError: string;
  submittingEditComment: boolean;
  handleStartEditComment: (comment: CommentItem) => void;
  handleCancelEditComment: () => void;
  handleUpdateComment: (comment: CommentItem) => Promise<void>;
  activeDeleteCommentId: string | null;
  deleteCommentPassword: string;
  setDeleteCommentPassword: (password: string) => void;
  deleteCommentError: string;
  submittingDeleteComment: boolean;
  handleStartDeleteComment: (commentId: string) => void;
  handleCancelDeleteComment: () => void;
  handleConfirmDeleteComment: (comment: CommentItem) => Promise<void>;
  onToggleBlind?: (comment: CommentItem) => void;
}) {
  const canEdit = canEditComment(item);
  const canDelete = canDeleteComment(item);

  return (
    <div className="post-comment-reply">
      <div className={`comment-youtube-row ${isAnonymousPost ? "anonymous-comment-row" : ""}`}>
        <span data-nosnippet className="material-symbols-outlined comment-reply-arrow" aria-hidden="true">subdirectory_arrow_right</span>
        {!isAnonymousPost && <AvatarCardTrigger publicId={item.isAnonymous || item.isDeleted ? null : item.writer?.publicId} nickname={getWriterName(item)} profileImageUrl={item.writer?.profileImageUrl}><CommentProfileAvatar nickname={getWriterName(item)} profileImageUrl={item.writer?.profileImageUrl} /></AvatarCardTrigger>}
        <div className="comment-youtube-body">
          <header>
            <AuthorMenu
              className={item.isDeleted ? "deleted" : ""}
              publicId={isAnonymousPost || item.isAnonymous || item.isDeleted ? null : item.writer?.publicId}
              nickname={isAnonymousPost ? `익명 (${item.writerIp})` : getWriterName(item)}
            />
            <time>{formatShortDateTime(item.createdAt)}</time>
          {canDelete && (
            <CommentDeleteInline
              comment={item}
              isActive={activeDeleteCommentId === item.commentId}
              onOpen={() => handleStartDeleteComment(item.commentId)}
              onClose={handleCancelDeleteComment}
              password={deleteCommentPassword}
              setPassword={setDeleteCommentPassword}
              error={activeDeleteCommentId === item.commentId ? deleteCommentError : ""}
              submitting={submittingDeleteComment}
              onConfirm={() => void handleConfirmDeleteComment(item)}
            />
          )}
          </header>
          {isEditing ? (
            <CommentEditForm
              comment={item}
              content={editCommentText}
              setContent={setEditCommentText}
              password={editCommentPassword}
              setPassword={setEditCommentPassword}
              error={editCommentError}
              submitting={submittingEditComment}
              requiresPassword={item.requiresPassword}
              onCancel={handleCancelEditComment}
              onSubmit={() => void handleUpdateComment(item)}
            />
          ) : <p className={item.isDeleted || item.blockedWriter ? "deleted" : ""}>{item.content}</p>}
          {!item.isDeleted && !isEditing && <div className="comment-youtube-actions">
            <button type="button" onClick={onReply}>{isReplying ? "답글 취소" : "답글"}</button>
            {canEdit && <button type="button" onClick={() => handleStartEditComment(item)}>수정</button>}
            <ReportButton targetType="COMMENT" targetId={item.commentId} />
            <CommentBlindButton comment={item} onToggleBlind={onToggleBlind} />
          </div>}
          {item.isDeleted && item.blinded && !isEditing && <div className="comment-youtube-actions">
            <CommentBlindButton comment={item} onToggleBlind={onToggleBlind} />
          </div>}
        </div>
      </div>
    </div>
  );
}

function CommentEditForm({
  comment,
  content,
  setContent,
  password,
  setPassword,
  error,
  submitting,
  requiresPassword,
  onCancel,
  onSubmit,
}: {
  comment: CommentItem;
  content: string;
  setContent: (content: string) => void;
  password: string;
  setPassword: (password: string) => void;
  error: string;
  submitting: boolean;
  requiresPassword: boolean;
  onCancel: () => void;
  onSubmit: () => void;
}) {
  const contentId = `comment-edit-content-${comment.commentId}`;
  const passwordId = `comment-edit-password-${comment.commentId}`;

  return (
    <div className="mt-3 rounded border border-[var(--snow-border)] bg-[var(--snow-background)] p-4">
      <label htmlFor={contentId} className="text-[13px] font-semibold text-[var(--snow-ink)]">
        댓글 내용
      </label>
      <textarea
        id={contentId}
        rows={3}
        maxLength={1000}
        value={content}
        disabled={submitting}
        onChange={(event) => setContent(event.target.value)}
        className="snow-textarea mt-2 min-h-[100px]"
      />
      <div className="mt-1 text-right text-xs text-[var(--snow-muted)]">{content.length}/1000</div>
      {requiresPassword && (
        <div className="mt-3">
          <label htmlFor={passwordId} className="text-[13px] font-semibold text-[var(--snow-ink)]">
            비밀번호
          </label>
          <input
            id={passwordId}
            type="password"
            value={password}
            disabled={submitting}
            onChange={(event) => setPassword(event.target.value)}
            placeholder="작성할 때 입력한 비밀번호"
            className="snow-input mt-2 w-full sm:w-64"
          />
        </div>
      )}
      {error && <p className="mt-3 text-sm font-bold text-[var(--snow-error)]">{error}</p>}
      <div className="mt-4 flex justify-end gap-2">
        <button type="button" disabled={submitting} onClick={onCancel} className="snow-btn-secondary">
          취소
        </button>
        <button type="button" disabled={submitting} onClick={onSubmit} className="snow-btn-primary">
          {submitting ? "수정 중" : "수정 완료"}
        </button>
      </div>
    </div>
  );
}

/** 관리자에게만 넘기는 onToggleBlind가 있을 때만 그린다. 그냥 지운 댓글은 되살릴 수 없어 버튼을 두지 않는다. */
function CommentBlindButton({ comment, onToggleBlind }: { comment: CommentItem; onToggleBlind?: (comment: CommentItem) => void }) {
  if (!onToggleBlind || (comment.isDeleted && !comment.blinded)) return null;
  return (
    <button type="button" onClick={() => onToggleBlind(comment)}>
      {comment.blinded ? "가리기 해제" : "가리기"}
    </button>
  );
}

function getWriterName(comment: CommentItem) {
  if (comment.isAnonymous) return `익명 (${comment.writerIp})`;
  return comment.writer?.nickname || "탈퇴한 회원";
}

function canEditComment(comment: CommentItem) {
  return comment.canEdit;
}

function updateCommentContent(comments: CommentItem[], commentId: string, content: string) {
  return comments.map((comment) => {
    if (comment.commentId === commentId) return { ...comment, content };
    return {
      ...comment,
      previewReplies: comment.previewReplies.map((reply) =>
        reply.commentId === commentId ? { ...reply, content } : reply,
      ),
    };
  });
}

function CommentDeleteInline({
  comment,
  isActive,
  onOpen,
  onClose,
  password,
  setPassword,
  error,
  submitting,
  onConfirm,
}: {
  comment: CommentItem;
  isActive: boolean;
  onOpen: () => void;
  onClose: () => void;
  password: string;
  setPassword: (val: string) => void;
  error: string;
  submitting: boolean;
  onConfirm: () => void;
}) {
  return (
    <div className="relative inline-flex items-center">
      <button
        type="button"
        onClick={isActive ? onClose : onOpen}
        className={`comment-delete-toggle${isActive ? " active" : ""}`}
        title={isActive ? "취소" : "댓글 삭제"}
      >
        <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">close</span>
      </button>

      {isActive && (
        <>
          {/* 외부 클릭 시 닫히도록 투명 백드롭 오버레이 */}
          <div className="fixed inset-0 z-40" onClick={onClose} />

          {/* 시간 및 아이콘 바로 아래에 완벽하게 플로팅되는 팝오버 (레이아웃 밀림 0) */}
          <div className="comment-delete-popover">
            {comment.requiresDeletePassword ? (
              <input
                type="password"
                placeholder="비밀번호"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === "Enter") {
                    e.preventDefault();
                    onConfirm();
                  } else if (e.key === "Escape") {
                    onClose();
                  }
                }}
                autoFocus
              />
            ) : (
              <span className="comment-delete-question">
                삭제할까요?
              </span>
            )}
            <button
              type="button"
              onClick={onConfirm}
              disabled={submitting}
              className="comment-delete-confirm"
            >
              {submitting ? "삭제 중" : "확인"}
            </button>
            <button
              type="button"
              onClick={onClose}
              className="comment-delete-close"
              title="취소"
            >
              <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">close</span>
            </button>
            {error && (
              <div className="comment-delete-error" role="alert">
                {error}
              </div>
            )}
          </div>
        </>
      )}
    </div>
  );
}

function formatPostDateTime(dateString: string): string {
  return formatKoreanDate(dateString, KOREAN_DATE_TIME);
}


function canDeleteComment(comment: CommentItem): boolean {
  return comment.canDelete;
}
