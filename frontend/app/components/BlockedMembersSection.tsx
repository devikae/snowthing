"use client";

import { useCallback, useEffect, useState } from "react";
import { BlockedMember, MESSAGE_ENDPOINTS, formatMessageDate, unblockMember } from "../lib/messageApi";
import styles from "./messages.module.css";
import { errorText } from "../lib/errorText";
import { readErrorMessage } from "../lib/http";
import { confirm } from "../lib/feedback";
import { apiFetch } from "../lib/csrfFetch";

/** 설정 화면의 차단 목록. 차단한 회원의 실명 글과 댓글은 가려지고 서로 쪽지를 보낼 수 없다 (IKA-151). */
export function BlockedMembersSection() {
  const [blocks, setBlocks] = useState<BlockedMember[] | null>(null);
  const [error, setError] = useState("");
  const [busyId, setBusyId] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      const response = await apiFetch(MESSAGE_ENDPOINTS.blocks, { credentials: "include", cache: "no-store" });
      if (!response.ok) throw new Error(await readErrorMessage(response, "차단 목록을 불러오지 못했습니다."));
      setBlocks(await response.json());
      setError("");
    } catch (loadError) {
      setError(errorText(loadError, "차단 목록을 불러오지 못했습니다."));
    }
  }, []);

  useEffect(() => {
    const timer = window.setTimeout(() => void load(), 0);
    return () => window.clearTimeout(timer);
  }, [load]);

  const unblock = async (member: BlockedMember) => {
    if (busyId) return;
    if (!(await confirm({ title: `${member.nickname}님의 차단을 해제할까요?`, confirmLabel: "해제" }))) return;
    setBusyId(member.publicId);
    setError("");
    try {
      await unblockMember(member.publicId);
      setBlocks((current) => current?.filter((item) => item.publicId !== member.publicId) ?? null);
    } catch (unblockError) {
      setError(errorText(unblockError, "차단을 해제하지 못했습니다."));
    } finally {
      setBusyId(null);
    }
  };

  return (
    <section className="profile-section">
      <div>
        <h2>차단한 회원</h2>
        <p>차단한 회원의 글, 댓글, 라이브톡 메시지는 보이지 않고 서로 쪽지를 보낼 수 없습니다.</p>
      </div>
      <div>
        {error && <p className={styles.error} role="alert">{error}</p>}
        {blocks === null ? (
          !error && <p className={styles.meta}>차단 목록을 불러오는 중입니다.</p>
        ) : blocks.length === 0 ? (
          <p className={styles.meta}>차단한 회원이 없습니다.</p>
        ) : (
          <ul className={styles.blockList}>
            {blocks.map((member) => (
              <li key={member.publicId}>
                <span>
                  {member.nickname}
                  <small>{formatMessageDate(member.blockedAt)} 차단</small>
                </span>
                <button type="button" className={styles.button} disabled={busyId !== null} onClick={() => void unblock(member)}>
                  {busyId === member.publicId ? "해제 중" : "차단 해제"}
                </button>
              </li>
            ))}
          </ul>
        )}
      </div>
    </section>
  );
}
