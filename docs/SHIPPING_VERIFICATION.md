# Kết quả kiểm thử vận chuyển và COD

## Cập nhật sau lỗi khởi động V29

Đã xử lý lỗi checksum V29 trong database cấu hình hiện tại sau khi kiểm tra schema và các quyền liên quan. Chỉ đồng bộ checksum của một bản ghi V29, có lưu bản ghi trước sửa; không chạy lại V29 hay xóa dữ liệu nghiệp vụ. Sau đó Flyway áp dụng thành công V30 và validate thành công **31 migration**, schema ở phiên bản **30**. Hai test mới khóa checksum V28/V29 đều đạt.

Chi tiết kiểm tra và cách xử lý: [nhật ký khắc phục V29](FLYWAY_V29_RECOVERY.md). Lần này chạy Flyway riêng, không khởi động backend hoặc gọi GHN. Các kết quả và giới hạn PostgreSQL ghi bên dưới là của lần kiểm thử trước; toàn bộ 20 ca tích hợp vẫn chưa được chạy lại trên database kiểm thử cô lập.

## Bạn nên làm gì tiếp theo?

**Thử bằng Mock trước:** xem phần A trong [hướng dẫn chạy thử](SHIPPING_SANDBOX_README.md). Chỉ cần chạy demo frontend; chưa cần token GHN hay thay đổi database.

Muốn dùng Spring Boot và database của dự án thì làm phần B. Muốn kết nối GHN Staging thì làm phần C sau khi Mock chạy ổn. Hai phần này còn các bước cần xác minh như ghi bên dưới.

## Kết quả đã chạy ngày 17/12/2026

| Kiểm tra | Kết quả | Hiểu đơn giản |
| --- | --- | --- |
| Test backend bằng Maven | 291 ca: 271 đạt, 20 bỏ qua; không có ca thất bại | Các ca thực sự chạy đều đạt; 20 ca cần PostgreSQL riêng chưa chạy |
| Test frontend và API giả bằng Node | 28/28 đạt | Các ca giao tiếp API và luồng giả lập đều đạt |
| Build web và admin bằng Vite | Thành công | Tạo được bản build cho cả hai giao diện; còn cảnh báo gói JavaScript lớn |
| Kiểm tra code frontend bằng oxlint | Không có lỗi chặn | Còn cảnh báo React hooks và cơ chế tải lại giao diện khi sửa code |

Các test mới kiểm tra dữ liệu gửi qua adapter bằng HTTP giả lập, giới hạn host GHN Staging, xử lý lỗi/hết thời gian chờ, tái dùng mã tạo đơn, chuẩn hóa trạng thái, chống sự kiện trùng hoặc lùi trạng thái, xác thực webhook và quyết toán mô phỏng.

Test frontend có dữ liệu của cả Mock, GHN Staging và Manual: giao hàng chưa tự hoàn tất đơn; sự kiện lặp không xử lý lần hai; có báo sai lệch thì giữ quyết toán; mỗi đơn chỉ quyết toán mô phỏng một lần và không ghi tiền vào số dư rút được.

Lần chạy đầu có một test cũ về đăng ký shop dùng khóa ảnh giấy tờ không hợp lệ. Đã sửa dữ liệu mẫu của test để nó kiểm tra đúng lỗi tên pháp lý. Đây là sửa dữ liệu kiểm thử, không thay giấy tờ/tài khoản trong database.

## Những gì chưa được kiểm chứng

**Migration và các ca tích hợp PostgreSQL:** chưa chạy trên database kiểm thử cô lập. Máy có lệnh Docker nhưng Docker Engine chưa hoạt động; cũng chưa có cấu hình database kiểm thử riêng. Unit test đạt không có nghĩa là migration V28–V30 đã chạy thành công. Lần kiểm thử này không áp dụng chúng vào database ứng dụng đang dùng.

**Kết nối GHN Staging trực tiếp:** chưa thực hiện bằng token Staging. Test adapter dùng HTTP giả lập. Sau khi có tài khoản/token, cần kiểm tra báo giá, tạo vận đơn Staging, đọc trạng thái và webhook nếu dùng. Phần C trong hướng dẫn chỉ rõ cách cấu hình.

Không có đơn giao hàng thật, giao dịch thật, dịch vụ trả phí hoặc API vận chuyển Production nào được gọi trong quá trình kiểm thử đã báo cáo.

## Cách hiểu kết quả

Code đã qua các test được chạy và cả hai giao diện build được. Chạy trọn luồng với PostgreSQL và tài khoản GHN Staging của bạn vẫn cần kiểm tra riêng; báo cáo này không khẳng định hai việc đó đã hoàn tất.
