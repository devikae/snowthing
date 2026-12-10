"use client";

import dynamic from "next/dynamic";
import Image from "next/image";
import Link from "next/link";
import { use, useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { Footer, TopNav } from "../../../components/SiteChrome";
import { PageHeading } from "../../../components/PageHeading";
import type { ToastEditorHandle } from "../../../components/ToastEditor";
import { API_ENDPOINTS } from "../../../lib/api";
import { apiFetch, csrfFetch } from "../../../lib/csrfFetch";
import { useLeaveWarning } from "../../../lib/useLeaveWarning";
import { useImageUploadLease } from "../../../lib/useImageUploadLease";
import { errorText } from "../../../lib/errorText";
import { OVERSIZED_IMAGE_MESSAGE, isOversizedImage, prepareImagesForUpload } from "../../../lib/imageFile";
import { readErrorMessage } from "../../../lib/http";
import { LoginExpiredNotice } from "../../../components/LoginExpiredNotice";
import { PRODUCT_CONDITION_OPTIONS, TRANSACTION_METHOD_OPTIONS } from "../../marketOptions";

const ToastEditor = dynamic(() => import("../../../components/ToastEditor"), { ssr: false });

interface Category { code: string; name: string }
interface Detail {
  title: string;
  content: string;
  category: Category;
  productCondition: string;
  transactionMethod: string;
  price: number;
  negotiable: boolean;
  free: boolean;
  contact: string;
  images: string[];
  version: number;
  canEdit: boolean;
}


export default function MarketEditPage({ params }: { params: Promise<{ publicId: string }> }) {
  const { publicId } = use(params);
  const router = useRouter();
  useLeaveWarning();
  const editorRef = useRef<ToastEditorHandle>(null);
  const [categories, setCategories] = useState<Category[]>([]);
  const [detail, setDetail] = useState<Detail | null>(null);
  const [categoryCode, setCategoryCode] = useState("");
  const [title, setTitle] = useState("");
  const [productCondition, setProductCondition] = useState("GOOD");
  const [transactionMethod, setTransactionMethod] = useState("BOTH");
  const [price, setPrice] = useState("");
  const [negotiable, setNegotiable] = useState(false);
  const [free, setFree] = useState(false);
  const [contact, setContact] = useState("");
  const [images, setImages] = useState<string[]>([]);
  useImageUploadLease(images);
  const [uploading, setUploading] = useState(false);
  const [error, setError] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [loginExpired, setLoginExpired] = useState(false);

  useEffect(() => {
    void (async () => {
      const [detailResponse, categoryResponse] = await Promise.all([
        apiFetch(API_ENDPOINTS.market.detail(publicId), { credentials: "include" }),
        apiFetch(API_ENDPOINTS.market.categories, { credentials: "include" }),
      ]);
      if (detailResponse.status === 401 || categoryResponse.status === 401) {
        router.replace(`/login?returnUrl=${encodeURIComponent(`/market/${publicId}/edit`)}`);
        return;
      }
      if (!detailResponse.ok || !categoryResponse.ok) {
        setError("판매글 정보를 불러오지 못했습니다.");
        return;
      }
      const listing: Detail = await detailResponse.json();
      if (!listing.canEdit) {
        router.replace(`/market/${publicId}`);
        return;
      }
      const categoryData: { categories: Category[] } = await categoryResponse.json();
      setCategories(categoryData.categories ?? []);
      setDetail(listing);
      setCategoryCode(listing.category.code);
      setTitle(listing.title);
      setProductCondition(listing.productCondition);
      setTransactionMethod(listing.transactionMethod);
      setPrice(String(listing.price));
      setNegotiable(listing.negotiable);
      setFree(listing.free);
      setContact(listing.contact);
      setImages(listing.images);
    })();
  }, [publicId, router]);

  const uploadImages = async (files: FileList | null) => {
    if (!files?.length) return;
    if (images.length + files.length > 10) {
      setError("사진은 최대 10장까지 등록할 수 있습니다.");
      return;
    }
    // 축소가 끝날 때까지 등록 버튼과 파일 칸을 막는다.
    setUploading(true);
    setError("");
    const selected = Array.from(files);
    const prepared = await prepareImagesForUpload(selected).catch(() => selected);
    if (prepared.some(isOversizedImage)) {
      setError(OVERSIZED_IMAGE_MESSAGE);
      setUploading(false);
      return;
    }
    try {
      for (const file of prepared) {
        if (file.size > 5 * 1024 * 1024) throw new Error("사진은 한 장에 5MB까지 올릴 수 있습니다.");
        const formData = new FormData();
        formData.append("file", file);
        const response = await csrfFetch(API_ENDPOINTS.images.upload, {
          method: "POST",
          body: formData,
        });
        if (!response.ok) {
          throw new Error(await readErrorMessage(response, "사진을 올리지 못했습니다. 잠시 후 다시 시도해 주세요."));
        }
        const uploaded: { imageUrl: string } = await response.json();
        setImages((current) => [...current, uploaded.imageUrl]);
      }
    } catch (uploadError) {
      setError(errorText(uploadError, "사진을 올리지 못했습니다. 잠시 후 다시 시도해 주세요."));
    } finally {
      setUploading(false);
    }
  };

  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!detail) return;
    const content = editorRef.current?.getInstance().getMarkdown()?.trim() ?? detail.content.trim();
    const numericPrice = free ? 0 : Number(price);
    if (!categoryCode || !title.trim() || !content || !contact.trim()) {
      setError("상품 분류, 제목, 본문, 연락처를 모두 입력해 주세요.");
      return;
    }
    if (!free && (!Number.isInteger(numericPrice) || numericPrice < 1 || numericPrice > 20_000_000)) {
      setError("가격은 1원 이상 2,000만원 이하로 입력해 주세요.");
      return;
    }
    setSubmitting(true);
    setError("");
    setLoginExpired(false);
    try {
      const response = await csrfFetch(API_ENDPOINTS.market.update(publicId), {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          version: detail.version,
          categoryCode,
          title: title.trim(),
          content,
          productCondition,
          transactionMethod,
          price: numericPrice,
          negotiable: free ? false : negotiable,
          free,
          contact: contact.trim(),
          imageUrls: images,
        }),
      });
      if (response.ok) {
        router.replace(`/market/${publicId}`);
        return;
      }
      // 판매글 등록과 같은 원칙이다. 로그인이 풀려도 고친 내용은 그대로 두고 새 창 로그인을 안내한다.
      if (response.status === 401) {
        setLoginExpired(true);
        return;
      }
      setError(await readErrorMessage(response, "판매글을 수정하지 못했습니다. 다른 곳에서 수정되었는지 확인해 주세요."));
    } catch {
      setError("판매글을 수정하지 못했습니다. 연결 상태를 확인하고 다시 시도해 주세요.");
    }
    setSubmitting(false);
  };

  return (
    <div className="community-page">
      <TopNav />
      <main className="community-container market-compose-page content-compose-page">
        <PageHeading title="판매글 수정" breadcrumb={<Link href="/market">중고장터</Link>} description="상품 정보와 거래 조건을 수정해 주세요." />
        {!detail ? <div className="market-state">{error || "판매글을 불러오는 중입니다."}</div> : <form className="market-compose-card" onSubmit={(event) => void submit(event)}>
          {(error || loginExpired) && <div className="compose-error" role="alert">{error || <LoginExpiredNotice returnUrl={`/market/${publicId}/edit`} action="수정" />}</div>}
          <div className="market-form-grid">
            <label><span>상품 분류 *</span><select value={categoryCode} onChange={(event) => setCategoryCode(event.target.value)}>{categories.map((category) => <option key={category.code} value={category.code}>{category.name}</option>)}</select></label>
            <label><span>상품 상태 *</span><select value={productCondition} onChange={(event) => setProductCondition(event.target.value)}>{PRODUCT_CONDITION_OPTIONS.map(([code, label]) => <option key={code} value={code}>{label}</option>)}</select></label>
          </div>
          <fieldset className="market-radio-field"><legend>거래 방식 *</legend>{TRANSACTION_METHOD_OPTIONS.map(([code, label]) => <label key={code}><input type="radio" name="transactionMethod" checked={transactionMethod === code} onChange={() => setTransactionMethod(code)} />{label}</label>)}</fieldset>
          <label className="market-form-field"><span>글 제목 *</span><input value={title} onChange={(event) => setTitle(event.target.value)} maxLength={200} /></label>
          <div className="market-price-row"><label><span>가격 *</span><div><input type="text" inputMode="numeric" pattern="[0-9]*" maxLength={8} value={free ? "" : price} onChange={(event) => setPrice(event.target.value.replace(/\D/g, ""))} disabled={free} /><b>원</b></div></label><label className="market-check"><input type="checkbox" checked={negotiable} onChange={(event) => { setNegotiable(event.target.checked); if (event.target.checked) setFree(false); }} />가격 협의 가능</label><label className="market-check"><input type="checkbox" checked={free} onChange={(event) => { setFree(event.target.checked); if (event.target.checked) setNegotiable(false); }} />무료 나눔</label></div>
          <label className="market-form-field"><span>연락처 * <small>전화번호나 카카오톡 ID 등 자유 입력, 최대 30자</small></span><input value={contact} onChange={(event) => setContact(event.target.value)} maxLength={30} placeholder="구매 희망자가 연락할 수단을 입력해 주세요." /></label>
          <section className="market-editor-field"><span>본문 *</span><div className="compose-editor"><ToastEditor ref={editorRef} initialValue={detail.content} height="440px" /></div></section>
          <section className="market-image-field">
            <div><span>사진 <small>선택, 최대 10장</small></span><b>{images.length}/10</b></div>
            <input type="file" accept="image/jpeg,image/png,image/webp" multiple disabled={uploading || images.length >= 10} onChange={(event) => { void uploadImages(event.target.files); event.target.value = ""; }} />
            {images.length > 0 && <div className="market-image-previews">{images.map((imageUrl, index) => <div key={`${imageUrl}-${index}`}><Image src={imageUrl} alt={`상품 사진 ${index + 1}`} width={120} height={90} unoptimized /><button type="button" onClick={() => setImages((current) => current.filter((_, itemIndex) => itemIndex !== index))} aria-label={`${index + 1}번 사진 제거`}><span data-nosnippet className="material-symbols-outlined" aria-hidden="true">close</span></button></div>)}</div>}
          </section>
          <div className="market-compose-actions"><Link href={`/market/${publicId}`}>취소</Link><button type="submit" disabled={submitting || uploading}>{submitting ? "수정 중" : "수정 완료"}</button></div>
        </form>}
      </main>
      <Footer />
    </div>
  );
}
