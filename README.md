# Backend Fashion Commerce

Backend Spring Boot cho sàn nhiều người bán, dùng Flyway quản lý database và RBAC quản lý quyền.

**Thanh toán VietQR tự động qua SePay:** xem [hướng dẫn cấu hình ngân hàng, webhook và `.env`](docs/SEPAY_VIETQR.md). Workspace đang cấu hình Sandbox; sau khi đủ điều kiện, tiền thử được ghi vào số dư shop trong app để demo rút tiền.

**Bạn muốn chạy thử phần vận chuyển/COD:** mở [hướng dẫn bằng tiếng Việt](docs/SHIPPING_SANDBOX_README.md). Phần A chạy dữ liệu giả ngay; phần B dùng Spring Boot; phần C hướng dẫn cấu hình GHN Staging.

Mock, Manual và GHN Staging đều là sandbox; cả COD demo và SePay Test đều ghi giải ngân vào số dư khả dụng để thử đầy đủ luồng rút tiền trong app.

Kết quả đã kiểm tra và phần còn thiếu: [báo cáo kiểm thử](docs/SHIPPING_VERIFICATION.md).
