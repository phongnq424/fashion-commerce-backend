# Vận chuyển và COD: bây giờ bạn nên làm gì?

**Muốn thử giao diện ngay: làm phần A.** Dùng dữ liệu giả, không cần token GHN, Java hay migration database.

**Muốn chạy với backend Spring Boot và database dự án: làm phần B.** Cần cập nhật database và quyền bằng Flyway. Các migration mới chưa được kiểm chứng trên PostgreSQL trong lần kiểm thử vừa rồi, nên cần thử trên database phát triển riêng trước.

**Sau khi Mock chạy ổn, muốn kết nối GHN: làm phần C.** Chỉ dùng GHN Staging, tức môi trường thử nghiệm.

| Chế độ | Ý nghĩa | Cần token GHN? | Cộng số dư rút tiền? |
| --- | --- | --- | --- |
| `MOCK` | Hãng giả lập trong ứng dụng; vận hành bấm mô phỏng trạng thái | Không | Không |
| `MANUAL` | Nhập mã vận đơn bằng tay; vận hành ghi nhận sự kiện mô phỏng | Không | Không |
| `GHN_STAGING` | Gọi hệ thống thử nghiệm của GHN | Có, token Staging | Không |

Cả ba chỉ ghi nhận **quyết toán mô phỏng**. Không cần mua dịch vụ, nạp tiền hay tạo đơn giao hàng thật để thử.

## A. Thử ngay bằng dữ liệu giả

### A1. Khởi động

Nếu Spring Boot đang chạy ở cổng 8080, dừng bằng `Ctrl+C` trong terminal đã mở backend. Nếu web/admin đang chạy ở 5173/5174, dừng các terminal đó để lệnh demo khởi động ba chương trình cùng lúc.

Mở terminal PowerShell:

```powershell
cd D:\fashion-commerce\fashion-commerce-frontend
npm.cmd run demo
```

Giữ terminal mở. Các địa chỉ:

- Web mua sắm và quản lý shop: http://localhost:5173
- Trang quản trị: http://localhost:5174
- API giả: http://localhost:8080

**Lấy đúng tài khoản demo và mật khẩu:** mở http://localhost:8080/api/v1/__mock/accounts. Đây là danh sách tài khoản giả của mock server; có thể dùng thanh chọn tài khoản demo trên giao diện. Tài khoản bạn đăng ký trong database Spring Boot không tự xuất hiện ở đây.

Nếu danh sách tài khoản không mở được hoặc lệnh demo báo đang dùng backend thật, kiểm tra lại cổng 8080. Script demo dùng backend đang có trên cổng này; nó không tự thay Spring Boot bằng API giả.

### A2. Thử một đơn từ lúc đặt đến lúc quyết toán

1. **Khách mua** đăng nhập web 5173, đặt đơn mới và chọn **COD** — trả tiền khi nhận hàng. Dùng đơn mới để dễ theo dõi.
2. **Chủ shop** đăng nhập 5173, vào quản lý shop → Đơn hàng → đơn vừa đặt. Xác nhận đơn và đánh dấu chuẩn bị hàng xong.
3. Tại yêu cầu vận chuyển, chọn **MOCK / Giả lập** và hãng đã bật cho shop. Nhập kiện ví dụ **500 gram**, dài **25 cm**, rộng **20 cm**, cao **10 cm**. Lấy báo giá rồi tạo yêu cầu vận chuyển. Hệ thống tạo mã vận đơn giả; shop không tự xác nhận đã giao được.
4. **Admin** đăng nhập 5174, mở http://localhost:5174/shipping. Chọn vận đơn vừa tạo; mô phỏng **Đã lấy hàng → Đang vận chuyển → Đang giao tới khách → Đã giao**.
5. Quay lại tài khoản **khách mua**, mở đơn đó. Đơn là **Đã giao**, chưa phải **Hoàn tất**. Bấm **Đã nhận được hàng**. Chỉ người mua đơn đó mới xác nhận được.
6. **Admin có quyền tài chính** mở http://localhost:5174/cod, tìm khoản COD của đơn và đối soát. Trong bản thử dùng mã tham chiếu giả như `DS-DEMO-001`. Đối soát là ghi nhận đã kiểm tra khoản thu hộ; chưa cộng số dư shop.
7. Mở http://localhost:5174/settlements và chạy kiểm tra điều kiện quyết toán. Khi đơn đã giao, khách xác nhận, COD đối soát và không còn khiếu nại đang mở, xuất hiện **một bản ghi giải ngân** và số dư khả dụng của shop tăng thêm doanh thu đơn trừ phí sàn. Chạy lại không tạo thêm bản ghi và không cộng tiền lần nữa.

Để thử giữ quyết toán: trước bước 7, cho shop báo sai lệch vận chuyển. Hệ thống giữ quyết toán tới khi vận hành xử lý báo cáo tại http://localhost:5174/shipping-disputes.

Nếu khách không xác nhận nhận hàng, hệ thống chờ hết thời hạn khiếu nại và không còn yêu cầu trả hàng/báo sai lệch đang mở. Muốn thử nhanh, đặt biến sau trước khi chạy demo:

```powershell
$env:MOCK_CLAIM_WINDOW_SECONDS='120'
npm.cmd run demo
```

`120` là 2 phút, chỉ phục vụ demo.

## B. Chạy với backend Spring Boot và database dự án

Phần A dùng API giả nên không chứng minh migration chạy được trên PostgreSQL. Phần này mới kiểm tra cùng database phát triển.

### B1. Chuẩn bị cấu hình

Giữ `.env` hiện có trong backend, không chép đè bằng `.env.example`. Chưa có file thì mới sao chép mẫu và điền các cấu hình database/JWT/Redis như dự án đang dùng.

Trước hết dùng database phát triển riêng để kiểm tra migration:

| Migration | Thay đổi |
| --- | --- |
| V28 | Thêm dữ liệu vận chuyển thử nghiệm, nơi lưu sự kiện chống trùng, báo sai lệch và quyền mới |
| V29 | Tách giao hàng, hoàn tất đơn, COD và quyết toán; bổ sung quyền |
| V30 | Khóa quyết toán Manual vào mô phỏng như Mock và GHN Staging |

Không cần xóa database, sửa migration cũ hay chạy `Flyway repair`. Nếu có lỗi migration, đọc lỗi trước khi thay đổi lịch sử Flyway.

Trong `.env`, để chạy Mock với backend Spring Boot:

```dotenv
DB_MIGRATIONS_ENABLED=true
GHN_STAGING_TOKEN=
GHN_STAGING_SHOP_ID=
GHN_STAGING_WEBHOOK_SECRET=
GHN_STAGING_POLL_ENABLED=false
APP_SCHEDULING_ENABLED=true
SETTLEMENT_RELEASE_POLL_MS=60000
SETTLEMENT_CLAIM_WINDOW_OVERRIDE=
```

`DB_MIGRATIONS_ENABLED=true` cho phép Flyway cập nhật database đã cấu hình khi backend khởi động. Kiểm tra database đích trước khi chạy. Thời hạn khiếu nại mặc định lấy từ cài đặt shop; để thử nhanh có thể đặt `SETTLEMENT_CLAIM_WINDOW_OVERRIDE=PT2M` — 2 phút.

### B2. Mở ba terminal

Terminal backend:

```powershell
cd D:\fashion-commerce\fashion-commerce-backend
.\mvnw.cmd spring-boot:run
```

Terminal web:

```powershell
cd D:\fashion-commerce\fashion-commerce-frontend
npm.cmd run dev
```

Terminal admin:

```powershell
cd D:\fashion-commerce\fashion-commerce-frontend
npm.cmd run dev:admin
```

Ở cách này không chạy thêm `npm.cmd run mock`. Dùng tài khoản trong database Spring Boot của bạn, không dùng tài khoản giả ở phần A.

### B3. Kiểm tra quyền rồi thử đơn

Đăng xuất và đăng nhập lại sau migration để giao diện tải quyền mới. Dùng màn hình tài khoản/vai trò hiện có để cấp quyền cho nhân viên.

| Người thao tác | Vai trò/quyền | Công việc |
| --- | --- | --- |
| Chủ shop, nhân viên shop | `shop.shipping.request`, `shop.shipping.dispute`, `shop.cod.read` | Chuẩn bị hàng, báo giá, yêu cầu vận chuyển, xem COD, báo sai lệch |
| Vận hành | `PLATFORM_OPERATIONS`; quyền `platform.shipping.operate`, `platform.cod.collect` | Mô phỏng Mock/Manual, xem tracking, xử lý sai lệch, ghi chứng từ thu COD |
| Tài chính | `PLATFORM_FINANCE_OPERATOR`; quyền `platform.cod.reconcile`, `platform.settlement.read` | Đối soát và xem quyết toán |
| Admin hệ thống | `PLATFORM_ADMIN` | Có quyền nền tảng mới theo cơ chế cấp quyền admin hiện có |
| Người mua | `order.confirm_received_own` | Xác nhận nhận hàng của chính mình |

**Shop không còn tự xác nhận đã giao, đã thu COD hoặc đã đối soát.** Đây là thay đổi chủ ý.

Làm lại các bước A2 với chế độ **MOCK**. Shop cần địa chỉ lấy hàng đang hoạt động và đã bật hãng vận chuyển. Nếu danh sách hãng trống, kiểm tra cấu hình shop.

## C. Kết nối GHN Staging sau khi Mock chạy ổn

### C1. Lấy thông tin thử nghiệm

1. Đăng nhập https://developer.ghn.dev/vi — cổng Staging. Không chuyển sang Production.
2. Lấy token ở phần quản lý token và **ShopId Staging**.
3. Điền `.env` backend rồi khởi động lại Spring Boot:

```dotenv
GHN_STAGING_TOKEN=<token Staging của bạn>
GHN_STAGING_SHOP_ID=<ShopId Staging của bạn>
GHN_STAGING_POLL_ENABLED=false
```

Thay phần `<...>` bằng thông tin của bạn. Token chỉ ở backend, không đưa vào frontend hoặc commit vào Git. Đây là tài khoản vận chuyển của nền tảng; kiện hàng của từng shop có thông tin lấy hàng riêng.

### C2. Báo giá và tạo vận đơn thử

Tạo đơn COD mới, cho shop chuẩn bị hàng xong. Chọn hãng **GHN**, chế độ **GHN Staging**. Điền cân nặng, kích thước và mã địa chỉ GHN phù hợp: mã quận/phường cũ hoặc mã phường mới mà form hỗ trợ. Mã địa chỉ nội bộ không mặc nhiên là mã GHN.

Lấy báo giá trước rồi tạo vận đơn thử. Khi thành công, mã vận đơn GHN Staging trả về được lưu cùng đơn shop. Phí báo giá không tự sửa lại phí ship khách đã chấp nhận lúc đặt đơn.

Code cố định host `dev-online-gateway.ghn.vn`, không có tùy chọn đổi sang Production. Token, ShopId, địa chỉ và kết quả tạo đơn Staging còn cần kiểm tra bằng tài khoản của bạn; lần kiểm thử vừa rồi chưa gọi GHN trực tiếp.

### C3. Xem trạng thái vận chuyển

Cách dễ nhất trên localhost: admin mở chi tiết vận đơn và bấm đồng bộ GHN. Muốn tự kiểm tra định kỳ:

```dotenv
GHN_STAGING_POLL_ENABLED=true
GHN_STAGING_POLL_DELAY_MS=600000
```

`600000` là 10 phút. Cách này gọi API đọc trạng thái Staging theo lịch — gọi là **polling**. Không cần đưa localhost ra Internet. Admin không mô phỏng trạng thái của vận đơn GHN; mô phỏng dành cho Mock/Manual.

**Webhook** là cách GHN chủ động gửi trạng thái về backend. Chỉ cấu hình khi đã có địa chỉ HTTPS thử nghiệm miễn phí truy cập được từ Internet; GHN không gọi trực tiếp localhost trên máy bạn.

```dotenv
GHN_STAGING_WEBHOOK_SECRET=<chuỗi bí mật ngẫu nhiên ít nhất 16 ký tự>
```

Trong cấu hình webhook GHN Staging, khai URL:

```text
https://<địa chỉ HTTPS thử nghiệm>/api/v1/shipping/webhooks/ghn-staging
```

Thêm header `X-FC-Webhook-Secret`, giá trị bằng `GHN_STAGING_WEBHOOK_SECRET`. Backend kiểm tra bí mật, ShopID và mã vận đơn; sự kiện lặp không ghi thêm lịch sử. Tài chính vẫn phải đối soát; sự kiện giao hàng không tự giải ngân.

## D. Code đang tổ chức thế nào?

`ShippingProvider` là giao diện chung cho báo giá, tạo vận đơn và đọc tracking. Ba adapter triển khai giao diện đó. GHN có thời gian chờ HTTP và chỉ trỏ tới Staging; Mock/Manual không gọi hãng bên ngoài.

Mỗi đơn của một shop có vận đơn và COD riêng. Một đơn mua nhiều shop có thể có nhiều vận đơn, không dùng chung một trạng thái COD cho tất cả shop.

```mermaid
flowchart LR
  A[Shop chuẩn bị hàng] --> B[Báo giá và yêu cầu vận chuyển]
  B --> C[Provider xác nhận đã giao]
  C --> D[Đơn Đã giao]
  C --> E[Ghi nhận khoản thu COD]
  E --> F[Tài chính đối soát]
  D --> G[Khách xác nhận hoặc hết hạn khiếu nại]
  G --> H[Đơn Hoàn tất]
  F --> I[Hệ thống kiểm tra điều kiện]
  H --> I
  I --> J[Quyết toán mô phỏng một lần]
```

Hệ thống lưu yêu cầu trước khi gọi GHN, gửi `client_order_code` cố định cho mỗi lần tạo vận đơn. Hết thời gian chờ thì giữ `UNCERTAIN` — chưa biết GHN đã nhận chưa; thử lại dùng cùng mã để chống trùng. Bị từ chối rõ ràng hoặc vận đơn đã hủy thì có thể mở lần yêu cầu mới.

Polling và webhook qua cùng bộ xử lý sự kiện. `shipping_event_inbox` lưu sự kiện để chống xử lý lặp; trạng thái cũ không đẩy lùi hành trình. Quyết toán chỉ được ghi khi đủ điều kiện và không còn trả hàng/báo sai lệch đang mở. Cả ba chế độ tạo bản ghi `LEDGER`: giải ngân **cộng doanh thu trừ phí sàn vào số dư khả dụng** của shop (app demo chỉ giao qua sandbox, nên không có luồng tiền thật nào khác). Bản ghi `SANDBOX_SIMULATED` cũ được job giải ngân cộng bù một lần rồi chuyển thành `LEDGER`.

## E. Kiểm thử và giới hạn hiện tại

Xem [báo cáo kiểm thử bằng tiếng Việt](SHIPPING_VERIFICATION.md). Các lệnh sau dùng khi cần kiểm tra code, không bắt buộc để xem demo phần A:

```powershell
# Trong thư mục backend
.\mvnw.cmd test

# Trong thư mục frontend
npm.cmd test
npm.cmd run build
npm.cmd run lint
```

Muốn chạy các ca PostgreSQL cần database kiểm thử riêng và biến `FC_RUN_POSTGRES_TESTS=ISOLATED_DATABASE_ONLY`, `TEST_DB_HOST`, `TEST_DB_NAME`, `TEST_DB_USERNAME`, `TEST_DB_PASSWORD`. Bộ kiểm thử hiện yêu cầu TLS và từ chối endpoint database ứng dụng đang dùng. Chưa cấu hình thì các ca này bỏ qua; unit test đạt không chứng minh migration chạy thành công.

Tài liệu GHN đã đối chiếu:

- [Tổng quan và Staging](https://developer.ghn.dev/vi/docs/getting-started/overview)
- [Lấy token](https://developer.ghn.dev/vi/docs/token/get-token)
- [Tính phí](https://developer.ghn.dev/vi/docs/order/calculate-fee)
- [Tạo đơn và chống trùng](https://developer.ghn.dev/vi/docs/order/create)
- [Thông tin vận đơn](https://developer.ghn.dev/vi/docs/order/info)
- [Webhook trạng thái](https://developer.ghn.dev/vi/docs/webhook/callback-order-status)
- [Trạng thái GHN](https://developer.ghn.dev/vi/docs/master-data/order-status)
