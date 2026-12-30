import Image from "next/image";
import { version as avatarCatalogVersion } from "../../../shared/avatar/items.json";

// 사진도 아바타도 없는 회원의 기본 도트 아바타. shared/avatar에서 빌드 전에 복사된다.
export const DEFAULT_AVATAR_ICON = `/avatar/default-icon.png?v=${avatarCatalogVersion}`;

interface CommentProfileAvatarProps {
  nickname: string;
  profileImageUrl: string | null | undefined;
  className?: string;
  size?: number;
}

export function CommentProfileAvatar({ nickname, profileImageUrl, className = "comment-profile-avatar", size = 38 }: CommentProfileAvatarProps) {
  return (
    <Image
      className={className}
      src={profileImageUrl || DEFAULT_AVATAR_ICON}
      alt={`${nickname} 프로필`}
      width={size}
      height={size}
      unoptimized
    />
  );
}
