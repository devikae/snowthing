import current from "../../../shared/registration-policies/current.json";
import draftV1 from "../../../shared/registration-policies/draft-2026-11-01-v1.json";
import draftV2 from "../../../shared/registration-policies/draft-2026-11-07-v3.json";
import officialV1 from "../../../shared/registration-policies/2026-11-10-v1.json";
import officialV2 from "../../../shared/registration-policies/2026-11-10-v2.json";
import officialV3 from "../../../shared/registration-policies/2026-12-19-v3.json";
import termsDraftV1 from "../../../shared/registration-policies/terms-draft-2026-11-07-v2.json";
import termsOfficialV1 from "../../../shared/registration-policies/terms-2026-11-10-v1.json";

// Keep previous snapshots in these registries when publishing the next version.
export const registrationPolicies: Record<string, typeof draftV2> = {
  [draftV1.version]: draftV1,
  [draftV2.version]: draftV2,
  [officialV1.version]: officialV1,
  [officialV2.version]: officialV2,
  [officialV3.version]: officialV3,
};
export const registrationPolicy = registrationPolicies[current.version];
// 시행 전에 공지 중인 다음 버전. 시행일에 current.json의 version을 이 값으로 바꾸고 upcomingVersion을 지운다.
const upcomingVersion = (current as { upcomingVersion?: string }).upcomingVersion;
export const upcomingPolicy = upcomingVersion ? registrationPolicies[upcomingVersion] : undefined;
export const registrationPolicyUrl = `/privacy/${registrationPolicy.version}`;

export const termsDocuments: Record<string, typeof termsDraftV1> = {
  [termsDraftV1.version]: termsDraftV1,
  [termsOfficialV1.version]: termsOfficialV1,
};
export const termsDocument = termsDocuments[current.termsVersion];
export const termsDocumentUrl = `/terms/${termsDocument.version}`;
