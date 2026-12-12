import current from "../../../shared/registration-policies/current.json";
import draftV1 from "../../../shared/registration-policies/draft-2026-11-01-v1.json";
import draftV2 from "../../../shared/registration-policies/draft-2026-11-07-v3.json";
import officialV1 from "../../../shared/registration-policies/2026-11-10-v1.json";
import officialV2 from "../../../shared/registration-policies/2026-11-10-v2.json";
import officialV3 from "../../../shared/registration-policies/2026-12-11-v3.json";
import officialV4 from "../../../shared/registration-policies/2026-12-20-v4.json";
import termsDraftV1 from "../../../shared/registration-policies/terms-draft-2026-11-07-v2.json";
import termsOfficialV1 from "../../../shared/registration-policies/terms-2026-11-10-v1.json";
import termsOfficialV2 from "../../../shared/registration-policies/terms-2026-12-20-v2.json";

// Keep previous snapshots in these registries when publishing the next version.
export const registrationPolicies: Record<string, typeof draftV2> = {
  [draftV1.version]: draftV1,
  [draftV2.version]: draftV2,
  [officialV1.version]: officialV1,
  [officialV2.version]: officialV2,
  [officialV3.version]: officialV3,
  [officialV4.version]: officialV4,
};
export const registrationPolicy = registrationPolicies[current.version];
// 시행 전에 공지 중인 다음 버전. 시행일에 current.json의 version을 이 값으로 바꾸고 upcomingVersion을 지운다.
const upcomingVersion = (current as { upcomingVersion?: string }).upcomingVersion;
export const upcomingPolicy = upcomingVersion ? registrationPolicies[upcomingVersion] : undefined;
export const registrationPolicyUrl = `/privacy/${registrationPolicy.version}`;

export const termsDocuments: Record<string, typeof termsDraftV1> = {
  [termsDraftV1.version]: termsDraftV1,
  [termsOfficialV1.version]: termsOfficialV1,
  [termsOfficialV2.version]: termsOfficialV2,
};
export const termsDocument = termsDocuments[current.termsVersion];
// 시행 전에 공지 중인 다음 약관. 시행일에 current.json의 termsVersion을 이 값으로 바꾸고 upcomingTermsVersion을 지운다.
const upcomingTermsVersion = (current as { upcomingTermsVersion?: string }).upcomingTermsVersion;
export const upcomingTerms = upcomingTermsVersion ? termsDocuments[upcomingTermsVersion] : undefined;
export const termsDocumentUrl = `/terms/${termsDocument.version}`;
