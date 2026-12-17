# Khắc phục lỗi checksum V29 ngày 17/12/2026

Log khởi động ghi nhận `Migration checksum mismatch for migration version 29`:

- Checksum trong database: `-2131544012`.
- Checksum file hiện tại: `671412448`.

Database đã ghi nhận V29 chạy thành công. File V29 chưa được commit nên không có bản gốc trong Git để khôi phục. Không tìm được bản gốc có checksum đã ghi trong database từ các bản lưu cục bộ đã kiểm tra.

Đã kiểm tra database bằng truy vấn chỉ đọc: các cột V29, bảng quyết toán, ràng buộc trạng thái, ràng buộc duy nhất, chỉ mục và quyền RBAC chính đều hiện diện. Sau đó dùng công cụ `scripts/RecoverV29Checksum.java` để kiểm tra lại điều kiện và chỉ cập nhật checksum của đúng một bản ghi V29 thành checksum file hiện tại. Công cụ không xóa hay chạy lại V29, không sửa checksum migration khác.

Bản ghi lịch sử trước khi sửa được lưu trong `target/migration-recovery/v29-history-before-*.properties` trên máy thực hiện. File này không chứa mật khẩu hoặc token. Thư mục target bị Git bỏ qua; nếu cần giữ lâu, sao lưu file lịch sử này ra nơi riêng.

Đây là đồng bộ có kiểm tra đối với một sự cố cụ thể, không phải khôi phục bản SQL gốc hay chứng minh hai file SQL giống nhau. Không dùng `repair` toàn bộ hoặc tắt kiểm tra Flyway để che những lỗi khác.

Đã bổ sung `AppliedMigrationChecksumTests` khóa checksum V28/V29; hai ca kiểm thử đạt. Mọi thay đổi schema tiếp theo phải viết migration mới. Không đổi các giá trị checksum trong test để bỏ qua một file đã bị sửa.

Flyway được chạy riêng, không khởi động Spring Boot hay các job quyết toán. Sau khi đồng bộ V29, đã áp dụng thành công đúng migration V30 còn chờ. Lượt validate cuối thành công: **31 migration**, schema phiên bản **30**. Không gọi GHN hay thực hiện giao dịch nghiệp vụ trong quá trình xử lý.
