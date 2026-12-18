# Thanh toán VietQR tự động bằng SePay

**Chế độ đang chọn: SANDBOX (SePay Test mode).** Làm theo mục 3–5 để cấu hình và demo bằng giao dịch mô phỏng. Không cần liên kết tài khoản ngân hàng thật cho các bước này.

Ngày 19/12/2026 đã thêm cấu hình Sandbox vào backend `.env` và tạo sẵn `SEPAY_TEST_WEBHOOK_SECRET`. Bạn còn cần tạo tài khoản ngân hàng Test, điền ba trường ngân hàng và đăng ký webhook Test bên SePay. Chưa khởi động lại backend hay chạy migration trong lần chuyển cấu hình này.

## 1. Bạn cần chuẩn bị gì?

Code dùng **ảnh VietQR + webhook ngân hàng của SePay**, không dùng API VietQR.vn và không dùng cổng thẻ SePay Payment Gateway. Vì vậy bạn không phải lấy username/password VietQR.vn, merchant ID, OAuth token hay đưa API key vào frontend.

Bạn cần:

1. Tài khoản tại https://my.sepay.vn.
2. Tài khoản ngân hàng tạo trong **SePay Test mode**, dùng làm nguồn giao dịch mô phỏng. Chỉ nhập số tài khoản vào app không đủ: bạn phải cấu hình webhook Test để SePay báo giao dịch về backend.
3. Khi chạy local, chọn **Nhận qua SePay CLI** trong form webhook: không cần URL công khai hay tunnel. CLI chuyển sự kiện về `http://localhost:8080/api/v1/integrations/sepay/test/webhook`. Chỉ khi chọn **Gửi tới URL của tôi** mới cần URL truy cập được từ Internet, trỏ tới backend, không phải Vite 5173/5174.
4. Backend có **V35 và V36**. V35 giữ đúng nội dung đã áp dụng, checksum `209406889`. V36 bổ sung độ dài mã SePay, fingerprint webhook, liên kết hoàn trả và quyền tài chính. Khi bạn chạy backend, Flyway áp dụng migration mới còn thiếu; không cần xóa database hoặc sửa Flyway history.

Test mode có hạn mức riêng trên tài khoản SePay và tách dữ liệu với Live. Hướng dẫn này dùng Test mode để thử luồng, không chuyển tiền thật. [Hướng dẫn Test mode chính thức](https://developer.sepay.vn/vi/sepay-webhooks/test-mode/bat-dau-nhanh).

## 2. Luồng trong app sau khi cấu hình

1. Khách chọn sản phẩm, địa chỉ, chọn **Chuyển khoản VietQR**, bấm đặt hàng.
2. Backend tạo đơn `PENDING_PAYMENT`, giữ tồn kho và tạo mã chuyển khoản riêng dạng `FC` + 20 ký tự chữ/số. Một giỏ nhiều shop vẫn thanh toán **một lần bằng tổng tiền**; mỗi shop có đơn con riêng.
3. Khách thấy QR, số tiền, số tài khoản, nội dung, đồng hồ đếm ngược **10 phút**. Thời hạn do backend lưu; tải lại không được cộng thêm thời gian.
4. Bạn sao chép số tiền và nội dung đang hiện trên app, sang **SePay Test mode → Mô phỏng giao dịch**, tạo giao dịch **Tiền vào** cho đúng tài khoản Test. Không quét QR để chuyển tiền thật.
5. SePay gửi webhook Test có chữ ký HMAC đến backend. App không tự giả trạng thái đã thanh toán.
6. Backend xác minh chữ ký, tài khoản, môi trường, mã đơn trong nội dung, số tiền, trạng thái đơn, thời hạn và tồn kho. Ghi nhận giao dịch trong cùng transaction với chốt tồn kho và chuyển trạng thái.
7. Khi hợp lệ: payment `PAID`, đơn tổng `CONFIRMED`, đơn từng shop `PENDING_CONFIRMATION`. Gửi thông báo cho khách và chủ shop. QR không tự bỏ qua bước shop xác nhận, kể cả shop bật tự nhận đơn COD.
8. Trang QR kiểm tra trạng thái mỗi **5 giây**; khi backend trả `PAID`, trang tải lại đơn và hiển thị thành công. Khách không cần gửi ảnh biên lai hay bấm “tôi đã thanh toán”.
9. Shop xác nhận, chuẩn bị, tạo vận đơn. Đơn trả trước có **tiền thu COD = 0**; không đối soát thu hộ lần nữa.
10. Hệ thống xét giải ngân riêng từng shop sau khi giao hàng, hoàn tất và hết hạn khiếu nại/khách xác nhận nhận hàng hợp lệ, không còn trả hàng/tranh chấp/vụ việc QR mở. Trong bản demo này, **SePay Test vẫn cộng doanh thu sau phí vào số dư shop trong app**, giống COD demo, để thử tiếp yêu cầu rút tiền. Mỗi đơn chỉ ghi giải ngân một lần.

Giải ngân vào sổ số dư của shop và chuyển khoản ngân hàng cho shop là hai việc riêng. Tích hợp này tự xác nhận **tiền khách trả**; không tự chuyển tiền hoàn khách hoặc tiền rút của shop.

## 3. Cấu hình trên SePay — Sandbox

### Bước 1: Bật Test mode và tạo tài khoản ngân hàng Test

1. Đăng nhập https://my.sepay.vn.
2. Bật **Test mode** ở sidebar. Kiểm tra đầu trang có banner Test mode.
3. Vẫn trong Test mode, vào **Tài khoản ngân hàng → Thêm mới** để tạo tài khoản Test.
4. Ghi lại mã ngân hàng, số tài khoản Test và tên chủ tài khoản để điền `.env` ở mục 4. Đây là dữ liệu Test, không yêu cầu đăng nhập ngân hàng thật.

**Để demo luồng hiện tại, chọn MBBank Test, loại Cá nhân, nhận tiền vào tài khoản chính.** App khớp tài khoản nhận tiền và mã FC trong nội dung; hướng dẫn này không dùng VA. Nếu tài khoản Vietcombank bị mờ ở bước chọn webhook và có dòng “Ngân hàng chỉ hỗ trợ VA nhưng chưa có tài khoản ảo”, hãy tạo tài khoản MBBank Test rồi chọn tài khoản mới trong webhook. Không điền tài khoản Vietcombank bị khóa chọn vào `.env` cho kịch bản này. [Ngân hàng hỗ trợ nhận tiền tài khoản chính/VA](https://developer.sepay.vn/vi/sepay-webhooks/tai-khoan-ngan-hang).

### Bước 2: Cấu hình mã thanh toán

Vào **Cấu hình Công ty → Cấu hình chung → Cấu trúc mã thanh toán**:

- Bật nhận diện mã.
- Thêm tiền tố **FC**.
- Độ dài hậu tố tối thiểu: **20**.
- Độ dài hậu tố tối đa: **20**.
- Loại ký tự: **Số và chữ**.
- Bật mẫu vừa tạo.

Backend cũng tự tìm mã trong nội dung nếu `code` từ SePay rỗng. Nội dung có nhiều mã đơn khác nhau phải kiểm tra thủ công; không tự chọn một mã để trả tiền.

### Bước 3: Tạo webhook Test

Giữ **Test mode đang bật**, vào **Tích hợp → Webhooks → Thêm webhook**. Webhook tạo ở Live không nhận giao dịch Test.

| Trường trên SePay | Giá trị cần nhập |
| --- | --- |
| Tên | Fashion Commerce - Sandbox |
| Cách nhận sự kiện | **Nhận qua SePay CLI** khi backend đang chạy local |
| URL | Ô này ẩn khi chọn CLI; không cần nhập |
| Loại sự kiện | **Có tiền vào** |
| Content-Type | **application/json** |
| Tài khoản áp dụng | Chỉ tài khoản ngân hàng Test vừa tạo |
| Bộ lọc mã | Ban đầu không bắt buộc lọc, không bỏ giao dịch không có mã để vẫn ghi nhận khoản chuyển sai |
| Xác thực | **HMAC-SHA256** |
| Secret Key | Sao chép giá trị `SEPAY_TEST_WEBHOOK_SECRET` đã tạo sẵn trong backend `.env` |
| Tự gửi lại khi server trả lỗi | **Bật** |
| Trạng thái | **Hoạt động** |

Ở bước Cơ bản, tên `Fashion Commerce - Test QR` cũng dùng được; giữ **Tiền vào**, **JSON**, bật **Tự động gửi lại khi server trả lỗi**, bấm **Tiếp theo**. Ở bước Tài khoản chọn đúng tài khoản Test đã tạo. Ở bước Bảo mật chọn HMAC và sao chép khóa như bảng trên.

### Bước 4: Chuyển webhook về backend bằng SePay CLI

Sau khi bấm tạo webhook, SePay hiện lệnh `sepay webhook listen` kèm mã webhook của bạn. Sao chép lệnh đó, giữ mã webhook, đổi đích chuyển tiếp thành endpoint backend:

```text
sepay webhook listen --env sandbox --webhook MA_WEBHOOK_SEPAY_HIEN --forward http://localhost:8080/api/v1/integrations/sepay/test/webhook
```

`MA_WEBHOOK_SEPAY_HIEN` là chỗ thay bằng mã SePay vừa cấp, không nhập nguyên chuỗi mẫu. Nếu backend dùng cổng khác 8080 thì thay đúng cổng backend. Giữ terminal CLI đang chạy khi mô phỏng giao dịch. Backend phải đang chạy và đã nhận `.env` Sandbox để xử lý sự kiện.

Nếu chưa có CLI, cài theo [hướng dẫn chính thức cho Windows/npm](https://developer.sepay.vn/vi/agents/cli/cai-dat) và chạy `sepay login` để đăng nhập bằng tài khoản SePay của bạn. CLI giữ nguyên body/header webhook, nên backend vẫn kiểm tra HMAC bình thường. [Nhận webhook trên localhost bằng CLI](https://developer.sepay.vn/vi/agents/cli/webhook-listen).

Nếu muốn dùng **Gửi tới URL của tôi** thay cho CLI, nhập URL công khai `https://BACKEND-CUA-BAN/api/v1/integrations/sepay/test/webhook`. Không nhập `localhost` trực tiếp vào ô URL gửi từ SePay.

Không chọn “Không xác thực” hoặc “API Key”: endpoint này kiểm tra chữ ký HMAC, không đọc `Authorization: Apikey ...`. Dữ liệu được ký theo `timestamp.raw_body`, kiểm tra khoảng lệch 5 phút. Giữ đồng hồ hệ điều hành/backend chính xác. Endpoint trả HTTP **201**, JSON `{"success":true}` sau khi transaction xử lý thành công.

Khóa Test đã tạo sẵn trong `.env`, bạn chỉ cần sao chép vào Secret Key trên SePay. Nếu tự cấu hình từ đầu và chưa có khóa, có thể tạo khóa 64 ký tự trong PowerShell:

```powershell
([guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N'))
```

Nếu tự tạo lại khóa, cập nhật cùng một giá trị ở webhook Test và `SEPAY_TEST_WEBHOOK_SECRET`. Không gửi khóa vào chat hoặc commit Git. Khóa Live phải khác khóa Test nếu sau này dùng cả hai.

## 4. Điền backend `.env`

Mở `fashion-commerce-backend/.env`. Block SePay đã được thêm sẵn, **sửa các dòng đang có, không thêm block trùng**. Giữ cấu hình database, mail, JWT, Cloudinary và giữ nguyên khóa Test đã tạo. Ba dòng ngân hàng còn trống cần lấy từ tài khoản Test ở mục 3. Block bên dưới chỉ để đối chiếu, không chép giá trị khóa mẫu đè lên khóa thật.

```dotenv
SEPAY_ENABLED=true
SEPAY_ENVIRONMENT=SANDBOX
SEPAY_BANK_CODE=MBBank
SEPAY_BANK_ACCOUNT=SO_TAI_KHOAN_TEST_TREN_SEPAY
SEPAY_ACCOUNT_NAME=TEN CHU TAI KHOAN TEST
SEPAY_TEST_WEBHOOK_SECRET=GIU_NGUYEN_KHOA_TEST_DA_TAO_TRONG_ENV
SEPAY_LIVE_WEBHOOK_SECRET=
SEPAY_PAYMENT_TTL=10m
VIETQR_EXPIRY_POLL_MS=15000
APP_SCHEDULING_ENABLED=true
```

- `SEPAY_BANK_CODE`: mã ngắn của ngân hàng theo https://vietqr.app/banks.json. Ví dụ `MBBank`, `Vietcombank`. Dùng đúng mã được hỗ trợ, không nhập tên tự nghĩ.
- `SEPAY_BANK_ACCOUNT`: chỉ số, giữ cả số 0 ở đầu; đúng tài khoản Test vừa tạo và chọn trên webhook Test.
- `SEPAY_ACCOUNT_NAME`: tên chủ tài khoản để khách đối chiếu, nên viết hoa không dấu. Nhập trực tiếp không cần dấu nháy; Spring đang đọc `.env` theo định dạng properties.
- `SEPAY_TEST_WEBHOOK_SECRET`: khóa đã tạo sẵn, sao chép chính giá trị này vào Secret Key của webhook Test. Không phải mật khẩu ngân hàng, token API, số tài khoản hay mật khẩu SePay.
- `SEPAY_LIVE_WEBHOOK_SECRET`: để trống khi chỉ dùng Sandbox.
- `SEPAY_PAYMENT_TTL`: mặc định `10m`; có thể chỉnh trong khoảng `1m`–`30m`. Chỉ áp dụng cho đơn mới.
- `VIETQR_EXPIRY_POLL_MS`: 15000 = mỗi 15 giây kiểm tra đơn quá hạn. Trang kiểm tra trạng thái cũng kích hoạt xử lý quá hạn cho đơn đó.
- Không cần thêm biến `VITE_*`, không đưa bất kỳ khóa bí mật nào vào frontend.

Lưu `.env`, sau đó **bạn khởi động lại backend theo cách đang dùng** để nhận cấu hình và Flyway áp dụng V36 nếu database đã có V35. Database mới sẽ áp dụng lần lượt V35 rồi V36. Backend và frontend phải cùng phiên bản mới này. Với CLI, giữ tiến trình `webhook listen` chuyển tiếp tới đúng cổng backend; không cần public URL trong `.env`. Với cách gửi tới URL công khai, nếu URL đổi thì sửa URL webhook trên SePay.

File cấu hình ứng dụng mặc định `SEPAY_ENABLED=false`, `SANDBOX`. Trong `.env` của workspace này đã đặt `SEPAY_ENABLED=true`, `SEPAY_ENVIRONMENT=SANDBOX`. Phương thức QR chỉ sẵn sàng sau khi điền đầy đủ ba trường ngân hàng Test; lần chuyển cấu hình này chưa restart backend.

## 5. Demo trên app sau khi cấu hình xong

Dùng **Test mode của SePay**, không phải nút giả thanh toán trong frontend:

1. Hoàn thành cấu hình ở mục 3–4 rồi khởi động lại backend khi bạn sẵn sàng.
2. Tài khoản khách trên app: đặt đơn, chọn **Chuyển khoản VietQR**. Kiểm tra QR có cảnh báo môi trường thử nghiệm và đồng hồ 10 phút.
3. Sao chép đúng số tiền và nội dung đang hiển thị. Không quét bằng app ngân hàng để chuyển tiền thật.
4. Giữ CLI nhận webhook đang chạy. SePay Test mode → **Mô phỏng giao dịch** → chọn đúng tài khoản Test, tiền vào, đúng số tiền và nội dung. SePay ký bằng khóa Test, CLI chuyển webhook về backend.
5. Quay lại app: chờ lần kiểm tra tiếp theo, khoảng 5 giây sau khi backend nhận webhook, thấy đã thanh toán và chờ shop xác nhận.
6. Tài khoản shop: xác nhận, chuẩn bị, tạo yêu cầu vận chuyển như bình thường. Không thu COD lần nữa.
7. Thử gửi lại cùng giao dịch trong lịch sử webhook: không trừ kho/thông báo/thu tiền lần hai.

### Demo tiếp tới giải ngân và rút tiền

1. Admin/vận hành mô phỏng vận chuyển đến **Đã giao** với vận đơn Mock/Manual, hoặc đồng bộ trạng thái giao thử của GHN Staging theo luồng vận chuyển hiện có.
2. Tài khoản khách mở đơn đã giao, bấm **Đã nhận hàng** để hoàn tất và kết thúc thời hạn khiếu nại ngay. Không cần đợi hết số ngày của shop.
3. Admin/tài chính vào **Giải ngân**, bấm **Chạy kiểm tra ngay**, hoặc chờ lịch kiểm tra tự động. Với đơn QR không cần thao tác đối soát COD.
4. Kiểm tra đơn có trạng thái giải ngân **Đã ghi vào số dư**, shop nhận thông báo và số dư khả dụng được tăng sau phí sàn/hoàn tiền.
5. Shop tạo yêu cầu rút tiền bằng số dư demo, tài chính duyệt và ghi nhận đã chi theo luồng đang có trong app. Tài khoản nhận tiền của shop và mức rút tối thiểu vẫn theo cấu hình nghiệp vụ hiện tại.

Đơn đã giải ngân chỉ ghi sổ một lần dù chạy lại kiểm tra. Các bản ghi QR cũ từng ở `SANDBOX_SIMULATED` cũng được job cộng vào số dư một lần. Đây là số dư và thao tác ghi nhận trong app; phần mềm không gọi API chuyển tiền ngân hàng cho shop.

**Không quét QR Test để chuyển tiền thật.** Ảnh QR vẫn mã hóa tài khoản ngân hàng; chế độ Test là cách ly sự kiện của ứng dụng và SePay, không phải tính năng khiến ngân hàng tự từ chối chuyển khoản. Backend tách URL/khóa Test và Live, lưu môi trường trên từng payment và chặn sự kiện Test thanh toán đơn Live. [Test mode SePay](https://developer.sepay.vn/vi/sepay-webhooks/test-mode/bat-dau-nhanh).

## 6. Hết hạn, chuyển sai, hủy và hoàn tiền

| Tình huống | App xử lý |
| --- | --- |
| Chưa trả tiền sau 10 phút | Hủy đơn, trả lượng hàng đang giữ về kho, giải phóng voucher; không gia hạn khi tải lại |
| Khách chuyển khoản sau hạn hoặc sau khi hủy | Không phục hồi đơn; tạo vụ việc cho tài chính kiểm tra/hoàn tiền |
| Thiếu/thừa tiền, sai tài khoản, sai nội dung | Không đánh dấu PAID; lưu vụ việc. Không tự cộng dồn nhiều lần chuyển nhỏ |
| Ngân hàng tự thêm chữ vào nội dung | Vẫn chấp nhận khi trích được duy nhất đúng mã FC, đúng tài khoản và số tiền |
| Gửi lại cùng ID giao dịch | Trả thành công, không xử lý lại |
| ID đã dùng nhưng dữ kiện bị thay đổi | Từ chối, không ghi đè giao dịch cũ |
| Chuyển thêm lần nữa cho đơn đã PAID | Không trả tiền lần hai cho shop; tạo vụ việc kiểm tra khoản thừa |
| Khách/shop hủy sau khi đã PAID | Giữ lịch sử PAID, tạo khoản cần hoàn riêng từng đơn shop bị hủy |
| Khách trả hàng đơn QR | Khách khai tài khoản nhận hoàn; shop xử lý trả/nhận hàng; khi shop nhận hàng, tạo yêu cầu cho **tài chính sàn** hoàn tiền |

QR ngân hàng là ảnh có thể lưu lại. Hết giờ trong app **không vô hiệu hóa ảnh QR ở ngân hàng**. Vì vậy tiền đến muộn phải có quy trình kiểm tra. Hiện hệ thống dùng thời điểm webhook được xử lý để xét thời hạn; giao dịch đến backend trễ qua hạn cũng vào kiểm tra, không tự giao hàng.

Tài chính đăng nhập admin 5174, vào **Tài chính → Giao dịch VietQR**, cần quyền `platform.payment.reconcile`. V36 cấp quyền này cho `PLATFORM_ADMIN` và `PLATFORM_FINANCE_OPERATOR`; shop không có quyền này. Xác minh tài khoản nhận hoàn vẫn dùng quyền quản lý tài chính hiện có của admin.

- Tiền đến sai/muộn/trùng: đối chiếu ngân hàng, xử lý tiền thực tế ngoài app rồi ghi kết quả ít nhất 10 ký tự. Đóng vụ việc **không** đổi đơn thành PAID.
- Hủy đơn đã trả tiền/trả hàng QR đã nhận: khách cần có tài khoản hoàn tiền trong hồ sơ, tài chính xác minh ở mục **Tài khoản ngân hàng**. Mở vụ việc QR, kiểm tra số tiền/tài khoản, thực hiện chuyển khoản hoàn bên ngoài app, nhập **mã giao dịch hoàn tiền** và kết quả. App ghi phiếu hoàn tiền, đóng vụ việc; trả hàng chuyển REFUNDED. Không tự gọi API chuyển tiền.
- Đơn bị hủy cần hoàn nhưng khách chưa có tài khoản: hướng dẫn khách thêm tài khoản ở hồ sơ; tài chính xác minh rồi mở lại hộp xử lý để tải tài khoản.
- Với vụ việc Test: dùng tham chiếu hoàn tiền thử nghiệm. Khoản hoàn được tính vào quyết toán/số dư demo của shop theo luồng giải ngân hiện có.

## 7. Nếu chưa thấy hoạt động

| Biểu hiện | Kiểm tra |
| --- | --- |
| VietQR hiện chưa sẵn sàng | `SEPAY_ENABLED=true`, số tài khoản chỉ số, mã ngân hàng hợp lệ, khóa của đúng môi trường ít nhất 32 ký tự, backend đã restart |
| QR không hiện ảnh | Truy cập được `https://vietqr.app/img`, mã ngân hàng đúng, mạng/trình chặn nội dung không chặn ảnh. Không cần tạo đơn mới; tải lại cùng mã |
| Mô phỏng giao dịch rồi app vẫn chờ | CLI còn chạy không, `--webhook` có đúng mã vừa tạo, `--forward` có đúng cổng/path backend, tài khoản Test/số tiền/nội dung có đúng không. Với cách gửi URL, kiểm tra lịch sử webhook và URL công khai |
| HTTP 401 | HMAC Secret Key sai, chọn sai kiểu xác thực, chữ ký thiếu, đồng hồ lệch quá 5 phút, proxy sửa body |
| HTTP 503 | Khóa webhook của môi trường tương ứng chưa cấu hình |
| Backend báo checksum mismatch V35 (`209406889` / `-1297881039`) | Dùng V35 đã khôi phục checksum `209406889` cùng V36 bổ sung. Run lại backend; không xóa lịch sử Flyway hoặc repair checksum để che khác biệt |
| HTTP 409 khi phát lại | ID giao dịch cũ có dữ kiện khác; kiểm tra log SePay, không đổi ID để cố thanh toán lại |
| Backend ngừng hoạt động khi khách trả tiền | Khi khôi phục, phát lại webhook trong SePay; nếu đã quá hạn, xử lý trong Giao dịch VietQR |
| Không thấy giải ngân | Chưa giao/hoàn tất, khách chưa xác nhận nhận hàng và chưa hết hạn khiếu nại, hoặc còn trả hàng/tranh chấp/vụ việc QR mở. SePay Test không còn bị chặn ghi số dư trong bản demo |

Không log nội dung webhook đầy đủ, token hoặc khóa HMAC. Chỉ `.env.example` được commit; `.env` chứa giá trị thật phải được Git bỏ qua.

## 8. Phạm vi đã kiểm tra và còn cần bạn cấu hình

Các unit test chạy độc lập với app/database: ký HMAC đúng/sai, chống replay, tách Test/Live, mã đơn, chốt tồn, giao dịch trùng/sai/muộn, chặn shop xác nhận chưa trả tiền, ghi giải ngân demo một lần, hợp đồng API frontend và đồng hồ.

Kết quả lần kiểm tra 18/12/2026: **67 test backend đạt**, **24 test hợp đồng frontend đạt**; build web mua sắm và admin đều đạt. Lint các file thanh toán mới không có lỗi/cảnh báo; lint toàn frontend không có lỗi nhưng còn cảnh báo sẵn có. Build vẫn có cảnh báo kích thước bundle. Các kiểm tra này không chứng minh migration đã chạy được trên database thực tế hoặc ngân hàng đã liên kết.

Các lệnh kiểm tra đã dùng (không mở server):

```powershell
# Trong fashion-commerce-backend; dùng JDK 21 đã cài.
.\mvnw.cmd -o '-Daether.syncContext.named.factory=rwlock-local' '-Dtest=SePayPaymentTests,SePayWebhookAuthTests,SePayControllerTests,VietQrFinanceTests,PaymentStrategyTests,OrderServiceTests,ShopOrderServiceTests,SettlementReleaseServiceTests,ReturnServiceTests,AppliedMigrationChecksumTests' test

# Trong fashion-commerce-frontend; Node chạy test không tạo tiến trình con.
node --experimental-test-isolation=none --test src/services/contracts.test.js
node node_modules/vite/bin/vite.js build --configLoader native
node node_modules/vite/bin/vite.js build --config vite.admin.config.js --configLoader native
```

Lần chuyển Sandbox ngày 19/12/2026 đã cập nhật `.env`, tạo khóa Test và sửa hướng dẫn; sau đó sửa phần giải ngân để cộng số dư demo cho SePay Test như COD demo, bao gồm các bản ghi mô phỏng cũ. Đã kiểm tra `.env` được Git bỏ qua. Chưa xác minh tài khoản/webhook Test trên SePay của bạn; ba trường ngân hàng Test trong `.env` còn trống. Chưa chạy migration lên database hay khởi động app/tunnel. Bạn cần hoàn thành cấu hình ở mục 3–4 rồi demo theo mục 5.

Sau thay đổi giải ngân ngày 19/12/2026: **38 unit test liên quan giải ngân, số dư/rút tiền, hoàn tiền và tài chính QR đều đạt**, gồm giải ngân QR Test một lần và ghi số dư một lần cho các khoản mô phỏng QR cũ. Lệnh chạy (không mở app/database):

```powershell
.\mvnw.cmd -o '-Daether.syncContext.named.factory=rwlock-local' '-Dtest=SettlementReleaseServiceTests,ShopFinanceServiceTests,ShopFinanceRepositoryTests,VietQrFinanceTests,ReturnServiceTests' test
```

Khắc phục lỗi khởi động ngày 19/12/2026: đã khôi phục V35 đúng bản gốc/checksum trong log database (`209406889`), chuyển phần bổ sung SePay sang `V36__sepay_webhook_and_refund_support.sql`, thêm test khóa checksum V35. **55 unit test liên quan đều đạt**. Chưa chạy migration hay khởi động backend; bạn Run lại backend để Flyway kiểm tra V35 và áp dụng V36.

Tài liệu chính thức dùng để đối chiếu:

- [Tạo QR và trang thanh toán](https://developer.sepay.vn/vi/sepay-webhooks/tao-qr-va-form-thanh-toan)
- [Payload, phản hồi, chống trùng webhook](https://developer.sepay.vn/vi/sepay-webhooks/tich-hop-webhook)
- [Xác thực HMAC](https://developer.sepay.vn/vi/sepay-webhooks/xac-thuc)
- [Cấu hình mã thanh toán](https://developer.sepay.vn/vi/sepay-webhooks/cau-hinh-ma-thanh-toan)
- [Tạo webhook](https://developer.sepay.vn/vi/sepay-webhooks/tao-webhook)
