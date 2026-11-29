# Fashion Commerce Backend

Backend cho nền tảng thương mại điện tử thời trang, được xây dựng theo kiến trúc modular monolith.

## Trạng thái hiện tại

Repo hiện đã hoàn thành nền tảng cơ sở dữ liệu, xác thực/phân quyền và vòng đời seller/shop.

Đã triển khai:

- Đăng ký, đăng nhập và đăng xuất.
- OTP xác minh email khi đăng ký và OTP quên mật khẩu.
- Cấp mới và xoay vòng refresh token.
- Lấy thông tin người dùng hiện tại.
- Phân quyền theo phạm vi platform và shop.
- Kiểm tra trạng thái tài khoản và quyền từ cơ sở dữ liệu.
- Kiểm tra cấu trúc schema cần thiết khi ứng dụng khởi động.
- Đăng ký và kiểm duyệt hồ sơ seller.
- Tạo, cập nhật, đóng và kiểm duyệt shop.
- Mời nhân viên, chấp nhận/từ chối lời mời và quản lý role trong shop.
- Xóa mềm nhân viên và chuyển nhượng quyền sở hữu shop.
- Tạo sản phẩm với SKU, giá, ảnh và tồn kho; seller đăng bán ngay không cần chờ duyệt.
- Báo cáo sản phẩm và hậu kiểm bằng các action cảnh cáo, ẩn, gỡ, khôi phục hoặc bác báo cáo.
- Ghi audit log cho các thao tác seller/shop nhạy cảm.
- Unit test, security test và bộ integration test PostgreSQL tùy chọn.
- Sổ địa chỉ buyer, giỏ hàng có optimistic locking và checkout preview/snapshot theo từng shop.
- Đặt hàng idempotent, COD, xem/hủy đơn và hoàn tồn kho an toàn.
- Seller xác nhận, đóng gói, hủy, bàn giao đơn và cập nhật tracking thủ công theo state machine.
- Đồng bộ trạng thái đơn tổng/đơn shop và gửi thông báo cho buyer.
- Buyer đánh giá từ dòng hàng đã giao; shop phản hồi và buyer nhận thông báo.
- Wishlist cá nhân: xem, thêm và xóa sản phẩm yêu thích theo cách idempotent.
- COD theo từng đơn shop: xác nhận thu tiền, ghi nhận thất bại, retry và đối soát có audit trail.
- Return/refund: buyer chọn dòng hàng và số lượng trả, shop duyệt, nhận hàng hoàn kho và ghi nhận hoàn COD thủ công.
- Voucher theo shop: quản lý chiến dịch, giới hạn lượt dùng, áp dụng khi checkout và tự hoàn lượt khi hủy đơn.
- Quản trị platform và tài khoản: khóa/mở user, role/permission, tra cứu đơn, kiểm duyệt review, cập nhật hồ sơ/mật khẩu và thu hồi session.
- Báo cáo và tài chính shop: doanh số theo kỳ, top sản phẩm, sổ cái bất biến, phí sàn, settlement COD và payout có phê duyệt.

## Công nghệ

- Java 21
- Spring Boot 4.1.1
- Spring Security 7.1.1
- Spring Data JPA
- PostgreSQL 18
- Flyway
- Maven Wrapper

## Cấu trúc chính

```text
src/main/java/com/fashioncommerce/fashioncommercebackend
├── auth             # Đăng ký, đăng nhập, refresh token và đăng xuất
├── authorization    # Phân quyền platform và shop
├── commerce         # Địa chỉ, cart, checkout, order, payment và fulfillment
├── common           # Xử lý lỗi và kiểm tra schema
├── finance          # Báo cáo shop, settlement, ledger, phí sàn và payout
├── product          # Catalog, SKU, tồn kho và hậu kiểm sản phẩm
├── security         # JWT, Spring Security và CORS
├── user             # User, credential, session và thông tin cá nhân
└── wishlist         # Danh sách sản phẩm yêu thích của buyer

src/main/resources
├── application.yaml
└── db/migration     # Flyway migrations
```

## Cơ sở dữ liệu

Repo có 25 migration, tạo tổng cộng 73 bảng:

| Migration | Phạm vi |
|---|---|
| `V1` | Identity, RBAC, seller và shop |
| `V1.1` | Seed feature, role và permission |
| `V2` | Catalog và inventory |
| `V3` | Cart, checkout, order và reservation |
| `V4` | Payment, shipping, return và refund |
| `V5` | Voucher, review, moderation và notification |
| `V6` | Vòng đời seller/shop, nhân sự và chuyển nhượng ownership |
| `V7` | Onboarding seller nhiều bước, địa chỉ lấy hàng, vận chuyển, thuế, CCCD và chính sách |
| `V8` | Catalog phiên bản chính sách seller và trạng thái chờ chấp nhận chính sách |
| `V9` | Gộp thuế, CCCD và chính sách thành một hồ sơ với một lần moderator duyệt |
| `V10` | Đăng bán sản phẩm ngay, moderation case và hậu kiểm sản phẩm |
| `V11` | Bổ sung action bác báo cáo sản phẩm theo migration tiến tới |
| `V12` | Thu gọn catalog đang hoạt động còn Áo, Quần và Váy & Đầm |
| `V13` | Denylist JWT để logout thu hồi access token hiện tại |
| `V14` | Optimistic version cho product và index tìm kiếm/cursor catalog công khai |
| `V15` | Checkout snapshot bất biến, có thời hạn để chuẩn bị tạo order |
| `V16` | Đăng ký ưu tiên số điện thoại, email tùy chọn và ràng buộc xác minh số điện thoại |
| `V17` | Đặt hàng idempotent, payment strategy, liên kết checkout-order và hoàn kho khi hủy |
| `V18` | Xử lý đơn phía shop, tracking thủ công và trạng thái hoàn kho COD |
| `V19` | Permission và index phục vụ Wishlist API |
| `V20` | Thu hộ và đối soát COD theo từng đơn shop, kèm lịch sử chuyển trạng thái |
| `V21` | Vòng đời return, vận đơn trả, audit event, hoàn kho và hoàn COD thủ công |
| `V22` | Quản lý voucher shop, audit event và voucher snapshot bất biến cho checkout |
| `V23` | Quản trị user/role/permission/review, cập nhật tài khoản, đổi mật khẩu và quản lý phiên đăng nhập |
| `V24` | Báo cáo shop, cấu hình phí, settlement COD, sổ cái tài chính và quy trình payout |

Flyway bị tắt mặc định để tránh vô tình thay đổi sai database. Chỉ bật migration trên database development hoặc test đã được xác nhận.

## Cấu hình môi trường

Sao chép `.env.example` thành `.env`, sau đó điền các biến sau:

```dotenv
DB_HOST=
DB_NAME=
DB_USERNAME=
DB_PASSWORD=
DB_MIGRATIONS_ENABLED=false

JWT_SECRET_BASE64=
JWT_ISSUER=fashion-commerce
JWT_ACCESS_TTL=15m
REFRESH_TOKEN_TTL=14d

CORS_ALLOWED_ORIGINS=
ASSET_PUBLIC_BASE_URL=
```

`JWT_SECRET_BASE64` phải là chuỗi Base64 của ít nhất 32 byte ngẫu nhiên. Có thể tạo khóa trong PowerShell:

```powershell
$keyBytes = [byte[]]::new(32)
$random = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$random.GetBytes($keyBytes)
$random.Dispose()
[Convert]::ToBase64String($keyBytes)
```

Không commit file `.env` hoặc chia sẻ JWT secret.

## Chạy ứng dụng

Yêu cầu JDK 21 và một PostgreSQL database đã có schema phù hợp.

```powershell
.\mvnw.cmd spring-boot:run
```

Migration mặc định không tự chạy. Nếu dùng database development riêng và muốn Flyway áp dụng migration, đặt:

```dotenv
DB_MIGRATIONS_ENABLED=true
```

Không bật migration trên database production nếu chưa kiểm tra kỹ cấu hình kết nối.

## API hiện có

| Method | Endpoint | Quyền truy cập | Kết quả |
|---|---|---|---|
| `POST` | `/api/v1/auth/register` | Public | Tạo tài khoản |
| `POST` | `/api/v1/auth/login` | Public | Trả về access token và refresh token |
| `POST` | `/api/v1/auth/refresh` | Refresh token hợp lệ | Xoay vòng token |
| `POST` | `/api/v1/auth/logout` | Bearer token | Thu hồi refresh session và access token hiện tại |
| `GET` | `/api/v1/users/me` | Bearer token và quyền `account.read_own` | Thông tin người dùng hiện tại |

### Buyer commerce

| Method | Endpoint | Mô tả |
|---|---|---|
| `GET` | `/api/v1/users/me/addresses` | Danh sách địa chỉ giao hàng của buyer |
| `POST` | `/api/v1/users/me/addresses` | Thêm địa chỉ; địa chỉ đầu tiên tự động là mặc định |
| `PUT` | `/api/v1/users/me/addresses/{addressId}` | Cập nhật hoặc đặt địa chỉ mặc định |
| `DELETE` | `/api/v1/users/me/addresses/{addressId}` | Xóa địa chỉ và tự chọn địa chỉ mặc định còn lại |
| `GET` | `/api/v1/cart` | Lấy hoặc khởi tạo giỏ hàng của buyer |
| `POST` | `/api/v1/cart/items` | Thêm SKU vào giỏ; SKU đã tồn tại sẽ tăng số lượng |
| `PUT` | `/api/v1/cart/items/{itemId}` | Đổi số lượng và trạng thái chọn của một dòng |
| `DELETE` | `/api/v1/cart/items/{itemId}` | Xóa dòng khỏi giỏ |
| `PUT` | `/api/v1/cart/selection` | Chọn hoặc bỏ chọn nhiều dòng |
| `POST` | `/api/v1/checkout/preview` | Xác thực giá/tồn kho, nhóm theo shop và tạo snapshot 15 phút |
| `GET` | `/api/v1/checkout/{snapshotId}/payment-methods` | Các phương thức thanh toán khả dụng |
| `POST` | `/api/v1/orders` | Đặt hàng bằng snapshot và `Idempotency-Key` |
| `GET` | `/api/v1/orders` | Danh sách đơn của buyer |
| `GET` | `/api/v1/orders/{orderId}` | Chi tiết đơn và payment intent |
| `POST` | `/api/v1/orders/{orderId}/cancel` | Hủy đơn trước khi shop xử lý và hoàn tồn |
| `GET` | `/api/v1/wishlist` | Danh sách sản phẩm yêu thích có phân trang |
| `PUT` | `/api/v1/wishlist/items/{productId}` | Thêm sản phẩm vào wishlist theo cách idempotent |
| `DELETE` | `/api/v1/wishlist/items/{productId}` | Xóa sản phẩm khỏi wishlist theo cách idempotent |

Mọi mutation của cart phải gửi `expectedVersion`. Nếu có request khác đã thay đổi giỏ, API trả
`409 CART_VERSION_CONFLICT`. Cart không giữ hàng. Checkout kiểm tra lại trạng thái product/SKU/shop,
giá hiện tại và `quantity_on_hand - quantity_reserved`; snapshot chỉ được tạo khi không có issue.

### Seller

| Method | Endpoint | Mô tả |
|---|---|---|
| `POST` | `/api/v1/seller/onboarding` | Bước 1: tạo gian hàng nháp |
| `GET` | `/api/v1/seller/onboarding/me` | Xem onboarding đang thực hiện |
| `GET` | `/api/v1/seller/onboarding/{id}` | Xem đầy đủ tiến độ onboarding |
| `PUT` | `/api/v1/seller/onboarding/{id}/shop` | Cập nhật tên, email, điện thoại, avatar, mô tả và ảnh bìa |
| `PUT` | `/api/v1/seller/onboarding/{id}/pickup-address` | Bước 2: thiết lập địa chỉ lấy hàng |
| `GET` | `/api/v1/seller/onboarding/{id}/shipping-providers` | Danh sách hãng vận chuyển khả dụng |
| `PUT` | `/api/v1/seller/onboarding/{id}/shipping` | Bước 3: bật/tắt hãng vận chuyển và chọn địa chỉ lấy hàng |
| `PUT` | `/api/v1/seller/onboarding/{id}/tax` | Bước 4: lưu thông tin thuế |
| `PUT` | `/api/v1/seller/onboarding/{id}/identity` | Lưu thông tin CCCD vào hồ sơ nháp |
| `GET` | `/api/v1/seller/onboarding/{id}/policies` | Danh sách chính sách đang hiệu lực và trạng thái chấp nhận |
| `POST` | `/api/v1/seller/onboarding/{id}/policy-acceptances` | Đồng ý một phiên bản chính sách seller |
| `POST` | `/api/v1/seller/onboarding/{id}/complete` | Hoàn tất và gửi toàn bộ hồ sơ để duyệt một lần |
| `GET` | `/api/v1/admin/seller-onboardings/reviews` | Hàng đợi hồ sơ seller tổng hợp |
| `POST` | `/api/v1/admin/seller-onboardings/{id}/decision` | Moderator duyệt hoặc từ chối toàn bộ hồ sơ |
| `GET` | `/api/v1/seller/applications` | Xem lịch sử seller application đã tạo khi hoàn tất |

Ba loại hình thuế hiện có là `INDIVIDUAL`, `HOUSEHOLD_BUSINESS` và `ENTERPRISE`. Shop ở trạng thái
`DRAFT` trong lúc người bán khai báo shop, địa chỉ, vận chuyển, thuế, CCCD và chấp nhận chính sách.
API hoàn tất chuyển toàn bộ gói sang `PENDING_REVIEW`. Moderator chỉ quyết định một lần; khi approve,
seller application thành `APPROVED` và shop chuyển sang `ACTIVE` trong cùng transaction.

### Sản phẩm và hậu kiểm

| Method | Endpoint | Mô tả |
|---|---|---|
| `GET` | `/api/v1/catalog/categories` | Danh mục đang hoạt động, không yêu cầu đăng nhập |
| `GET` | `/api/v1/catalog/brands` | Thương hiệu đang hoạt động, không yêu cầu đăng nhập |
| `POST` | `/api/v1/shops/{shopId}/products` | Tạo sản phẩm nháp cùng option, SKU, giá, ảnh và tồn kho ban đầu |
| `GET` | `/api/v1/shops/{shopId}/products` | Danh sách sản phẩm của shop, gồm cả sản phẩm chưa công khai |
| `GET` | `/api/v1/shops/{shopId}/products/{productId}` | Chi tiết sản phẩm dành cho shop |
| `PATCH` | `/api/v1/shops/{shopId}/products/{productId}` | Cập nhật thông tin mô tả sản phẩm |
| `POST` | `/api/v1/shops/{shopId}/products/{productId}/variants` | Thêm SKU sau khi tạo sản phẩm |
| `PATCH` | `/api/v1/shops/{shopId}/products/{productId}/variants/{variantId}` | Cập nhật mã SKU, barcode, cân nặng và kích thước |
| `PUT` | `/api/v1/shops/{shopId}/products/{productId}/variants/{variantId}/price` | Cập nhật giá và giá so sánh của SKU |
| `PUT` | `/api/v1/shops/{shopId}/products/{productId}/variants/{variantId}/status` | Bật hoặc tắt SKU, không xóa cứng |
| `POST` | `/api/v1/shops/{shopId}/products/{productId}/images` | Thêm storage key ảnh sản phẩm hoặc SKU |
| `DELETE` | `/api/v1/shops/{shopId}/products/{productId}/images/{imageId}` | Xóa metadata ảnh |
| `PUT` | `/api/v1/shops/{shopId}/products/{productId}/images/order` | Sắp xếp lại ảnh |
| `PUT` | `/api/v1/shops/{shopId}/products/{productId}/images/{imageId}/primary` | Đặt ảnh chính theo product hoặc SKU |
| `PUT` | `/api/v1/shops/{shopId}/products/variants/{variantId}/inventory` | Điều chỉnh tồn kho SKU và ghi inventory movement |
| `POST` | `/api/v1/shops/{shopId}/products/{productId}/publish` | Đăng bán ngay, không qua bước duyệt |
| `POST` | `/api/v1/shops/{shopId}/products/{productId}/unpublish` | Seller chủ động ngừng bán |
| `GET` | `/api/v1/products` | Danh sách sản phẩm `ACTIVE` công khai |
| `GET` | `/api/v1/products/{productId}` | Chi tiết sản phẩm `ACTIVE` công khai |
| `POST` | `/api/v1/products/{productId}/reports` | Người dùng đăng nhập báo cáo sản phẩm đang bán |
| `GET` | `/api/v1/admin/product-moderation/cases` | Hàng đợi report dành cho moderator |
| `GET` | `/api/v1/admin/product-moderation/cases/{caseId}` | Chi tiết moderation case |
| `POST` | `/api/v1/admin/product-moderation/products/{productId}/decision` | `WARN`, `HIDE`, `REMOVE`, `RESTORE` hoặc `DISMISS` |

Sản phẩm mới ở trạng thái `DRAFT`. Khi có ít nhất một SKU active, bản ghi tồn kho và một ảnh chính,
seller có thể publish để chuyển trực tiếp sang `ACTIVE`. `HIDDEN` và `REMOVED` không xuất hiện ở API công khai;
`RESTORE` đưa sản phẩm trở lại `ACTIVE`. Mọi quyết định hậu kiểm đều được ghi audit, moderation action và gửi thông báo cho owner.

Các request thay đổi metadata product, SKU, ảnh hoặc trạng thái publish phải gửi `expectedVersion`. API trả `409 PRODUCT_VERSION_CONFLICT`
nếu product đã bị request khác thay đổi. Inventory dùng version và row lock riêng nên không làm tăng product version.

`GET /api/v1/products` dùng cursor opaque thay cho offset. API hỗ trợ `q`, `shopId`, `categoryId`, `brandId`, `gender`,
`minPriceMinor`, `maxPriceMinor`, `inStock`, `onSale`, `sort`, `cursor` và `limit`. Response có `soldCount` và thông tin shop. Sort hiện có là `NEWEST`, `PRICE_ASC`,
`PRICE_DESC` và `NAME_ASC`; response trả `nextCursor` khi còn trang tiếp theo.

### Shop và nhân viên

| Method | Endpoint | Mô tả |
|---|---|---|
| `GET` | `/api/v1/shops/mine` | Danh sách shop đang tham gia, kèm `myRoles` và `myPermissions` |
| `GET` | `/api/v1/shops/{shopId-or-slug}/public` | Thông tin, thống kê và điểm đánh giá shop công khai |
| `GET/PATCH/DELETE` | `/api/v1/shops/{shopId}` | Xem, cập nhật hoặc đóng shop |
| `GET/PUT` | `/api/v1/shops/{shopId}/settings` | Xem hoặc cập nhật cài đặt shop |
| `GET` | `/api/v1/shops/{shopId}/members` | Danh sách thành viên |
| `GET` | `/api/v1/shops/{shopId}/assignable-roles` | Danh sách role có thể gán cho nhân viên |
| `POST` | `/api/v1/shops/{shopId}/members/invitations` | Mời tài khoản đã đăng ký |
| `PUT` | `/api/v1/shops/{shopId}/members/{memberId}/roles` | Thay đổi role nhân viên |
| `DELETE` | `/api/v1/shops/{shopId}/members/{memberId}` | Vô hiệu hóa nhân viên |
| `DELETE` | `/api/v1/shops/{shopId}/members/me` | Nhân viên tự rời shop |
| `POST` | `/api/v1/shops/{shopId}/ownership-transfers` | Tạo đề nghị chuyển nhượng shop |
| `GET` | `/api/v1/shops/{shopId}/ownership-transfers` | Xem lịch sử chuyển nhượng của shop |
| `GET` | `/api/v1/shop-ownership-transfers` | Xem đề nghị chuyển nhượng được nhận |
| `POST` | `/api/v1/shop-ownership-transfers/{id}/accept` | Chấp nhận chuyển nhượng |
| `POST` | `/api/v1/shop-ownership-transfers/{id}/reject` | Từ chối chuyển nhượng |
| `DELETE` | `/api/v1/shop-ownership-transfers/{id}` | Owner hủy đề nghị đang chờ |
| `GET` | `/api/v1/shop-invitations` | Xem lời mời của người dùng hiện tại |
| `POST` | `/api/v1/shop-invitations/{memberId}/accept` | Chấp nhận lời mời |
| `POST` | `/api/v1/shop-invitations/{memberId}/decline` | Từ chối lời mời |
| `GET` | `/api/v1/admin/shops` | Danh sách shop cho moderator |
| `POST` | `/api/v1/admin/shops/{shopId}/moderation` | Suspend, reactivate hoặc close shop |

Role nhân viên có thể gán qua API gồm `SHOP_MANAGER`, `SHOP_CATALOG`, `SHOP_ORDERS`, `SHOP_SUPPORT` và `SHOP_FINANCE`.
`SHOP_OWNER` không thể gán trực tiếp; role này chỉ thay đổi qua quy trình chuyển nhượng ownership.

Quy tắc chính:

- Shop được tạo dạng `DRAFT` ngay khi bắt đầu onboarding và chỉ chuyển `ACTIVE` sau khi hoàn tất toàn bộ quy trình.
- Mỗi user chỉ được sở hữu một shop tại một thời điểm.
- Lời mời nhân viên chỉ gửi tới tài khoản đã đăng ký và đang hoạt động.
- Xóa nhân viên là vô hiệu hóa mềm để giữ lịch sử và audit log.
- Owner không thể tự rời hoặc bị xóa khỏi shop; phải chuyển nhượng hoặc đóng shop trước.
- Đề nghị chuyển nhượng hết hạn sau 7 ngày và chỉ hoàn tất khi người nhận chấp nhận.
- Người nhận ownership phải là thành viên active, có hồ sơ seller đã duyệt và chưa sở hữu shop khác.
- Các quyết định seller/shop, thay đổi nhân sự và chuyển ownership đều được ghi audit log và tạo thông báo phù hợp.

### Xử lý đơn hàng phía shop

| Method | Endpoint | Mô tả |
|---|---|---|
| `GET` | `/api/v1/shops/{shopId}/orders` | Danh sách đơn shop, hỗ trợ lọc `status` và phân trang |
| `GET` | `/api/v1/shops/{shopId}/orders/{shopOrderId}` | Chi tiết đơn, địa chỉ giao, dòng hàng và vận đơn |
| `POST` | `/api/v1/shops/{shopId}/orders/{shopOrderId}/confirm` | Xác nhận nhận đơn và bắt đầu xử lý |
| `POST` | `/api/v1/shops/{shopId}/orders/{shopOrderId}/ready-to-ship` | Đánh dấu đã đóng gói |
| `POST` | `/api/v1/shops/{shopId}/orders/{shopOrderId}/cancel` | Seller hủy trước khi bàn giao và hoàn tồn kho |
| `POST` | `/api/v1/shops/{shopId}/orders/{shopOrderId}/dispatch` | Bàn giao cho hãng đã cấu hình và tạo vận đơn nội bộ |
| `POST` | `/api/v1/shops/{shopId}/orders/{shopOrderId}/shipment-status` | Cập nhật tracking thủ công theo state machine |

Các thao tác đọc dùng quyền `shop.orders.read`; xử lý đơn dùng `shop.orders.process`; bàn giao và tracking dùng
`shop.shipping.update`. Khi một đơn shop đổi trạng thái, backend đồng bộ trạng thái/tổng tiền của đơn tổng,
ghi lịch sử và gửi thông báo cho buyer trong cùng transaction.

### Thu hộ và đối soát COD

| Method | Endpoint | Mô tả |
|---|---|---|
| `GET` | `/api/v1/shops/{shopId}/cod-payments` | Danh sách khoản COD, hỗ trợ lọc trạng thái |
| `GET` | `/api/v1/shops/{shopId}/cod-payments/{collectionId}` | Chi tiết khoản COD và toàn bộ audit event |
| `POST` | `/api/v1/shops/{shopId}/cod-payments/{collectionId}/collect` | Xác nhận đã thu đúng số tiền sau khi giao |
| `POST` | `/api/v1/shops/{shopId}/cod-payments/{collectionId}/fail` | Ghi nhận lần thu COD thất bại |
| `POST` | `/api/v1/shops/{shopId}/cod-payments/{collectionId}/reconcile` | Đối soát khoản đã thu |

COD được quản lý theo `shop_order`, phù hợp checkout có nhiều shop. Payment intent của đơn tổng chỉ chuyển `PAID`
khi mọi khoản COD chưa hủy đều ở `COLLECTED` hoặc `RECONCILED`. Các mutation dùng row lock, optimistic version,
reference idempotent và permission `shop.cod.manage`.

### Trả hàng và hoàn tiền COD

| Method | Endpoint | Mô tả |
|---|---|---|
| `POST` | `/api/v1/returns` | Buyer tạo yêu cầu và chọn dòng hàng/số lượng cần trả |
| `GET` | `/api/v1/returns` | Buyer xem danh sách yêu cầu trả hàng |
| `GET` | `/api/v1/returns/{returnId}` | Buyer xem chi tiết và lịch sử trạng thái |
| `POST` | `/api/v1/returns/{returnId}/cancel` | Buyer hủy yêu cầu còn chờ duyệt |
| `POST` | `/api/v1/returns/{returnId}/dispatch` | Buyer khai báo đơn vị và mã vận chuyển hàng trả |
| `GET` | `/api/v1/shops/{shopId}/returns` | Shop xem danh sách yêu cầu trả hàng |
| `GET` | `/api/v1/shops/{shopId}/returns/{returnId}` | Shop xem chi tiết yêu cầu |
| `POST` | `/api/v1/shops/{shopId}/returns/{returnId}/decision` | Shop duyệt hoặc từ chối |
| `POST` | `/api/v1/shops/{shopId}/returns/{returnId}/receive` | Shop xác nhận nhận hàng và hoàn tồn kho |
| `POST` | `/api/v1/shops/{shopId}/returns/{returnId}/manual-cod-refund` | Ghi nhận hoàn COD thủ công |

Luồng chuẩn là `REQUESTED -> APPROVED -> RETURNING -> RECEIVED -> REFUNDED`; buyer có thể hủy ở
`REQUESTED`, shop có thể từ chối thành `REJECTED`. Backend khóa dữ liệu khi thay đổi, kiểm tra tổng số lượng trả
qua nhiều yêu cầu, phân bổ số tiền hoàn theo dòng hàng và ghi audit event. Nhận hàng tạo movement `RETURN_IN`;
nếu toàn bộ dòng hàng đã được nhận trả thì đơn shop chuyển `RETURNED`.

Hoàn COD chỉ được ghi nhận sau khi khoản COD đã `COLLECTED` hoặc `RECONCILED`, đúng toàn bộ số tiền của yêu cầu
đã nhận và có mã tham chiếu duy nhất. Retry cùng số tiền/mã tham chiếu là idempotent. Xử lý return dùng quyền
`shop.returns.respond`; hoàn tiền dùng quyền `shop.refunds.manage`.

### Voucher và khuyến mãi theo shop

| Method | Endpoint | Mô tả |
|---|---|---|
| `POST` | `/api/v1/shops/{shopId}/vouchers` | Shop tạo voucher |
| `GET` | `/api/v1/shops/{shopId}/vouchers` | Danh sách voucher và phân trang |
| `GET` | `/api/v1/shops/{shopId}/vouchers/{voucherId}` | Chi tiết voucher |
| `PUT` | `/api/v1/shops/{shopId}/vouchers/{voucherId}` | Cập nhật bằng optimistic version |
| `POST` | `/api/v1/shops/{shopId}/vouchers/{voucherId}/activate` | Kích hoạt voucher |
| `POST` | `/api/v1/shops/{shopId}/vouchers/{voucherId}/deactivate` | Tạm ngưng voucher |
| `GET` | `/api/v1/vouchers/available` | Buyer xem voucher khả dụng của shop |

Voucher hỗ trợ giảm theo phần trăm hoặc số tiền cố định, áp dụng cho giá trị hàng hoặc phí vận chuyển, có giá trị
đơn tối thiểu, mức giảm tối đa, thời gian hiệu lực, tổng lượt và lượt trên mỗi buyer. Checkout nhận `voucherCodes`,
lưu quote bất biến và kiểm tra lại voucher bằng row lock khi đặt hàng. Mỗi shop dùng tối đa một voucher trong một
checkout. Hủy đơn hoặc đơn shop sẽ release redemption và trả lại lượt dùng.

### Báo cáo và tài chính shop

| Method | Endpoint | Mô tả |
|---|---|---|
| `GET` | `/api/v1/shops/{shopId}/reports/sales` | Doanh số, phí, refund, doanh thu ròng và chuỗi số liệu theo ngày |
| `GET` | `/api/v1/shops/{shopId}/reports/top-products` | Top sản phẩm theo doanh thu ròng |
| `GET` | `/api/v1/shops/{shopId}/reports/order-statuses` | Số đơn theo trạng thái |
| `GET` | `/api/v1/shops/{shopId}/reports/finance.csv` | Xuất sổ cái trong kỳ, tối đa 50.000 dòng |
| `GET` | `/api/v1/shops/{shopId}/finance/account` | Số dư khả dụng, đang chờ payout và đã chi |
| `GET` | `/api/v1/shops/{shopId}/finance/transactions` | Sổ cái tài chính phân trang, có lọc loại bút toán |
| `GET` | `/api/v1/shops/{shopId}/finance/settlements` | Settlement bất biến theo đơn shop |
| `POST` | `/api/v1/shops/{shopId}/finance/payouts` | Yêu cầu rút tiền bằng `Idempotency-Key` |
| `GET` | `/api/v1/shops/{shopId}/finance/payouts` | Danh sách payout của shop |
| `POST` | `/api/v1/shops/{shopId}/finance/payouts/{payoutId}/cancel` | Hủy payout còn `REQUESTED` và hoàn tiền đang giữ |
| `GET` | `/api/v1/admin/finance/payouts` | Admin tra cứu hàng đợi payout |
| `POST` | `/api/v1/admin/finance/payouts/{payoutId}/approve` | Duyệt payout |
| `POST` | `/api/v1/admin/finance/payouts/{payoutId}/reject` | Từ chối và giải phóng tiền đang giữ |
| `POST` | `/api/v1/admin/finance/payouts/{payoutId}/paid` | Xác nhận đã chi bằng mã tham chiếu duy nhất |
| `GET` | `/api/v1/admin/finance/shops/{shopId}/settings` | Đọc cấu hình phí và version hiện tại |
| `PUT` | `/api/v1/admin/finance/shops/{shopId}/settings` | Cấu hình phí sàn và mức payout tối thiểu |

Doanh thu chỉ được ghi nhận khi COD đã `RECONCILED`; mức phí được snapshot theo từng đơn và không bị tính lại
khi cấu hình thay đổi. Hoàn tiền ghi bút toán âm và đảo phí theo tỷ lệ, lần hoàn cuối xử lý toàn bộ phần làm tròn.
Yêu cầu payout giữ tiền ngay khi tạo, sau đó đi theo `REQUESTED -> APPROVED -> PAID`; từ chối hoặc hủy sẽ trả lại
số dư khả dụng. Ledger, settlement và lịch sử payout không có API xóa để bảo toàn audit trail.

### Đánh giá sản phẩm

| Method | Endpoint | Mô tả |
|---|---|---|
| `GET` | `/api/v1/products/{productId}/reviews` | Danh sách công khai, số lượng và điểm trung bình |
| `GET` | `/api/v1/shops/{shopId}/reviews` | Đánh giá toàn shop, phân trang và lọc theo số sao |
| `POST` | `/api/v1/order-items/{orderItemId}/review` | Buyer đánh giá một dòng hàng đã giao, mỗi dòng một lần |
| `PUT` | `/api/v1/reviews/{reviewId}` | Buyer cập nhật đánh giá của chính mình |
| `PUT` | `/api/v1/shops/{shopId}/reviews/{reviewId}/reply` | Shop phản hồi đánh giá và thông báo buyer |

### Thông báo

| Method | Endpoint | Mô tả |
|---|---|---|
| `GET` | `/api/v1/notifications` | Xem thông báo, hỗ trợ lọc chưa đọc |
| `GET` | `/api/v1/notifications/unread-count` | Đếm thông báo chưa đọc |
| `PATCH` | `/api/v1/notifications/{id}/read` | Đánh dấu một thông báo đã đọc |
| `POST` | `/api/v1/notifications/read-all` | Đánh dấu tất cả đã đọc |

Access token được gửi qua header:

```http
Authorization: Bearer <access-token>
```

Refresh token hiện được gửi trong JSON body. API chưa sử dụng cookie authentication và không tạo HTTP session.

## Chính sách xác thực

- Mật khẩu được băm bằng BCrypt với cost 12.
- Access token dùng JWT HS256 và mặc định hết hạn sau 15 phút.
- Refresh token là token ngẫu nhiên, được lưu trong database dưới dạng SHA-256.
- Refresh token được thay mới sau mỗi lần refresh và không thể tái sử dụng token cũ.
- Logout thu hồi refresh session và đưa `jti` của access token hiện tại vào denylist đến khi token hết hạn.
- Tài khoản phải ở trạng thái `ACTIVE` khi sử dụng access token.
- Tài khoản chưa xác minh email hiện vẫn có thể đăng nhập.
- CORS mặc định không cho phép origin nào nếu `CORS_ALLOWED_ORIGINS` để trống.

## Chạy test

Unit test và security test không yêu cầu kết nối database:

```powershell
.\mvnw.cmd test
.\mvnw.cmd verify
```

Integration test PostgreSQL chỉ chạy khi cung cấp đầy đủ biến môi trường cho một database test độc lập:

```powershell
$env:FC_RUN_POSTGRES_TESTS = 'ISOLATED_DATABASE_ONLY'
$env:TEST_DB_HOST = '<test-host>'
$env:TEST_DB_NAME = '<test-database>'
$env:TEST_DB_USERNAME = '<test-user>'
$env:TEST_DB_PASSWORD = '<test-password>'
.\mvnw.cmd '-Dtest=FashionCommerceBackendApplicationTests' test
```

Không dùng database production cho integration test. Bộ test có thể áp dụng toàn bộ migration và tạo dữ liệu kiểm thử.

## Chưa triển khai

- OAuth, đăng nhập mạng xã hội và 2FA.
- Callback và đối soát thực tế cho MoMo, ZaloPay và VNPay.
- Tự động tạo vận đơn/nhận webhook từ hãng vận chuyển; hiện tracking do shop cập nhật thủ công.

## Lưu ý bảo mật

- Không ghi password, token hoặc dữ liệu nhạy cảm vào log.
- Không bật Hibernate bind-parameter logging trên môi trường thật.
- Nếu chuyển refresh token sang HttpOnly cookie, cần thiết kế lại chính sách CSRF và SameSite trước khi bật cookie authentication.
- Luôn kiểm tra endpoint database trước khi bật Flyway hoặc chạy integration test.
