# Kiểm tra API chậm ngày 17/12/2026

## Số liệu đo được

Backend chạy trên máy người dùng, PostgreSQL cấu hình hiện tại ở Neon khu vực us-east-2. Chỉ đọc cấu hình kết nối trong bộ nhớ, không in mật khẩu/token.

| Phép đo | Thời gian |
| --- | --- |
| Tạo kết nối PostgreSQL, gồm TLS | 4.220 ms |
| Một SELECT 1 trên kết nối có sẵn, 4 lần | 260 / 251 / 249 / 247 ms |
| Giao dịch chỉ đọc có SELECT 1, gồm mở/đóng giao dịch | 1.006 / 495 / 978 ms |
| Kết nối Gmail, TLS và xác thực SMTP, chưa gửi thư | 3.447 ms |
| API danh sách sản phẩm trước sửa, 3 lần | 745 / 1.350 / 676 ms |

Sau sửa, chạy một backend đo riêng ở 8082, tắt migration và tác vụ nền. Các lượt danh sách sản phẩm có kết quả 258 / 269 ms, nhưng cũng có lượt 3.258 / 5.008 ms và timeout. Log Hikari có kết nối đã bị đóng khi kiểm tra. Đây là số đo trên kết nối mạng có biến động, không phải benchmark kiểm soát đầy đủ; chưa đủ cơ sở khẳng định mọi API đã nhanh ổn định.

## Nguyên nhân xác định được

Một lượt tới database đã mất khoảng 250 ms ngay cả với SELECT 1. Nhiều truy vấn nối tiếp, mở/đóng giao dịch và tạo kết nối sẽ cộng dồn thời gian. Thêm chỉ mục không giải quyết được độ trễ mạng của SELECT 1.

Đăng nhập cần kiểm tra người dùng, mật khẩu, trạng thái khóa, lưu phiên và cập nhật thông tin đăng nhập. Không bỏ các bước bảo mật này để tạo cảm giác nhanh. Trước sửa, session có UUID gán sẵn khiến Spring Data coi là đối tượng cần merge, có thể hỏi database trước khi insert.

OTP đợi gửi SMTP xong mới trả thành công. Riêng kết nối/xác thực Gmail đã mất 3,45 giây trong phép đo; thời gian gửi thư còn thêm vào. Chưa đo toàn bộ một lần gửi OTP thật trong lần kiểm tra này, và không gửi email thử ra ngoài.

Ở frontend, GET giống nhau có thể được gọi đồng thời từ nhiều component hoặc do React StrictMode trong môi trường phát triển. Menu admin còn tải 5 danh sách đếm khi chuyển trang.

## Những gì đã sửa

- Kiểm tra quyền JDBC không mở thêm giao dịch JPA riêng. Mỗi lần vẫn đọc quyền từ database, không cache quyền hoặc trạng thái tài khoản.
- Các truy vấn danh mục/nhãn hiệu/danh sách sản phẩm và số thông báo chưa đọc, vốn dùng một câu SQL, không mở giao dịch chỉ đọc không cần thiết. Giao dịch cập nhật dữ liệu vẫn giữ nguyên.
- Session đăng nhập mới dùng Persistable và vòng đời JPA để insert trực tiếp; session đã tải vẫn cập nhật khi xoay refresh token. Không thay BCrypt, giới hạn sai mật khẩu hoặc khóa tài khoản.
- Gộp kiểm tra thời gian chờ gửi lại, hạn mức ngày và lưu OTP thành một script Redis nguyên tử. Vẫn chỉ lưu mã băm; gửi email lỗi thì xóa challenge/cooldown và trả lỗi.
- Giới hạn thời gian chờ SMTP: kết nối 5 giây, đọc/ghi 10 giây mỗi thao tác; không phải giới hạn tổng thời gian toàn bộ request và không làm Gmail chuyển thư nhanh hơn.
- Gộp GET đồng thời có cùng đường dẫn và phiên đăng nhập, gồm GET public. Không giữ cache sau khi xong; request có signal/header riêng không bị gộp. Ghi dữ liệu sẽ bỏ nhóm GET cũ để tránh đọc lại dữ liệu trước cập nhật.
- Menu admin tái sử dụng số đếm trong 60 giây khi chuyển trang. Do đó badge có thể trễ tới một phút; danh sách nghiệp vụ và quyền backend vẫn được đọc như bình thường.
- API chậm ghi log `Slow API ... durationMs=...`; OTP chậm ghi `OTP timing ... redisMs=... deliveryMs=...`. Không log body, query string, header, email người nhận, mật khẩu, token hoặc OTP.

## Kiểm chứng và bước dùng tiếp

Toàn bộ test backend trước ca bổ sung cuối: 298 ca, 278 đạt, 20 PostgreSQL bỏ qua; không lỗi. Sau đó các test quyền, OTP và session được chạy lại và đạt, gồm test mới kiểm tra thu hồi quyền có hiệu lực ở lần kiểm tra tiếp theo. Frontend: 32 ca đạt. Build web/admin thành công, còn cảnh báo dung lượng bundle.

Đã dừng backend đo thử 8082. Khởi động lại backend của bạn bằng IntelliJ và tải lại web/admin để dùng code mới. Khi thử đăng nhập hoặc gửi OTP, log mới sẽ cho biết phần nào còn chậm; không cần gửi mật khẩu/token hay mã OTP.

Các thay đổi không yêu cầu migration mới. Muốn giảm triệt để độ trễ database, cần đưa backend và PostgreSQL gần nhau về mạng (hoặc dùng PostgreSQL thật trên máy cho phát triển). Chưa di chuyển database, đổi nhà cung cấp hay bật dịch vụ trả phí. Chưa có số đo so sánh đăng nhập thành công và gửi OTP thật trước/sau; không coi kết quả unit test là số đo tốc độ thực tế.
