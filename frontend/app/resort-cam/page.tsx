import { getResortCameras } from "./data";
import { ResortCamView } from "./ResortCamView";
import { publicPageMetadata, SITE_URL } from "../lib/siteMetadata";
import { resortSlug } from "./types";

export const metadata = publicPageMetadata(
  "스키장 웹캠 실시간 모아보기, 전국 슬로프캠",
  "비발디파크, 곤지암, 하이원, 모나용평, 웰리힐리, 휘닉스 등 전국 스키장 웹캠을 실시간으로 한곳에서 확인하세요. 리조트별 슬로프캠과 원본 송출 상태를 안내합니다.",
  "/resort-cam",
);

export default async function ResortCamIndexPage() {
  const resorts = await getResortCameras();
  // 검색엔진에 이 페이지가 전국 스키장 웹캠 목록이라는 것과 리조트별 웹캠 페이지를 알린다.
  const structuredData = {
    "@context": "https://schema.org",
    "@type": "CollectionPage",
    name: "스키장 웹캠 실시간 모아보기",
    url: `${SITE_URL}/resort-cam`,
    inLanguage: "ko-KR",
    isPartOf: { "@id": `${SITE_URL}/#website` },
    mainEntity: {
      "@type": "ItemList",
      itemListElement: resorts.map((resort, index) => ({
        "@type": "ListItem",
        position: index + 1,
        name: `${resort.name} 스키장 웹캠`,
        url: `${SITE_URL}/resort-cam/${resortSlug(resort.code)}`,
      })),
    },
  };
  return (
    <>
      <script type="application/ld+json" dangerouslySetInnerHTML={{ __html: JSON.stringify(structuredData).replace(/</g, "\\u003c") }} />
      <ResortCamView resorts={resorts} selectedResortCode={resorts[0]?.code ?? ""} />
    </>
  );
}
