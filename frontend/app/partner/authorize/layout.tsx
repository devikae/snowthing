import type { Metadata } from "next";
import { privatePageMetadata } from "../../lib/siteMetadata";

export const metadata: Metadata = privatePageMetadata("앱 연결", "다른 앱에 눈팅 계정을 연결합니다.");

export default function PartnerAuthorizeLayout({ children }: { children: React.ReactNode }) {
  return <>{children}</>;
}
