"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import type { KeyboardEvent, MouseEvent, ReactNode } from "react";
import { createPortal } from "react-dom";
import { API_ENDPOINTS } from "../lib/api";
import { composeMessageHref, fetchViewerPublicId } from "../lib/messageApi";
import { CommentProfileAvatar } from "./CommentProfileAvatar";

interface AvatarCard {
  publicId: string;
  nickname: string;
  profileImageUrl: string | null;
  fullImageUrl: string | null;
}

// 같은 화면에서 같은 회원을 여러 번 열어도 한 번만 요청한다.
const cardCache = new Map<string, Promise<AvatarCard>>();

function fetchCard(publicId: string) {
  let cached = cardCache.get(publicId);
  if (!cached) {
    cached = fetch(API_ENDPOINTS.members.avatarCard(publicId), { credentials: "include" }).then(response => {
      if (!response.ok) throw new Error("card");
      return response.json() as Promise<AvatarCard>;
    });
    cached.catch(() => cardCache.delete(publicId));
    cardCache.set(publicId, cached);
  }
  return cached;
}

interface AvatarCardPopupProps {
  publicId: string;
  nickname: string;
  profileImageUrl?: string | null;
  onClose: () => void;
}

/** 전신 아바타 카드. 아바타가 없으면 지금 프로필 이미지를 크게 보여준다. */
export function AvatarCardPopup({ publicId, nickname, profileImageUrl, onClose }: AvatarCardPopupProps) {
  const [card, setCard] = useState<AvatarCard | null>(null);
  const [failed, setFailed] = useState(false);
  const [viewer, setViewer] = useState<string | null>(null);

  useEffect(() => {
    let alive = true;
    fetchCard(publicId).then(data => { if (alive) setCard(data); }).catch(() => { if (alive) setFailed(true); });
    void fetchViewerPublicId().then(value => { if (alive) setViewer(value); });
    return () => { alive = false; };
  }, [publicId]);

  useEffect(() => {
    const closeOnEscape = (event: globalThis.KeyboardEvent) => { if (event.key === "Escape") onClose(); };
    window.addEventListener("keydown", closeOnEscape);
    return () => window.removeEventListener("keydown", closeOnEscape);
  }, [onClose]);

  // 목록 행 전체가 링크인 곳이 있어 포털 안의 클릭도 부모로 올라가지 않게 끊는다.
  const onBackdrop = (event: MouseEvent) => {
    event.stopPropagation();
    const target = event.target as HTMLElement;
    if (event.target === event.currentTarget || target.closest(".author-zoom-close")) {
      event.preventDefault();
      onClose();
    }
  };

  const shownName = card?.nickname ?? nickname;
  return createPortal(
    <div className="author-zoom-backdrop" onClick={onBackdrop}>
      <div role="dialog" aria-modal="true" aria-label={`${shownName} 아바타`} className="author-zoom-card avatar-card">
        <button type="button" className="author-zoom-close" aria-label="닫기" autoFocus>
          <span className="material-symbols-outlined" aria-hidden="true">close</span>
        </button>
        {card?.fullImageUrl ? (
          // eslint-disable-next-line @next/next/no-img-element -- 도트 이미지라 next/image 최적화(리샘플링)를 쓰지 않는다.
          <img className="avatar-card-full" src={card.fullImageUrl} alt={`${shownName}의 아바타`} width={288} height={288} />
        ) : (
          <CommentProfileAvatar nickname={shownName} profileImageUrl={card?.profileImageUrl ?? profileImageUrl} size={160} className="author-zoom-avatar" />
        )}
        <strong>{shownName}</strong>
        {failed && <p className="avatar-card-note">프로필을 불러오지 못했어요.</p>}
        {/* 쪽지는 로그인한 회원이 다른 회원에게만 보낸다(회원 메뉴와 같은 규칙). */}
        {viewer && viewer !== publicId && (
          <Link className="avatar-card-message" href={composeMessageHref({ publicId, nickname: shownName })} onClick={event => event.stopPropagation()}>
            쪽지 보내기
          </Link>
        )}
      </div>
    </div>,
    document.body,
  );
}

interface AvatarCardTriggerProps {
  publicId?: string | null;
  nickname: string;
  profileImageUrl?: string | null;
  className?: string;
  children: ReactNode;
}

/**
 * 닉네임이나 아이콘을 감싸 누르면 전신 카드를 연다. publicId가 없으면(익명, 탈퇴 등) 그냥 내용만 보여준다.
 * 목록 행 링크 안에서도 쓰이므로 button 대신 role=button span을 쓴다(링크 안 button은 HTML 규칙 위반).
 */
export function AvatarCardTrigger({ publicId, nickname, profileImageUrl, className = "avatar-card-trigger", children }: AvatarCardTriggerProps) {
  const [open, setOpen] = useState(false);
  if (!publicId) return <>{children}</>;
  const openCard = (event: MouseEvent | KeyboardEvent) => {
    event.preventDefault();
    event.stopPropagation();
    setOpen(true);
  };
  return (
    <>
      <span role="button" tabIndex={0} className={className} aria-label={`${nickname} 아바타 보기`} onClick={openCard}
        onKeyDown={event => { if (event.key === "Enter" || event.key === " ") openCard(event); }}>
        {children}
      </span>
      {open && <AvatarCardPopup publicId={publicId} nickname={nickname} profileImageUrl={profileImageUrl} onClose={() => setOpen(false)} />}
    </>
  );
}
