# Fashion Commerce Backend - Frontend API Contract

Tài liệu này phản ánh các controller đang tồn tại trong source code. Seller có thể xử lý đơn và cập nhật
tracking thủ công; tích hợp trực tiếp với hãng vận chuyển và payment gateway chưa hoàn chỉnh.

## 1. Quy ước chung

- Base path: `/api/v1`
- Trừ các API được đánh dấu `Public`, tất cả request phải gửi `Authorization: Bearer <accessToken>`.
- Request JSON gửi `Content-Type: application/json`.
- UUID và thời gian được trả dưới dạng string; thời gian dùng ISO-8601 UTC.
- Các field `*Minor` là số nguyên tiền VND. Ví dụ `199000` tương ứng `199.000đ`.
- `imageKey`, `logoKey`, `bannerKey`, `documentKey` vẫn là giá trị lưu trong storage. Khi response có
  field `url`/`*Url`, frontend dùng field đó để hiển thị trực tiếp.
- Trong giai đoạn chưa tích hợp upload, frontend có thể gửi URL `http://` hoặc `https://` (ví dụ Cloudinary)
  vào `storageKey`; backend sẽ trả lại URL đó trong field `url`/`*Url` tương ứng.
- Các response `204 No Content` không có body.

### Error response

```ts
interface ApiError {
  timestamp: string;
  status: number;
  code: string;
  message: string;
  path: string;
  fieldErrors: Array<{ field: string; code: string; message: string }>;
}
```

Validation body/query/path sai thường trả `400 REQUEST_INVALID`, với `fieldErrors` chỉ rõ trường và quy tắc bị lỗi,
không chứa giá trị đã nhập. Lỗi JSON không đọc được trả thông báo an toàn và `fieldErrors: []`.
Không có hoặc access token không hợp lệ trả
`401 AUTH_UNAUTHORIZED`; không đủ quyền trả `403 ACCESS_DENIED`.

### Pagination

```ts
interface SliceResponse<T> {
  items: T[];
  limit: number;
  offset: number;
  hasMore: boolean;
}

interface CursorPageResponse<T> {
  items: T[];
  limit: number;
  nextCursor: string | null;
  hasMore: boolean;
}
```

Offset pagination mặc định `limit=20&offset=0`. Public product dùng opaque cursor; frontend chỉ truyền lại
`nextCursor`, không tự parse hoặc chỉnh sửa cursor.

## 2. Auth và current user

| Method | Endpoint | Access | Request | Response |
|---|---|---|---|---|
| POST | `/auth/register/otp` | Public | `RegistrationOtpRequest` | `202 OtpChallengeResponse` |
| POST | `/auth/register/verify` | Public | `VerifyRegistrationEmailRequest` | `200 RegistrationVerificationResponse` |
| POST | `/auth/register` | Public | `RegisterRequest` | `201 UserResponse` |
| POST | `/auth/password-reset/otp` | Public | `PasswordResetOtpRequest` | `202 OtpChallengeResponse` |
| POST | `/auth/password-reset/verify` | Public | `VerifyPasswordResetOtpRequest` | `200 PasswordResetVerificationResponse` |
| POST | `/auth/password-reset` | Public | `PasswordResetRequest` | `204` |
| POST | `/auth/login` | Public | `LoginRequest` | `200 TokenResponse` |
| POST | `/auth/refresh` | Public | `RefreshRequest` | `200 TokenResponse` |
| POST | `/auth/logout` | Bearer | `RefreshRequest` | `204` |
| GET | `/users/me` | Bearer | - | `200 UserResponse` |

```ts
interface RegistrationOtpRequest {
  email: string;
}

interface OtpChallengeResponse {
  expiresIn: number;           // seconds
  resendAfter: number;         // seconds
}

interface VerifyRegistrationEmailRequest {
  email: string;
  otp: string;                 // đúng 6 chữ số
}

interface RegistrationVerificationResponse {
  email: string;               // email đã được backend chuẩn hóa và xác minh
  registrationToken: string;   // proof tạm 43 ký tự, KHÔNG phải access token
  expiresIn: number;           // giây; mặc định 600
}

interface RegisterRequest {
  registrationToken: string;
  phone: string;               // bắt buộc; 0901234567, 84901234567 hoặc +84901234567
  password: string;
  displayName: string;
}

interface LoginRequest {
  identifier: string;          // email hoặc số điện thoại Việt Nam
  password: string;
}

interface PasswordResetOtpRequest {
  identifier: string;          // email hoặc số điện thoại Việt Nam
}

interface VerifyPasswordResetOtpRequest {
  identifier: string;
  otp: string;                  // đúng 6 chữ số
}

interface PasswordResetVerificationResponse {
  resetToken: string;           // proof dùng một lần, không phải access token
  expiresIn: number;           // giây; mặc định 600
}

interface PasswordResetRequest {
  resetToken: string;
  newPassword: string;
}

interface RefreshRequest { refreshToken: string }

interface TokenResponse {
  tokenType: string;            // "Bearer"
  accessToken: string;
  expiresIn: number;            // seconds
  refreshToken: string;
  refreshExpiresAt: string;
}

interface UserResponse {
  id: string;
  email: string;
  phone: string | null;        // null chỉ có thể gặp ở tài khoản cũ
  displayName: string;
  status: string;
  emailVerifiedAt: string | null;
  roles: string[];
}
```

Luồng đăng ký: nhập email → gọi `/auth/register/otp` → gửi email và mã tới `/auth/register/verify`
→ nhận proof tạm → nhập tên, số điện thoại, mật khẩu → gửi `RegisterRequest` tới `/auth/register`.
Hai bước đầu không tạo user/credential trong PostgreSQL. Challenge và proof chỉ được lưu tạm trong Redis,
có TTL; bỏ ngang sẽ không để lại tài khoản. Email của tài khoản được lấy từ proof phía server, không lấy từ
một field email có thể sửa trên frontend. Backend chuẩn hóa số Việt Nam về E.164 (`0901234567` → `+84901234567`).

OTP mặc định hết hạn sau 5 phút, chỉ dùng một lần, có cooldown và giới hạn thử. Proof mặc định có hạn 10 phút
(`REGISTRATION_TOKEN_TTL`), được khóa khi đăng ký và chỉ tiêu thụ sau khi transaction tạo tài khoản commit.
Sai dữ liệu/trùng số điện thoại/rollback không bắt verify lại nếu proof còn hạn. Frontend chỉ giữ proof trong
bộ nhớ modal, không lưu localStorage hay log; đổi email phải xác minh lại. `RegisterRequest` không nhận email hoặc OTP.
Mật khẩu cần ít nhất 12 Unicode code point, có chữ và số, tối đa 72 byte UTF-8; không trim mật khẩu.

Đăng nhập chấp nhận email hoặc số điện thoại trong field `identifier`. Số điện thoại có thể gửi ở dạng
`0901234567`, `84901234567` hoặc `+84901234567`.

Luồng quên mật khẩu: gọi `/auth/password-reset/otp` với email hoặc số điện thoại. Backend luôn trả cùng một
response để không làm lộ tài khoản có tồn tại hay không; nếu tài khoản hợp lệ, OTP được gửi tới email đã đăng ký.
Sau đó gọi `/auth/password-reset/verify` với cùng tài khoản và OTP. Backend xác thực và tiêu thụ OTP một lần,
trả `resetToken` có hạn 10 phút. Chỉ sau bước này mới gọi `/auth/password-reset` với `resetToken` và mật khẩu mới.
Token chỉ dùng một lần; reset thành công thu hồi toàn bộ refresh session cũ và trả `204`.

Lỗi riêng: `400 AUTH_OTP_INVALID_OR_EXPIRED`, `409 AUTH_PHONE_EXISTS`, `409 AUTH_EMAIL_EXISTS`,
`400 AUTH_REGISTRATION_TOKEN_INVALID_OR_EXPIRED`, `409 AUTH_REGISTRATION_IN_PROGRESS`,
`400 AUTH_PASSWORD_RESET_TOKEN_INVALID_OR_EXPIRED`,
`503 AUTH_OTP_TEMPORARILY_UNAVAILABLE`,
`429 AUTH_OTP_RESEND_TOO_SOON`, `429 AUTH_OTP_DAILY_LIMIT`, `503 AUTH_OTP_DELIVERY_FAILED`,
`503 AUTH_EMAIL_NOT_CONFIGURED`.

Logout thu hồi cả refresh-token session và access token hiện tại. Sau refresh thành công, frontend phải thay cả
access token và refresh token cũ bằng cặp token mới.

## 3. Buyer address

| Method | Endpoint | Request | Response |
|---|---|---|---|
| GET | `/users/me/addresses` | - | `200 AddressResponse[]` |
| POST | `/users/me/addresses` | `CreateAddressRequest` | `201 AddressResponse` |
| PUT | `/users/me/addresses/{addressId}` | `UpdateAddressRequest` | `200 AddressResponse` |
| DELETE | `/users/me/addresses/{addressId}` | - | `204` |

`PUT` yêu cầu gửi đầy đủ payload:

```ts
interface AddressRequest {
  recipientName: string;
  recipientPhone: string;
  addressLine1: string;
  addressLine2?: string | null;
  ward?: string | null;
  district?: string | null;
  province: string;
  provinceCode?: string | null;
  postalCode?: string | null;
  countryCode: string;          // 2 ký tự viết hoa, ví dụ VN
  defaultAddress: boolean;
}

type CreateAddressRequest = AddressRequest;
type UpdateAddressRequest = AddressRequest;

interface AddressResponse extends AddressRequest {
  id: string;
  createdAt: string;
  updatedAt: string;
}
```

Địa chỉ đầu tiên tự động thành mặc định. Lỗi riêng: `404 ADDRESS_NOT_FOUND`,
`404 CHECKOUT_ADDRESS_NOT_FOUND`, `409 ADDRESS_DEFAULT_CONFLICT`.

## 4. Notifications

| Method | Endpoint | Request | Response |
|---|---|---|---|
| GET | `/notifications?unreadOnly=false&limit=20&offset=0` | - | `200 SliceResponse<NotificationResponse>` |
| GET | `/notifications/unread-count` | - | `200 { unreadCount: number }` |
| PATCH | `/notifications/{notificationId}/read` | - | `200 NotificationResponse` |
| POST | `/notifications/read-all` | - | `204` |

```ts
interface NotificationResponse {
  id: string;
  type: string;
  title: string;
  body: string;
  payload: Record<string, unknown>;
  readAt: string | null;
  createdAt: string;
}
```

## 5. Seller onboarding

### Seller endpoints

| Method | Endpoint | Request | Response |
|---|---|---|---|
| POST | `/seller/onboarding` | `ShopProfileRequest` | `201 OnboardingResponse` |
| GET | `/seller/onboarding/me` | - | `200 OnboardingResponse` |
| GET | `/seller/onboarding/{onboardingId}` | - | `200 OnboardingResponse` |
| PUT | `/seller/onboarding/{onboardingId}/shop` | `ShopProfileRequest` | `200 OnboardingResponse` |
| PUT | `/seller/onboarding/{onboardingId}/pickup-address` | `PickupAddressRequest` | `200 PickupAddressResponse` |
| GET | `/seller/onboarding/{onboardingId}/shipping-providers` | - | `200 ShippingProviderResponse[]` |
| PUT | `/seller/onboarding/{onboardingId}/shipping` | `ShippingConfigurationRequest` | `200 ShippingProviderResponse[]` |
| PUT | `/seller/onboarding/{onboardingId}/tax` | `TaxProfileRequest` | `200 TaxProfileResponse` |
| PUT | `/seller/onboarding/{onboardingId}/identity` | `IdentityVerificationRequest` | `200 OnboardingResponse` |
| GET | `/seller/onboarding/{onboardingId}/policies` | - | `200 PolicyVersionResponse[]` |
| POST | `/seller/onboarding/{onboardingId}/policy-acceptances` | `PolicyAcceptanceRequest` | `200 OnboardingResponse` |
| POST | `/seller/onboarding/{onboardingId}/complete` | - | `200 OnboardingResponse` |
| GET | `/seller/applications?limit=20&offset=0` | - | `200 SliceResponse<ApplicationSummaryResponse>` |
| GET | `/seller/applications/{applicationId}` | - | `200 ApplicationResponse` |

```ts
interface ShopProfileRequest {
  name: string;
  email: string;
  phone: string;
  avatarKey?: string | null;
  description?: string | null;
  coverKey?: string | null;
}

interface PickupAddressRequest {
  contactName: string;
  contactPhone: string;
  provinceCode?: string | null;
  provinceName: string;
  wardCode?: string | null;
  wardName: string;
  addressDetail: string;
  defaultPickup: boolean;
}

interface ShippingConfigurationRequest {
  pickupAddressId: string;
  providers: Array<{ providerCode: string; enabled: boolean }>;
}

type BusinessType = "INDIVIDUAL" | "HOUSEHOLD_BUSINESS" | "ENTERPRISE";

interface TaxProfileRequest {
  businessType: BusinessType;
  legalName?: string | null;
  businessName?: string | null;
  legalRepresentativeName?: string | null;
  taxCode: string;
  businessRegistrationNumber?: string | null;
  issuedDate?: string | null;            // YYYY-MM-DD
  issuedBy?: string | null;
  registeredAddress: {
    provinceCode?: string | null;
    provinceName: string;
    wardCode?: string | null;
    wardName: string;
    addressDetail: string;
  };
  invoiceEmail: string;
  registrationDocumentKey?: string | null;
}

interface IdentityVerificationRequest {
  legalName: string;
  documentNumberLast4: string;           // đúng 4 chữ số
  frontDocumentKey: string;
  backDocumentKey: string;
  selfieDocumentKey: string;
}

interface PolicyAcceptanceRequest {
  policyVersion: string;
  accepted: true;
}
```

```ts
interface ShopProfileResponse {
  shopId: string; name: string; slug: string; email: string; phone: string;
  avatarKey: string | null; avatarUrl: string | null; description: string | null;
  coverKey: string | null; coverUrl: string | null; status: string;
}

interface PickupAddressResponse {
  id: string; contactName: string; contactPhone: string; provinceCode: string | null;
  provinceName: string; wardCode: string | null; wardName: string; addressDetail: string;
  defaultPickup: boolean; active: boolean;
}

interface ShippingProviderResponse {
  code: string; name: string; description: string | null; available: boolean;
  enabled: boolean; pickupAddressId: string | null;
}

interface TaxProfileResponse {
  businessType: BusinessType; legalName: string | null; businessName: string | null;
  legalRepresentativeName: string | null; taxCode: string; businessRegistrationNumber: string | null;
  issuedDate: string | null; issuedBy: string | null; registeredAddress: Record<string, unknown>;
  invoiceEmail: string; registrationDocumentKey: string | null; status: string;
  reviewedBy: string | null; reviewedAt: string | null; reviewNote: string | null;
}

interface IdentityVerificationResponse {
  documentType: string; legalName: string; documentNumberLast4: string;
  frontDocumentKey: string; backDocumentKey: string; selfieDocumentKey: string;
  status: string; reviewedBy: string | null; reviewedAt: string | null; reviewNote: string | null;
}

interface PolicyVersionResponse {
  version: string; title: string; required: boolean; effectiveAt: string; accepted: boolean;
}

interface OnboardingResponse {
  id: string; applicantUserId: string; status: string; shop: ShopProfileResponse;
  pickupAddresses: PickupAddressResponse[]; shippingProviders: ShippingProviderResponse[];
  taxProfile: TaxProfileResponse | null; identityVerification: IdentityVerificationResponse | null;
  acceptedPolicyVersions: string[]; submittedAt: string | null; reviewedBy: string | null;
  reviewedAt: string | null; reviewNote: string | null; completedAt: string | null;
  createdAt: string; updatedAt: string;
}

interface ApplicationResponse {
  id: string; applicantUserId: string; proposedShopName: string; contactEmail: string;
  contactPhone: string; legalName: string; legalIdentifierLast4: string | null;
  documentKey: string | null; status: string; reviewedBy: string | null;
  reviewedAt: string | null; reviewNote: string | null; createdAt: string; updatedAt: string;
}

interface ApplicationSummaryResponse {
  id: string; applicantUserId: string; proposedShopName: string; contactEmail: string;
  status: string; reviewedAt: string | null; createdAt: string; updatedAt: string;
}
```

### Admin seller endpoints

| Method | Endpoint | Request | Response |
|---|---|---|---|
| GET | `/admin/seller-applications?status=&limit=20&offset=0` | - | `200 SliceResponse<ApplicationSummaryResponse>` |
| GET | `/admin/seller-applications/{applicationId}` | - | `200 ApplicationResponse` |
| GET | `/admin/seller-onboardings/reviews?status=PENDING_REVIEW&limit=20&offset=0` | - | `200 SliceResponse<OnboardingSummaryResponse>` |
| GET | `/admin/seller-onboardings/{onboardingId}` | - | `200 OnboardingResponse` |
| POST | `/admin/seller-onboardings/{onboardingId}/decision` | `ReviewRequest` | `200 OnboardingResponse` |

```ts
interface ReviewRequest {
  decision: "APPROVED" | "REJECTED";
  note?: string | null;
}

interface OnboardingSummaryResponse {
  id: string; applicantUserId: string; applicantEmail: string; applicantDisplayName: string;
  shopId: string; shopName: string; shopSlug: string; status: string;
  taxStatus: string | null; identityStatus: string | null;
  submittedAt: string | null; updatedAt: string;
}
```

## 6. Shop, staff và ownership

Shop có hai role: `SHOP_OWNER` (toàn quyền) và `SHOP_STAFF` (vận hành sản phẩm, tồn kho, đơn hàng, voucher và hỗ trợ khách; không quản trị nhân sự, cài đặt, chuyển quyền sở hữu hay tài chính). API mời/cập nhật nhân viên chỉ chấp nhận `roles: ["SHOP_STAFF"]`.

### Shop endpoints

| Method | Endpoint | Request | Response |
|---|---|---|---|
| GET | `/shops/mine?limit=20&offset=0` | - | `200 SliceResponse<MyShopSummaryResponse>` |
| GET | `/shops/{shopId-or-slug}/public` | - | `200 PublicShopResponse` (Public) |
| GET | `/shops/{shopId}` | - | `200 ShopResponse` |
| PATCH | `/shops/{shopId}` | `UpdateShopRequest` | `200 ShopResponse` |
| DELETE | `/shops/{shopId}` | - | `204` |
| GET | `/shops/{shopId}/settings` | - | `200 SettingsResponse` |
| PUT | `/shops/{shopId}/settings` | `UpdateSettingsRequest` | `200 SettingsResponse` |
| GET | `/shops/{shopId}/members?limit=20&offset=0` | - | `200 SliceResponse<MemberResponse>` |
| GET | `/shops/{shopId}/assignable-roles` | - | `200 RoleResponse[]` |
| POST | `/shops/{shopId}/members/invitations` | `InviteMemberRequest` | `201 MemberResponse` |
| PUT | `/shops/{shopId}/members/{memberId}/roles` | `UpdateMemberRolesRequest` | `200 MemberResponse` |
| DELETE | `/shops/{shopId}/members/{memberId}` | - | `204` |
| DELETE | `/shops/{shopId}/members/me` | - | `204` |

```ts
interface UpdateShopRequest {
  name?: string;
  slug?: string;
  description?: string | null;
  logoKey?: string | null;
  bannerKey?: string | null;
  contactEmail?: string;
  contactPhone?: string;
  pickupAddress?: {
    contactName: string;
    contactPhone: string;
    addressLine1: string;
    addressLine2?: string | null;
    ward?: string | null;
    district?: string | null;
    province: string;
    provinceCode?: string | null;
    postalCode?: string | null;
    countryCode: string;
  };
}

interface UpdateSettingsRequest {
  handlingDays: number;
  returnWindowDays: number;
  defaultShippingFeeMinor: number;
  allowCod: boolean;
  autoAcceptOrders: boolean;
}

interface InviteMemberRequest { email: string; roles: string[] }
interface UpdateMemberRolesRequest { roles: string[] }
```

```ts
interface ShopResponse {
  id: string; ownerUserId: string; applicationId: string; name: string; slug: string;
  description: string | null; logoKey: string | null; logoUrl: string | null;
  bannerKey: string | null; bannerUrl: string | null;
  contactEmail: string; contactPhone: string; pickupAddress: Record<string, unknown>;
  status: string; activatedAt: string; suspendedAt: string | null; createdAt: string; updatedAt: string;
}

interface ShopSummaryResponse {
  id: string; ownerUserId: string; name: string; slug: string;
  logoKey: string | null; logoUrl: string | null;
  status: string; activatedAt: string | null; suspendedAt: string | null;
  createdAt: string; updatedAt: string;
}

interface MyShopSummaryResponse extends ShopSummaryResponse {
  myRoles: string[];
  myPermissions: string[];
}

interface PublicShopResponse {
  id: string; name: string; slug: string; description: string | null;
  logoKey: string | null; logoUrl: string | null;
  bannerKey: string | null; bannerUrl: string | null;
  joinedAt: string; productCount: number; saleProductCount: number; soldCount: number;
  reviewCount: number; averageRating: number;
}

interface SettingsResponse {
  shopId: string; handlingDays: number; returnWindowDays: number;
  defaultShippingFeeMinor: number; allowCod: boolean; autoAcceptOrders: boolean;
}

interface MemberResponse {
  memberId: string; userId: string; email: string; displayName: string; status: string;
  invitedBy: string | null; joinedAt: string | null; createdAt: string; roles: string[];
}

interface RoleResponse { code: string; name: string; description: string | null }

interface InvitationResponse {
  memberId: string; shopId: string; shopName: string; invitedBy: string | null;
  createdAt: string; roles: string[];
}

interface OwnershipTransferResponse {
  id: string; shopId: string; shopName: string; fromOwnerUserId: string; toUserId: string;
  keepPreviousOwnerAsStaff: boolean; status: string; expiresAt: string;
  decidedAt: string | null; createdAt: string;
}
```

### Invitations

| Method | Endpoint | Request | Response |
|---|---|---|---|
| GET | `/shop-invitations` | - | `200 InvitationResponse[]` |
| POST | `/shop-invitations/{memberId}/accept` | - | `200 MemberResponse` |
| POST | `/shop-invitations/{memberId}/decline` | - | `204` |

### Ownership transfers

| Method | Endpoint | Request | Response |
|---|---|---|---|
| POST | `/shops/{shopId}/ownership-transfers` | `TransferOwnershipRequest` | `201 OwnershipTransferResponse` |
| GET | `/shops/{shopId}/ownership-transfers` | - | `200 OwnershipTransferResponse[]` |
| GET | `/shop-ownership-transfers` | - | `200 OwnershipTransferResponse[]` |
| POST | `/shop-ownership-transfers/{transferId}/accept` | - | `200 ShopResponse` |
| POST | `/shop-ownership-transfers/{transferId}/reject` | - | `204` |
| DELETE | `/shop-ownership-transfers/{transferId}` | - | `204` |

```ts
interface TransferOwnershipRequest {
  newOwnerUserId: string;
  keepPreviousOwnerAsStaff: boolean;
}
```

### Admin shop moderation

| Method | Endpoint | Request | Response |
|---|---|---|---|
| GET | `/admin/shops?status=&limit=20&offset=0` | - | `200 SliceResponse<ShopSummaryResponse>` |
| GET | `/admin/shops/{shopId}` | - | `200 ShopResponse` |
| POST | `/admin/shops/{shopId}/moderation` | `ModerateShopRequest` | `200 ShopResponse` |

```ts
interface ModerateShopRequest {
  action: "SUSPEND" | "REACTIVATE" | "CLOSE";
  reason: string;
}
```

## 7. Public catalog và products

Các GET catalog/product trong mục này là `Public`.

| Method | Endpoint | Access | Response |
|---|---|---|---|
| GET | `/catalog/categories` | Public | `200 CategoryResponse[]` |
| GET | `/catalog/brands` | Public | `200 BrandResponse[]` |
| GET | `/products` | Public | `200 CursorPageResponse<PublicProductSummaryResponse>` |
| GET | `/products/{productId}` | Public | `200 PublicProductResponse` |
| POST | `/products/{productId}/reports` | Bearer | `201 ModerationCaseResponse` |

Public search query:

```text
GET /products
  ?q=shirt
  &shopId=<uuid>
  &categoryId=<uuid>
  &brandId=<uuid>
  &gender=UNISEX
  &minPriceMinor=100000
  &maxPriceMinor=500000
  &inStock=true
  &onSale=true
  &sort=PRICE_ASC
  &cursor=<opaque cursor>
  &limit=20
```

- `gender`: `MALE | FEMALE | UNISEX | KIDS`
- `sort`: `NEWEST | PRICE_ASC | PRICE_DESC | NAME_ASC`

```ts
interface CategoryResponse { id: string; parentId: string | null; name: string; slug: string; description: string | null }
interface BrandResponse {
  id: string; name: string; slug: string;
  logoKey: string | null; logoUrl: string | null;
}

interface ReportProductRequest {
  reason: "COUNTERFEIT" | "PROHIBITED" | "MISLEADING" | "COPYRIGHT" | "INAPPROPRIATE" | "OTHER";
  description?: string | null;
  evidenceKeys?: string[] | null;
}
```

```ts
interface OptionValueResponse {
  id: string; code: string; label: string; hexColor: string | null; sortOrder: number;
}

interface OptionResponse {
  id: string; type: string; displayName: string; sortOrder: number; values: OptionValueResponse[];
}

interface ImageResponse {
  id: string; variantId: string | null; storageKey: string; url: string | null; altText: string | null;
  sortOrder: number; primary: boolean;
}

interface PublicVariantResponse {
  id: string; sellerSku: string; selections: Record<string, string>;
  priceMinor: number; compareAtPriceMinor: number | null; availableQuantity: number;
}

interface PublicProductResponse {
  id: string; shopId: string; shopName: string; shopSlug: string;
  categoryId: string; brandId: string | null;
  name: string; slug: string; description: string; material: string | null;
  fitType: string | null; targetGender: string; careInstructions: string | null;
  sizeChart: Record<string, unknown> | null; publishedAt: string;
  options: OptionResponse[]; variants: PublicVariantResponse[]; images: ImageResponse[];
  soldCount: number;
}

interface PublicProductSummaryResponse {
  id: string; shopId: string; shopName: string; shopSlug: string;
  categoryId: string; brandId: string | null; name: string; slug: string; targetGender: string;
  primaryImageKey: string | null; primaryImageUrl: string | null;
  minPriceMinor: number; maxPriceMinor: number;
  compareAtPriceMinor: number | null; variantCount: number; availableQuantity: number;
  publishedAt: string; soldCount: number;
}
```

## 8. Seller product management

| Method | Endpoint | Request | Response |
|---|---|---|---|
| POST | `/shops/{shopId}/products` | `CreateProductRequest` | `201 ProductResponse` |
| GET | `/shops/{shopId}/products?limit=20&offset=0` | - | `200 SliceResponse<ShopProductSummaryResponse>` |
| GET | `/shops/{shopId}/products/{productId}` | - | `200 ProductResponse` |
| PATCH | `/shops/{shopId}/products/{productId}` | `UpdateProductRequest` | `200 ProductResponse` |
| POST | `/shops/{shopId}/products/{productId}/publish?expectedVersion=N` | - | `200 ProductResponse` |
| POST | `/shops/{shopId}/products/{productId}/unpublish?expectedVersion=N` | - | `200 ProductResponse` |
| POST | `/shops/{shopId}/products/{productId}/variants` | `CreateVariantRequest` | `201 ProductResponse` |
| PATCH | `/shops/{shopId}/products/{productId}/variants/{variantId}` | `UpdateVariantRequest` | `200 ProductResponse` |
| PUT | `/shops/{shopId}/products/{productId}/variants/{variantId}/price` | `UpdateVariantPriceRequest` | `200 ProductResponse` |
| PUT | `/shops/{shopId}/products/{productId}/variants/{variantId}/status` | `UpdateVariantStatusRequest` | `200 ProductResponse` |
| POST | `/shops/{shopId}/products/{productId}/images` | `AddImageRequest` | `201 ProductResponse` |
| DELETE | `/shops/{shopId}/products/{productId}/images/{imageId}?expectedVersion=N` | - | `200 ProductResponse` |
| PUT | `/shops/{shopId}/products/{productId}/images/order` | `ReorderImagesRequest` | `200 ProductResponse` |
| PUT | `/shops/{shopId}/products/{productId}/images/{imageId}/primary` | `SetPrimaryImageRequest` | `200 ProductResponse` |
| PUT | `/shops/{shopId}/products/variants/{variantId}/inventory` | `InventoryRequest` | `200 ProductResponse` |

Product create payload:

Hiện tại chưa có upload API. Có thể dùng URL ảnh có sẵn bằng cách gửi URL đó trong `storageKey`, ví dụ
`"storageKey": "https://res.cloudinary.com/demo/image/upload/sample.jpg"`.

```ts
interface CreateProductRequest {
  categoryId: string;
  brandId?: string | null;
  sellerProductCode?: string | null;
  name: string;
  description: string;
  material?: string | null;
  fitType?: string | null;
  targetGender: "MALE" | "FEMALE" | "UNISEX" | "KIDS";
  careInstructions?: string | null;
  sizeChart?: Record<string, unknown> | null;
  options: Array<{
    type: "SIZE" | "COLOR";
    displayName: string;
    sortOrder: number;
    values: Array<{ code: string; label: string; hexColor?: string | null; sortOrder: number }>;
  }>;
  variants: VariantCreateInput[];
  images: Array<{
    storageKey: string;
    altText?: string | null;
    sortOrder: number;
    primary: boolean;
    variantSellerSku?: string | null;
  }>;
}

interface VariantCreateInput {
  sellerSku: string;
  barcode?: string | null;
  selections: Record<string, string>;
  priceMinor: number;
  compareAtPriceMinor?: number | null;
  weightGrams: number;
  lengthMm?: number | null;
  widthMm?: number | null;
  heightMm?: number | null;
  initialStock: number;
  reorderPoint: number;
}
```

Mutation payloads:

```ts
interface UpdateProductRequest {
  expectedVersion: number;
  categoryId?: string;
  brandId?: string | null;
  sellerProductCode?: string | null;
  name?: string;
  description?: string;
  material?: string | null;
  fitType?: string | null;
  targetGender?: "MALE" | "FEMALE" | "UNISEX" | "KIDS";
  careInstructions?: string | null;
  sizeChart?: Record<string, unknown> | null;
}

interface CreateVariantRequest extends VariantCreateInput { expectedVersion: number }

interface UpdateVariantRequest {
  expectedVersion: number;
  sellerSku?: string;
  barcode?: string | null;
  weightGrams?: number;
  lengthMm?: number;
  widthMm?: number;
  heightMm?: number;
}

interface UpdateVariantPriceRequest {
  expectedVersion: number;
  priceMinor: number;
  compareAtPriceMinor?: number | null;
}

interface UpdateVariantStatusRequest {
  expectedVersion: number;
  status: "ACTIVE" | "INACTIVE";
}

interface AddImageRequest {
  expectedVersion: number;
  storageKey: string;
  altText?: string | null;
  sortOrder: number;
  primary: boolean;
  variantId?: string | null;
}

interface ReorderImagesRequest {
  expectedVersion: number;
  items: Array<{ imageId: string; sortOrder: number }>;
}

interface SetPrimaryImageRequest { expectedVersion: number }

interface InventoryRequest {
  quantityOnHand: number;
  reorderPoint: number;
  note?: string | null;
}
```

Mọi mutation metadata/SKU/image/publish phải dùng `ProductResponse.version` mới nhất. Version cũ trả
`409 PRODUCT_VERSION_CONFLICT`. Inventory có lock/version riêng nên `InventoryRequest` không cần product version.

Size/colour values use `POST /shops/{shopId}/products/{productId}/options/{SIZE|COLOR}/values`
with `{ expectedVersion, code?, label, hexColor? }`. If the group does not exist, its first value is
assigned to every existing SKU in the same transaction, preserving SKU IDs, prices, stock and old order
snapshots. Later values only extend the choices; create SKUs for their combinations through the variant API.
Rename with `PATCH .../values/{valueId}`; passing the current `code` keeps SKU selections and image links stable.
Delete unused values with `DELETE .../values/{valueId}?expectedVersion=N`. Used values and the final value
of a persisted group cannot be deleted. Create/edit forms share size tags, the colour palette and custom colours.

```ts
interface VariantResponse {
  id: string; sellerSku: string; barcode: string | null; selections: Record<string, string>;
  priceMinor: number; compareAtPriceMinor: number | null; weightGrams: number;
  lengthMm: number | null; widthMm: number | null; heightMm: number | null; status: string;
  quantityOnHand: number; quantityReserved: number; availableQuantity: number; reorderPoint: number;
}

interface ProductResponse {
  id: string; shopId: string; categoryId: string; brandId: string | null;
  sellerProductCode: string | null; name: string; slug: string; description: string;
  material: string | null; fitType: string | null; targetGender: string;
  careInstructions: string | null; sizeChart: Record<string, unknown> | null;
  version: number; status: string; publishedAt: string | null;
  options: OptionResponse[]; variants: VariantResponse[]; images: ImageResponse[];
  createdAt: string; updatedAt: string;
}

interface ShopProductSummaryResponse {
  id: string; shopId: string; sellerProductCode: string | null; name: string; slug: string;
  status: string; version: number; primaryImageKey: string | null; primaryImageUrl: string | null;
  minPriceMinor: number | null; maxPriceMinor: number | null;
  variantCount: number; activeVariantCount: number;
  quantityOnHand: number; quantityReserved: number;
  publishedAt: string | null; updatedAt: string;
}
```

## 9. Product moderation

| Method | Endpoint | Request | Response |
|---|---|---|---|
| GET | `/admin/product-moderation/cases?status=OPEN&limit=20&offset=0` | - | `200 SliceResponse<ModerationCaseSummaryResponse>` |
| GET | `/admin/product-moderation/cases/{caseId}` | - | `200 ModerationCaseResponse` |
| POST | `/admin/product-moderation/products/{productId}/decision` | `ModerateProductRequest` | `200 ProductResponse` |

```ts
interface ModerateProductRequest {
  caseId?: string | null;
  action: "WARN" | "HIDE" | "REMOVE" | "RESTORE" | "DISMISS";
  reason: string;
}

interface ModerationCaseResponse {
  id: string; productId: string; productName: string; shopId: string; reporterUserId: string;
  reasonCode: string; description: string | null; evidenceKeys: string[]; status: string;
  assignedTo: string | null; resolutionAction: string | null; resolutionNote: string | null;
  resolvedAt: string | null; createdAt: string; updatedAt: string;
}

interface ModerationCaseSummaryResponse {
  id: string; productId: string; productName: string; shopId: string; reporterUserId: string;
  reasonCode: string; status: string; assignedTo: string | null; createdAt: string; updatedAt: string;
}
```

## 10. Cart

| Method | Endpoint | Request | Response |
|---|---|---|---|
| GET | `/cart` | - | `200 CartResponse` |
| POST | `/cart/items` | `AddCartItemRequest` | `201 CartResponse` |
| PUT | `/cart/items/{itemId}` | `UpdateCartItemRequest` | `200 CartResponse` |
| DELETE | `/cart/items/{itemId}?expectedVersion=N` | - | `200 CartResponse` |
| PUT | `/cart/selection` | `UpdateCartSelectionRequest` | `200 CartResponse` |

```ts
interface AddCartItemRequest {
  expectedVersion: number;
  variantId: string;
  quantity: number;             // 1..99
}

interface UpdateCartItemRequest {
  expectedVersion: number;
  quantity: number;             // 1..99
  selected: boolean;
}

interface UpdateCartSelectionRequest {
  expectedVersion: number;
  itemIds: string[];
  selected: boolean;
}

type CartAvailability = "AVAILABLE" | "OUT_OF_STOCK" | "INSUFFICIENT_STOCK" | "UNAVAILABLE";

interface CartItemResponse {
  id: string;
  variantId: string;
  productId: string;
  productName: string;
  productSlug: string;
  sellerSku: string;
  options: Record<string, string>;
  imageKey: string | null;
  imageUrl: string | null;
  unitPriceMinor: number;
  compareAtPriceMinor: number | null;
  quantity: number;
  selected: boolean;
  availableQuantity: number;
  availability: CartAvailability;
}

interface CartResponse {
  id: string;
  version: number;
  distinctItemCount: number;
  totalQuantity: number;
  selectedItemCount: number;
  selectedItemsSubtotalMinor: number;
  shops: Array<{
    shopId: string;
    shopName: string;
    shopSlug: string;
    defaultShippingFeeMinor: number;
    items: CartItemResponse[];
  }>;
  updatedAt: string;
}
```

Frontend phải lưu `CartResponse.version` sau mỗi response và dùng nó làm `expectedVersion` tiếp theo. Version cũ
trả `409 CART_VERSION_CONFLICT`; khi gặp lỗi này gọi lại `GET /cart`.

## 11. Checkout preview

| Method | Endpoint | Request | Response |
|---|---|---|---|
| POST | `/checkout/preview` | `CheckoutPreviewRequest` | `200 CheckoutPreviewResponse` |
| GET | `/checkout/{snapshotId}/payment-methods` | - | `200 PaymentMethodResponse[]` |

```ts
interface CheckoutPreviewRequest {
  expectedCartVersion: number;
  addressId: string;
  expectedUnitPrices?: Record<string, number>; // key là variantId
  voucherCodes?: string[];                     // tối đa một voucher cho mỗi shop
}

type CheckoutIssueCode =
  | "PRODUCT_UNAVAILABLE"
  | "OUT_OF_STOCK"
  | "INSUFFICIENT_STOCK"
  | "PRICE_CHANGED";

interface CheckoutPreviewResponse {
  snapshotId: string | null;
  readyForOrder: boolean;
  cartVersion: number;
  currency: "VND";
  recipient: {
    recipientName: string;
    recipientPhone: string;
    addressLine1: string;
    addressLine2: string | null;
    ward: string | null;
    district: string | null;
    province: string;
    provinceCode: string | null;
    postalCode: string | null;
    countryCode: string;
  };
  shops: Array<{
    shopId: string;
    shopName: string;
    shopSlug: string;
    itemsSubtotalMinor: number;
    shippingFeeMinor: number;
    discountMinor: number;
    totalMinor: number;
    items: Array<{
      cartItemId: string;
      variantId: string;
      productId: string;
      productName: string;
      sellerSku: string;
      options: Record<string, string>;
      imageKey: string | null;
      imageUrl: string | null;
      unitPriceMinor: number;
      quantity: number;
      lineSubtotalMinor: number;
    }>;
  }>;
  itemsSubtotalMinor: number;
  shippingFeeMinor: number;
  discountTotalMinor: number;
  grandTotalMinor: number;
  appliedVouchers: Array<{
    voucherId: string;
    shopId: string;
    code: string;
    name: string;
    appliesTo: "ORDER" | "SHIPPING";
    discountMinor: number;
  }>;
  issues: Array<{
    cartItemId: string;
    variantId: string;
    code: CheckoutIssueCode;
    message: string;
    expectedUnitPriceMinor: number | null;
    currentUnitPriceMinor: number;
    requestedQuantity: number;
    availableQuantity: number;
  }>;
  expiresAt: string | null;
}
```

Chỉ chuyển sang bước đặt hàng khi `readyForOrder === true` và `snapshotId !== null`. Nếu giá hoặc tồn kho thay đổi,
API vẫn trả `200` nhưng `readyForOrder=false`, `snapshotId=null` và có `issues`. Snapshot hợp lệ trong 15 phút.

Lỗi riêng: `404 CHECKOUT_ADDRESS_NOT_FOUND`, `409 CART_VERSION_CONFLICT`,
`409 CHECKOUT_SNAPSHOT_CONFLICT`, `422 CHECKOUT_CART_EMPTY`.

## 12. Orders và payments

| Method | Endpoint | Request | Response |
|---|---|---|---|
| POST | `/orders` | `PlaceOrderRequest` | `201 OrderResponse` |
| GET | `/orders?limit=20&offset=0` | - | `200 SliceResponse<OrderSummaryResponse>` |
| GET | `/orders/{orderId}` | - | `200 OrderResponse` |
| POST | `/orders/{orderId}/cancel` | `CancelOrderRequest` hoặc body rỗng | `200 OrderResponse` |
| POST | `/orders/{orderId}/shop-orders/{shopOrderId}/confirm-received` | Body rỗng | `200 OrderResponse` |
| GET | `/payments/{paymentId}` | - | `200 PaymentResponse` |

`POST /orders` bắt buộc gửi header `Idempotency-Key`. Key dài 8–128 ký tự và chỉ gồm chữ, số,
`.`, `_`, `:`, `-`. Retry cùng key và cùng request trả lại đúng order đã tạo; dùng lại key cho request khác trả
`409 IDEMPOTENCY_KEY_REUSED`.

```ts
type PaymentMethod = "COD" | "MOMO" | "ZALOPAY" | "VNPAY";

interface PlaceOrderRequest {
  checkoutSnapshotId: string;
  paymentMethod: PaymentMethod;
  buyerNote?: string | null;
  returnUrl?: string | null;
}

interface CancelOrderRequest {
  reason?: string | null;
}

interface PaymentMethodResponse {
  code: PaymentMethod;
  displayName: string;
  provider: string;
  configured: boolean;
  available: boolean;
  status: "AVAILABLE" | "NOT_CONFIGURED" | "NOT_IMPLEMENTED" |
          "TEMPORARILY_UNAVAILABLE" | "AMOUNT_NOT_SUPPORTED";
  unavailableReason: string | null;
}
```

Frontend chỉ cho người dùng chọn phương thức có `available=true`. Hiện `COD` thực thi hoàn chỉnh. MoMo,
ZaloPay và VNPay có strategy/configuration riêng nhưng luôn báo `NOT_CONFIGURED` hoặc `NOT_IMPLEMENTED` cho tới
khi provider client và xác minh callback được phát triển; backend không tạo đơn với phương thức chưa dùng được.

Khi đặt COD thành công, backend khóa tồn kho theo thứ tự SKU, kiểm tra lại giá/trạng thái/tồn, trừ tồn thực tế,
tạo movement `SALE`, payment intent `AWAITING_COLLECTION`, consume checkout snapshot và xóa các dòng đã mua khỏi
cart trong cùng transaction. Hủy đơn trước khi shop xử lý sẽ hoàn tồn và tạo movement `RETURN_IN`.

Buyer chỉ hủy được khi đơn tổng ở `PENDING_PAYMENT`/`CONFIRMED` và mọi đơn shop đều còn ở `PENDING_PAYMENT`,
`PENDING_CONFIRMATION` hoặc `CANCELLED` (chưa shop nào nhận đơn); ngoài ra trả `409 ORDER_NOT_CANCELLABLE`.
`OrderResponse` và `OrderSummaryResponse` có trường `cancellable: boolean` tính theo đúng luật này; frontend dùng
trường này để hiện nút hủy, không tự suy từ `status`.

Mỗi phần tử `OrderResponse.shops[]` còn có:

```ts
receiptConfirmable: boolean;
activeReturn: { id: string; status: "REQUESTED" | "APPROVED" | "RETURNING" | "RECEIVED" } | null;
```

Frontend chỉ hiện **Đã nhận được hàng** khi `receiptConfirmable === true`. BE tính cờ này theo cùng luật
với API xác nhận: đã giao, người mua chưa xác nhận, không có yêu cầu trả hàng đang mở hoặc tranh chấp
vận chuyển đang mở. Yêu cầu vừa gửi ở `REQUESTED` đã chặn xác nhận, không đợi shop duyệt.
Khi có `activeReturn`, trang đơn hàng hiện trạng thái xử lý và link `/account/returns/{activeReturn.id}`.
Yêu cầu bị từ chối hoặc khách hủy không còn là yêu cầu mở; BE đánh giá lại quyền xác nhận theo trạng thái đơn.
API vẫn kiểm tra lại sau khi khóa đơn; nếu một yêu cầu trả hàng xuất hiện từ tab khác thì trả
`409 RETURN_IN_PROGRESS`, giữ nguyên đơn và yêu cầu trả hàng. Frontend làm mới đơn khi quay lại tab và trước
khi gửi xác nhận. Các trường này được tính khi đọc dữ liệu, không cần migration mới.

## 13. Seller order fulfillment

| Method | Endpoint | Request | Response |
|---|---|---|---|
| GET | `/shops/{shopId}/orders?status=&limit=20&offset=0` | - | `200 SliceResponse<ShopOrderSummaryResponse>` |
| GET | `/shops/{shopId}/orders/{shopOrderId}` | - | `200 ShopOrderDetailResponse` |
| POST | `/shops/{shopId}/orders/{shopOrderId}/confirm` | `ConfirmShopOrderRequest` hoặc body rỗng | `200 ShopOrderDetailResponse` |
| POST | `/shops/{shopId}/orders/{shopOrderId}/ready-to-ship` | - | `200 ShopOrderDetailResponse` |
| POST | `/shops/{shopId}/orders/{shopOrderId}/cancel` | `CancelShopOrderRequest` | `200 ShopOrderDetailResponse` |
| POST | `/shops/{shopId}/orders/{shopOrderId}/dispatch` | `DispatchShopOrderRequest` | `200 ShopOrderDetailResponse` |
| POST | `/shops/{shopId}/orders/{shopOrderId}/shipment-status` | `UpdateShipmentStatusRequest` | `200 ShopOrderDetailResponse` |

```ts
interface ConfirmShopOrderRequest {
  sellerNote?: string | null;             // tối đa 500 ký tự
}

interface CancelShopOrderRequest {
  reason: string;                         // bắt buộc, tối đa 500 ký tự
}

interface DispatchShopOrderRequest {
  carrierCode: string;                    // GHN, GHTK, VIETTEL_POST hoặc provider đã cấu hình
  serviceCode?: string | null;
  trackingNumber?: string | null;
  estimatedDeliveryAt?: string | null;    // ISO-8601, phải ở tương lai
}

type ShipmentStatus =
  | "PICKED_UP"
  | "IN_TRANSIT"
  | "OUT_FOR_DELIVERY"
  | "DELIVERED"
  | "DELIVERY_FAILED"
  | "RETURNING"
  | "RETURNED";

interface UpdateShipmentStatusRequest {
  status: ShipmentStatus;
  location?: string | null;
  description?: string | null;
  occurredAt?: string | null;             // mặc định là thời điểm backend nhận request
}

interface ShopOrderSummaryResponse {
  id: string;
  orderId: string;
  orderNumber: string;
  shopOrderNumber: string;
  status: string;
  paymentMethod: PaymentMethod;
  currency: "VND";
  totalMinor: number;
  itemCount: number;
  placedAt: string;
  updatedAt: string;
}

interface ShipmentResponse {
  id: string;
  carrierCode: string;
  serviceCode: string | null;
  trackingNumber: string | null;
  origin: Record<string, unknown>;
  destination: RecipientSnapshot;
  shippingFeeMinor: number;
  status: ShipmentStatus;
  shippedAt: string | null;
  estimatedDeliveryAt: string | null;
  deliveredAt: string | null;
  createdAt: string;
  updatedAt: string;
  events: Array<{
    id: string;
    status: string;
    location: string | null;
    description: string | null;
    occurredAt: string;
    createdAt: string;
  }>;
}
```

`ShopOrderDetailResponse` chứa các field summary cùng `shopId`, `buyerId`, `recipient`, các tổng tiền,
`buyerNote`, `sellerNote`, các mốc thời gian, `items: OrderItemResponse[]` và `shipment: ShipmentResponse | null`.

Luồng đơn shop bình thường là `PENDING_CONFIRMATION -> PROCESSING -> READY_TO_SHIP -> SHIPPED -> COMPLETED`.
Seller chỉ được hủy ở ba trạng thái đầu, và không hủy được khi đơn đã có vận đơn được hãng xác nhận
(`requestState=CONFIRMED`, vận đơn chưa `CANCELLED`) — cả hai trường hợp trả `409 SHOP_ORDER_NOT_CANCELLABLE`; backend hoàn tồn kho và đồng bộ lại tổng tiền/payment intent của đơn tổng.
`dispatch` chỉ chấp nhận provider đã được shop bật và có pickup address active. Đây là bàn giao thủ công, không gọi
API hãng vận chuyển.

Luồng tracking hợp lệ: `PICKED_UP -> IN_TRANSIT -> OUT_FOR_DELIVERY -> DELIVERED`; có thể chuyển sang
`DELIVERY_FAILED`, thử lại `IN_TRANSIT`, hoặc `RETURNING -> RETURNED`. `DELIVERED` tự hoàn tất đơn shop.
Mỗi thay đổi ghi status history, đồng bộ trạng thái đơn tổng và tạo notification cho buyer trong cùng transaction.

Quyền cần có: đọc dùng `shop.orders.read`, xác nhận/đóng gói/hủy dùng `shop.orders.process`, dispatch/tracking dùng
`shop.shipping.update`. Lỗi chính: `404 SHOP_ORDER_NOT_FOUND`, `409 SHOP_ORDER_NOT_CONFIRMABLE`,
`409 SHOP_ORDER_NOT_CANCELLABLE`, `409 SHOP_ORDER_NOT_DISPATCHABLE`, `409 SHIPMENT_TRANSITION_INVALID`,
`422 SHIPPING_PROVIDER_NOT_CONFIGURED`.

## 14. COD collection and reconciliation

COD được theo dõi theo từng `shop_order`, không theo một cờ chung cho toàn checkout nhiều shop.

| Method | Endpoint | Request | Response |
|---|---|---|---|
| GET | `/shops/{shopId}/cod-payments?status=&limit=20&offset=0` | - | `200 SliceResponse<CodCollectionSummaryResponse>` |
| GET | `/shops/{shopId}/cod-payments/{collectionId}` | - | `200 CodCollectionResponse` |
| POST | `/shops/{shopId}/cod-payments/{collectionId}/collect` | `ConfirmCodCollectionRequest` | `200 CodCollectionResponse` |
| POST | `/shops/{shopId}/cod-payments/{collectionId}/fail` | `FailCodCollectionRequest` | `200 CodCollectionResponse` |
| POST | `/shops/{shopId}/cod-payments/{collectionId}/reconcile` | `ReconcileCodCollectionRequest` | `200 CodCollectionResponse` |

```ts
type CodCollectionStatus =
  | "AWAITING_COLLECTION"
  | "COLLECTION_FAILED"
  | "COLLECTED"
  | "RECONCILED"
  | "CANCELLED";

interface ConfirmCodCollectionRequest {
  amountCollectedMinor: number;
  collectionReference: string;            // mã thu hộ/biên nhận, tối đa 160 ký tự
  collectedAt?: string | null;
  note?: string | null;
}

interface FailCodCollectionRequest {
  reason: string;
  occurredAt?: string | null;
}

interface ReconcileCodCollectionRequest {
  reconciliationReference: string;        // mã phiên đối soát/chuyển tiền
  reconciledAt?: string | null;
  note?: string | null;
}
```

`CodCollectionResponse` trả `id`, `paymentId`, order/shop-order id và number, `status`, số tiền dự kiến/đã thu,
payment status cấp order, collection/reconciliation reference, người và thời điểm thao tác, `version` và danh sách
`events`. Summary bỏ danh sách event và các field ghi chú chi tiết.

Luồng chuẩn: `AWAITING_COLLECTION -> COLLECTED -> RECONCILED`. Nếu thu thất bại:
`AWAITING_COLLECTION -> COLLECTION_FAILED -> COLLECTED`; bước retry chỉ được xác nhận sau khi shop order đã giao
thành công. Số tiền thu phải bằng chính xác `expectedAmountMinor`. Cùng amount/reference hoặc reconciliation
reference có thể retry idempotent; dữ liệu khác trả conflict.

Payment intent cấp order chỉ chuyển `PAID` khi mọi COD collection chưa hủy đều là `COLLECTED`/`RECONCILED`;
nếu tất cả đều thất bại thì chuyển `FAILED`. Hủy đơn trước dispatch tự chuyển collection sang `CANCELLED`.
Mọi cập nhật khóa row, kiểm tra version và ghi immutable event. Endpoint cần quyền `shop.cod.manage`, được cấp cho
`SHOP_OWNER`, `SHOP_MANAGER`, `SHOP_ORDERS` và `SHOP_FINANCE`.

Lỗi chính: `404 COD_COLLECTION_NOT_FOUND`, `409 COD_ORDER_NOT_DELIVERED`,
`409 COD_COLLECTION_NOT_COLLECTABLE`, `409 COD_COLLECTION_NOT_RECONCILABLE`,
`422 COD_AMOUNT_MISMATCH`.

## 15. Product reviews

| Method | Endpoint | Request | Response |
|---|---|---|---|
| GET | `/products/{productId}/reviews?rating=&limit=20&offset=0` | - | `200 ProductReviewsResponse` (Public) |
| GET | `/shops/{shopId}/reviews?rating=&limit=20&offset=0` | - | `200 ShopReviewsResponse` (Public) |
| POST | `/order-items/{orderItemId}/review` | `ReviewRequest` | `201 ReviewResponse` |
| PUT | `/reviews/{reviewId}` | `ReviewRequest` | `200 ReviewResponse` |
| PUT | `/shops/{shopId}/reviews/{reviewId}/reply` | `SellerReplyRequest` | `200 ReviewResponse` |

```ts
interface ReviewRequest {
  rating: 1 | 2 | 3 | 4 | 5;
  title?: string | null;                  // tối đa 180 ký tự
  body?: string | null;                   // tối đa 5000 ký tự
  mediaKeys?: string[] | null;            // tối đa 8 key
}

interface SellerReplyRequest {
  reply: string;                          // bắt buộc, tối đa 5000 ký tự
}

interface ReviewResponse {
  status: "PUBLISHED" | "HIDDEN";
  productName: string;
  productImageUrl: string | null;
  id: string;
  orderItemId: string;
  productId: string;
  shopId: string;
  rating: number;
  title: string | null;
  body: string | null;
  mediaKeys: string[];
  buyerDisplayName: string;
  sellerReply: string | null;
  sellerRepliedAt: string | null;
  createdAt: string;
  updatedAt: string;
}

interface ProductReviewsResponse {
  summary: { count: number; averageRating: number; breakdown: Record<number, number> };
  items: ReviewResponse[];
  limit: number;
  offset: number;
  hasMore: boolean;
}

interface ShopReviewsResponse {
  shopId: string;
  summary: { count: number; averageRating: number; breakdown: Record<number, number> };
  items: ReviewResponse[];
  rating: 1 | 2 | 3 | 4 | 5 | null;
  limit: number;
  offset: number;
  hasMore: boolean;
}
```

Buyer chỉ được tạo review khi `orderItemId` thuộc tài khoản hiện tại, đơn shop đã `DELIVERED`/`COMPLETED` và
dòng hàng chưa từng được review. Mỗi `orderItemId` chỉ có một review xác thực. Buyer có thể cập nhật review
`PUBLISHED` của mình; shop cần quyền `shop.reviews.reply` để phản hồi và backend gửi notification cho buyer.

Lỗi chính: `404 REVIEW_NOT_FOUND`, `409 REVIEW_NOT_EDITABLE`, `409 REVIEW_NOT_REPLYABLE`,
`422 REVIEW_NOT_ELIGIBLE`.

## 16. Wishlist

| Method | Endpoint | Request | Response |
|---|---|---|---|
| GET | `/wishlist?limit=20&offset=0` | - | `200 SliceResponse<WishlistItemResponse>` |
| PUT | `/wishlist/items/{productId}` | - | `200 WishlistItemResponse` |
| DELETE | `/wishlist/items/{productId}` | - | `204` |

```ts
interface WishlistItemResponse {
  productId: string;
  shopId: string;
  productName: string;
  productSlug: string;
  primaryImageKey: string | null;
  primaryImageUrl: string | null;
  minPriceMinor: number | null;
  maxPriceMinor: number | null;
  available: boolean;
  addedAt: string;
}
```

`PUT` và `DELETE` đều idempotent: gửi lại cùng request không tạo bản ghi trùng và không trả lỗi khi item đã bị xóa.
Chỉ sản phẩm đang công khai mới được thêm; sản phẩm bị ẩn sau đó vẫn xuất hiện trong danh sách với
`available=false` để frontend hiển thị trạng thái không còn bán và cho phép người dùng xóa. Tất cả endpoint cần
quyền `wishlist.manage_own`. Lỗi riêng khi thêm sản phẩm không công khai: `404 WISHLIST_PRODUCT_NOT_FOUND`.

## 17. Return and manual COD refund

Buyer endpoints:

| Method | Endpoint | Request | Response |
|---|---|---|---|
| POST | `/returns` | `CreateReturnRequest` | `201 ReturnResponse` |
| GET | `/returns?limit=20&offset=0` | - | `200 SliceResponse<ReturnSummaryResponse>` |
| GET | `/returns/{returnId}` | - | `200 ReturnResponse` |
| POST | `/returns/{returnId}/cancel` | - | `200 ReturnResponse` |
| POST | `/returns/{returnId}/dispatch` | `DispatchReturnRequest` | `200 ReturnResponse` |

Shop endpoints:

| Method | Endpoint | Request | Response |
|---|---|---|---|
| GET | `/shops/{shopId}/returns?limit=20&offset=0` | - | `200 SliceResponse<ReturnSummaryResponse>` |
| GET | `/shops/{shopId}/returns/{returnId}` | - | `200 ReturnResponse` |
| POST | `/shops/{shopId}/returns/{returnId}/decision` | `DecideReturnRequest` | `200 ReturnResponse` |
| POST | `/shops/{shopId}/returns/{returnId}/receive` | `ReceiveReturnRequest` hoặc body rỗng | `200 ReturnResponse` |
| POST | `/shops/{shopId}/returns/{returnId}/manual-cod-refund` | `ManualCodRefundRequest` | `200 ReturnResponse` |

```ts
interface CreateReturnRequest {
  shopOrderId: string;
  reasonCode: string;                     // [A-Z0-9_]+, tối đa 40 ký tự
  description?: string | null;
  evidenceKeys?: string[] | null;         // tối đa 8 key
  items: Array<{ orderItemId: string; quantity: number }>;
}

interface DecideReturnRequest {
  decision: "APPROVE" | "REJECT";
  note?: string | null;
}

interface DispatchReturnRequest {
  carrierCode: string;
  trackingNumber: string;
  shippedAt?: string | null;
}

interface ReceiveReturnRequest {
  receivedAt?: string | null;
  note?: string | null;
}

interface ManualCodRefundRequest {
  amountMinor: number;
  reference: string;                      // mã giao dịch hoàn tiền, tối đa 160 ký tự
  processedAt?: string | null;
  note?: string | null;
}

type ReturnStatus =
  | "REQUESTED" | "APPROVED" | "REJECTED" | "RETURNING"
  | "RECEIVED" | "REFUNDED" | "CANCELLED";
```

`ReturnResponse` gồm thông tin order/shop order, lý do và bằng chứng, trạng thái, vận đơn trả, các dòng hàng,
`requestedRefundMinor`, refund (nếu có) và danh sách event. Mỗi dòng trả có số lượng đã mua, số lượng trả và tiền
hoàn đã phân bổ. Summary chỉ chứa dữ liệu cần cho màn hình danh sách.

Luồng chuẩn: `REQUESTED -> APPROVED -> RETURNING -> RECEIVED -> REFUNDED`. Buyer chỉ hủy được `REQUESTED`;
shop có thể chuyển `REQUESTED -> REJECTED`. Shop cũng có thể nhận trực tiếp yêu cầu `APPROVED` nếu hàng được trả
tại shop. Khi nhận, backend hoàn kho đúng một lần và chuyển đơn shop sang `RETURNED` nếu đã nhận trả toàn bộ.

Hoàn COD thủ công chỉ hợp lệ khi return đã `RECEIVED`, COD collection đã `COLLECTED`/`RECONCILED`, và
`amountMinor` bằng đúng `requestedRefundMinor`. Retry với cùng amount/reference trả kết quả cũ; dữ liệu khác trả
conflict. Shop xử lý return cần `shop.returns.respond`; thao tác hoàn tiền cần `shop.refunds.manage`.

Lỗi chính: `404 RETURN_NOT_FOUND`, `409 RETURN_NOT_CANCELLABLE`, `409 RETURN_NOT_DECIDABLE`,
`409 RETURN_NOT_DISPATCHABLE`, `409 RETURN_NOT_RECEIVABLE`, `409 RETURN_NOT_REFUNDABLE`,
`409 RETURN_ALREADY_REFUNDED`, `409 COD_REFUND_PAYMENT_NOT_COLLECTED`, `422 RETURN_NOT_ELIGIBLE`,
`422 RETURN_QUANTITY_EXCEEDED`, `422 REFUND_AMOUNT_MISMATCH`.

## 18. Shop vouchers

| Method | Endpoint | Request | Response |
|---|---|---|---|
| POST | `/shops/{shopId}/vouchers` | `CreateVoucherRequest` | `201 VoucherResponse` |
| GET | `/shops/{shopId}/vouchers?limit=20&offset=0` | - | `200 SliceResponse<VoucherResponse>` |
| GET | `/shops/{shopId}/vouchers/{voucherId}` | - | `200 VoucherResponse` |
| PUT | `/shops/{shopId}/vouchers/{voucherId}` | `UpdateVoucherRequest` | `200 VoucherResponse` |
| POST | `/shops/{shopId}/vouchers/{voucherId}/activate` | `ChangeVoucherStatusRequest` | `200 VoucherResponse` |
| POST | `/shops/{shopId}/vouchers/{voucherId}/deactivate` | `ChangeVoucherStatusRequest` | `200 VoucherResponse` |
| GET | `/vouchers/available?shopId=&subtotalMinor=&shippingFeeMinor=0` | - | `200 AvailableVoucherResponse[]` |

```ts
type VoucherAppliesTo = "ORDER" | "SHIPPING";
type VoucherDiscountType = "PERCENT" | "FIXED";

interface CreateVoucherRequest {
  code: string;
  name: string;
  description?: string | null;
  appliesTo: VoucherAppliesTo;
  discountType: VoucherDiscountType;
  discountRateBp?: number | null;         // 1000 = 10%, chỉ dùng với PERCENT
  discountAmountMinor?: number | null;    // chỉ dùng với FIXED
  maxDiscountMinor?: number | null;
  minSpendMinor: number;
  usageLimit: number;
  perUserLimit: number;
  startsAt: string;
  endsAt: string;
  active: boolean;
}

interface UpdateVoucherRequest extends Omit<CreateVoucherRequest, "code" | "active"> {
  expectedVersion: number;
}

interface ChangeVoucherStatusRequest {
  expectedVersion: number;
  note?: string | null;
}
```

`VoucherResponse` trả thêm `id`, `shopId`, `usedCount`, `active`, `version`, `createdAt`, `updatedAt`.
`AvailableVoucherResponse` có `remainingUses`, `remainingUsesForBuyer` và `estimatedDiscountMinor`.

Khi gọi `/checkout/preview`, frontend gửi mã trong `voucherCodes`. Backend trả `appliedVouchers`,
`discountTotalMinor`; từng shop có `discountMinor` và `totalMinor` đã giảm. Voucher được kiểm tra lại dưới row lock
khi đặt order. Voucher `ORDER` được phân bổ xuống order item để refund chính xác; voucher `SHIPPING` không giảm
giá trị dòng hàng. Hủy order hoặc shop order sẽ release redemption và trả lượt sử dụng.

Shop API cần `shop.voucher.manage`; buyer API và checkout cần `voucher.redeem_own`. Hiện hỗ trợ scope `SHOP`;
schema vẫn giữ `PLATFORM` để mở rộng sau.

Lỗi chính: `404 VOUCHER_NOT_FOUND`, `409 VOUCHER_VERSION_CONFLICT`, `409 VOUCHER_CHANGED`,
`409 VOUCHER_CODE_EXISTS`, `422 VOUCHER_UNAVAILABLE`, `422 VOUCHER_MIN_SPEND_NOT_MET`,
`422 VOUCHER_SHOP_LIMIT`, `422 VOUCHER_SHOP_NOT_IN_CHECKOUT`.

## 19. Account and platform administration

Account endpoints:

| Method | Endpoint | Purpose |
|---|---|---|
| GET | `/users/me` | Current profile and active platform roles |
| PATCH | `/users/me` | Update name/email/phone; email/phone changes require `currentPassword` |
| POST | `/users/me/password` | Change password and revoke every login session/token |
| GET | `/users/me/sessions?limit=20&offset=0` | Paginated login sessions without exposing token hashes |
| DELETE | `/users/me/sessions/{sessionId}` | Revoke one owned refresh session |

Login accepts the optional `X-Device-Label` header. Session responses include only device label, user agent,
timestamps, revocation reason and active state.

Administration endpoints:

| Method | Endpoint | Required permission |
|---|---|---|
| GET | `/admin/users`, `/admin/users/{userId}` | `platform.users.read` |
| POST | `/admin/users/{userId}/suspend`, `/activate` | `platform.users.manage` |
| GET | `/admin/permissions`, `/admin/roles` | `platform.roles.manage` |
| POST/PUT | `/admin/roles`, `/admin/roles/{roleId}`, `/admin/roles/{roleId}/permissions` | `platform.roles.manage` |
| POST | `/admin/roles/{roleId}/activate`, `/deactivate` | `platform.roles.manage` |
| PUT/DELETE | `/admin/users/{userId}/roles/{roleId}` | `platform.roles.manage` |
| GET | `/admin/orders`, `/admin/orders/{orderId}` | `platform.orders.support_read` |
| GET | `/admin/reviews` | `review.moderate` |
| POST | `/admin/reviews/{reviewId}/hide`, `/restore` | `review.moderate` |

User status and custom role mutations use `expectedVersion`. System roles and the base `CUSTOMER` assignment
are immutable; the current/last active administrator cannot be suspended or demoted. User/role/session/review
records are never hard-deleted by these APIs. State changes are audited, and hidden reviews disappear from public
review queries immediately.

## 20. Shop reports and finance

Tất cả số tiền là integer minor unit VND. `from`/`to` có dạng `yyyy-MM-dd`, bao gồm cả hai đầu mút, mặc định 30
ngày gần nhất và tối đa 366 ngày. Các API shop bên dưới cần `shop.sales.read`, riêng tạo/hủy payout cần
`shop.payout.request`.

| Method | Endpoint | Response/purpose |
|---|---|---|
| GET | `/shops/{shopId}/reports/sales?from=&to=` | `SalesReportResponse` gồm order metrics, finance metrics và daily series |
| GET | `/shops/{shopId}/reports/top-products?from=&to=&limit=10` | Tối đa 100 sản phẩm theo net item revenue |
| GET | `/shops/{shopId}/reports/order-statuses?from=&to=` | Số đơn theo trạng thái |
| GET | `/shops/{shopId}/reports/finance.csv?from=&to=` | CSV UTF-8, tối đa 50.000 ledger entries |
| GET | `/shops/{shopId}/finance/account` | Số dư khả dụng/đang giữ/đã payout |
| GET | `/shops/{shopId}/finance/settings` | Fee basis points và minimum payout hiện hành |
| GET | `/shops/{shopId}/finance/transactions?type=&limit=20&offset=0` | Ledger phân trang |
| GET | `/shops/{shopId}/finance/settlements?limit=20&offset=0` | Settlement theo shop order |
| POST | `/shops/{shopId}/finance/payouts` | Tạo payout; bắt buộc header `Idempotency-Key` |
| GET | `/shops/{shopId}/finance/payouts?status=&limit=20&offset=0` | Payout của shop |
| POST | `/shops/{shopId}/finance/payouts/{payoutId}/cancel` | Chỉ hủy được `REQUESTED` |

```ts
interface FinanceAccountResponse {
  shopId: string;
  currency: "VND";
  availableBalanceMinor: number;
  pendingPayoutMinor: number;
  paidOutMinor: number;
  version: number;
  updatedAt: string;
}

interface FinancialMetrics {
  grossSalesMinor: number;
  platformFeeMinor: number;
  refundedMinor: number;
  feeReversedMinor: number;
  netRevenueMinor: number;
}

interface CreatePayoutRequest { amountMinor: number; note?: string | null }
interface PayoutDecisionRequest { expectedVersion: number; note: string }
interface MarkPayoutPaidRequest {
  expectedVersion: number;
  paymentReference: string;
  note?: string | null;
  paidAt?: string | null;
}
```

Admin dùng permission `platform.finance.manage`:

| Method | Endpoint | Purpose |
|---|---|---|
| GET | `/admin/finance/payouts?status=&limit=20&offset=0` | Hàng đợi payout toàn platform |
| POST | `/admin/finance/payouts/{payoutId}/approve` | `REQUESTED -> APPROVED` |
| POST | `/admin/finance/payouts/{payoutId}/reject` | `REQUESTED/APPROVED -> REJECTED`, trả tiền đang giữ |
| POST | `/admin/finance/payouts/{payoutId}/paid` | `APPROVED -> PAID`, mã thanh toán là duy nhất |
| GET | `/admin/finance/shops/{shopId}/settings` | Đọc phí, mức payout tối thiểu và `version` hiện tại |
| PUT | `/admin/finance/shops/{shopId}/settings` | `{ platformFeeRateBp, minimumPayoutMinor, expectedVersion }` |

Doanh thu shop chỉ vào ledger sau khi COD `RECONCILED`. Ledger types là `SALE_CREDIT`, `PLATFORM_FEE`,
`REFUND_DEBIT`, `FEE_REVERSAL`, `PAYOUT_RESERVED`, `PAYOUT_RELEASED`, `PAYOUT_PAID`. Refund có thể làm
`availableBalanceMinor` âm để thể hiện nghĩa vụ shop còn thiếu; khi đó không thể tạo payout mới.

Lỗi chính: `400 REPORT_PERIOD_INVALID`, `400 IDEMPOTENCY_KEY_INVALID`, `409 FINANCE_VERSION_CONFLICT`,
`409 PAYOUT_BALANCE_INSUFFICIENT`, `409 PAYOUT_IDEMPOTENCY_CONFLICT`, `409 PAYOUT_REFERENCE_EXISTS`,
`422 PAYOUT_BELOW_MINIMUM`, `413 FINANCE_EXPORT_TOO_LARGE`.

## 21. Chưa có API nghiệp vụ

Các bảng database đã tồn tại nhưng hiện chưa có controller/service hoàn chỉnh cho:

- payment callback cho các cổng online
- tự động tạo vận đơn và nhận webhook từ hãng vận chuyển

## 22. Đồng bộ frontend và backend

- `POST /shops/{shopId}/finance/payouts` bắt buộc có header `Idempotency-Key`.
  Frontend giữ cùng khóa khi thử lại cùng yêu cầu sau lỗi mạng.
- COD chỉ `available=true` khi mọi shop trong checkout bật `allowCod`. Backend kiểm tra lại lúc đặt đơn.
  Shop bật `autoAcceptOrders` tạo đơn con `PROCESSING`, có `confirmedAt`; đơn tổng cũng sang `PROCESSING`
  nếu có shop tự xác nhận. Các shop còn lại tiếp tục ở `PENDING_CONFIRMATION`.
- `GET /shops/{shopId}/shipping-providers` cần `shop.profile.read`, trả `ShippingProviderResponse[]`
  theo cấu hình shop, gồm `available`, `enabled`, `pickupAddressId`. Chỉ hãng đang bật và khả dụng được chọn giao.
- `ShopResponse.pickupAddress` dùng thống nhất `addressLine1`, `addressLine2`, `ward`, `district`,
  `province`, `provinceCode`, `postalCode`, `countryCode`, `contactName`, `contactPhone`.
  Response vẫn chuyển đổi được dữ liệu đăng ký cũ (`addressDetail`, `provinceName`, `wardName`).
  Sửa địa chỉ hồ sơ đồng thời cập nhật địa chỉ đang dùng bởi cấu hình giao hàng.
- PATCH shop/sản phẩm phân biệt trường **không gửi** (giữ nguyên) và **gửi `null`** (xóa trường tùy chọn).
  Các trường bắt buộc như tên, danh mục, giới tính và địa chỉ lấy hàng không được xóa.
- Đọc danh sách/chi tiết sản phẩm cần `shop.product.read` **hoặc** `shop.inventory.read` để nhân viên đơn hàng
  xem tồn kho. Chỉnh tồn kho vẫn cần `shop.inventory.adjust`. Frontend dùng `myPermissions` để hiển thị thao tác.
- Đọc trả hàng phía shop cần `shop.returns.respond` hoặc `shop.refunds.manage`. Duyệt/nhận hàng vẫn cần
  `shop.returns.respond`, hoàn COD cần `shop.refunds.manage`. `ReturnResponse` có thêm `paymentMethod`,
  `codStatus`, `buyerName` để hiển thị đúng trạng thái và thao tác.
- `GET /orders/{orderId}/reviews` cần `review.manage_own`, trả `ReviewResponse[]` chỉ của buyer hiện tại
  trong đơn đó, gồm cả review bị ẩn. Dùng dữ liệu này để xác định viết/sửa review, thay cho localStorage.
- Review công khai hỗ trợ lọc `rating=1..5`, phân trang `limit/offset/hasMore`. `summary.breakdown`
  là số lượng theo từng mức sao của **toàn bộ** review công khai, không phụ thuộc trang hay bộ lọc.
  `ReviewResponse` có `productName`/`productImageUrl`; đọc đánh giá không cần gọi API sản phẩm riêng của seller.
- `OrderItemResponse.imageUrl` lấy từ ảnh snapshot tại thời điểm mua. Migration V25 bổ sung
  `order_items.image_key_snapshot` và bổ sung ảnh hiện tại cho đơn cũ khi còn ảnh phù hợp.
  `OrderResponse.shops[].shipment` trả dữ liệu vận chuyển, gồm mã vận đơn và `estimatedDeliveryAt`.
- Thông báo `RETURN_REQUESTED`, `RETURN_CANCELLED`, `RETURN_DISPATCHED` dẫn đến trang seller;
  thông báo quyết định/nhận hàng/hoàn tiền dẫn đến trang buyer. Payload seller có `shopId` để chọn đúng shop.
  Phản hồi review có `productId`; thông báo payout có `shopId` và `payoutId`.
- Frontend tiếp tục tải danh sách theo `hasMore`/`nextCursor`, không coi mốc 300/500/100/50 là hết dữ liệu.
  Nếu gọi helper với giới hạn số trang rõ ràng thì kết quả vẫn giữ `hasMore=true` khi còn dữ liệu.
- Dashboard seller dùng `GET /shops/{shopId}/reports/sales` cho doanh thu thuần, kỳ trước và biểu đồ ngày.
  Doanh thu được ghi theo ledger, bao gồm phí/hoàn tiền; không cộng các đơn chưa giao thành doanh thu đã nhận.
  Biểu đồ hỗ trợ số âm khi tiền hoàn vượt doanh thu trong kỳ.

