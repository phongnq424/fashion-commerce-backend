# Avatar người dùng lưu trên Cloudinary

Ảnh đại diện cá nhân được tải qua backend lên Cloudinary. Database lưu mã ảnh trong `users.avatar_key`; `GET /api/v1/users/me` trả thêm `avatarKey` và `avatarUrl`. Đăng nhập trên trình duyệt hoặc thiết bị khác sẽ lấy avatar từ tài khoản.

## Dùng ngay

1. Backend dùng cấu hình `CLOUDINARY_URL` hiện có trong `.env`; không đưa bí mật Cloudinary vào frontend.
2. Khởi động lại backend và tải lại trang web. V31 đã được áp dụng trên database đang cấu hình trong lần triển khai này. Môi trường khác cần chạy Flyway V31 khi nâng cấp.
3. Vào trang hồ sơ tài khoản, chọn ảnh mới hoặc bấm xóa. Giao diện chỉ báo thành công sau khi backend trả kết quả.
4. Ảnh cũ còn trong localStorage của đúng tài khoản sẽ được chuyển lên server sau khi xác thực phiên. Chỉ xóa bản cũ khỏi trình duyệt khi upload thành công; không ghi đè avatar đã có trên server.

Cột `avatar_key` đã tồn tại từ V1 nhưng chưa được nối vào entity và API hồ sơ. V31 chỉ bổ sung ràng buộc mã ảnh thuộc đúng user, không tạo lại cột hay sửa các migration cũ.

## API

| API | Dữ liệu | Kết quả |
| --- | --- | --- |
| `POST /api/v1/users/me/avatar` | Multipart, trường `file` | `{ avatarKey, avatarUrl }` |
| `POST /api/v1/users/me/avatar?onlyIfEmpty=true` | Multipart, dùng khi chuyển ảnh cũ | Giữ avatar server nếu đã có |
| `DELETE /api/v1/users/me/avatar` | Không cần mã ảnh hoặc userId | `{ avatarKey: null, avatarUrl: null }` |
| `GET /api/v1/users/me` | Token tài khoản hiện tại | Hồ sơ kèm mã và URL avatar |

Upload/xóa cần quyền `account.update_own`. UserId lấy từ token; client không chọn tài khoản khác hay tự gửi mã ảnh để gắn vào hồ sơ. Đường dẫn Cloudinary là `fashion-commerce/public/users/<userId>/avatar/<UUID>`; dùng mã mới cho mỗi ảnh để tránh ảnh cũ từ cache CDN.

Frontend cắt ảnh vuông 256×256, chuyển JPEG trước khi upload. Backend kiểm tra bytes ảnh JPEG/PNG, tối đa 5 MB và kích thước ảnh hợp lệ bằng cơ chế lưu media hiện có. Token hoặc bí mật Cloudinary không được trả về frontend.

Upload Cloudinary diễn ra trước giao dịch cập nhật tài khoản để không giữ khóa database trong khi truyền ảnh. Cập nhật database thất bại thì cố gắng xóa ảnh vừa upload. Sau commit mới xóa ảnh cũ. Nếu xóa asset thất bại, hồ sơ vẫn giữ trạng thái đã commit và backend ghi cảnh báo để xử lý ảnh dư.

## Kiểm tra

- Đã upload một PNG thử 2×2 qua chính `CloudinaryMediaStorage`, lấy ảnh thành công qua HTTPS và xóa ảnh thử. Không thay avatar của tài khoản thật trong phép thử này.
- V31 đã áp dụng thành công, Flyway validate 32 migration. Lần chạy đầu phát hiện cột đã tồn tại, PostgreSQL rollback; file V31 được sửa trước lần áp dụng thành công, không sửa một migration đã áp dụng.
- Test bao gồm upload/xóa, dọn ảnh khi commit lỗi, không ghi đè avatar server khi chuyển ảnh cũ, xác thực/quyền tài khoản, từ chối ảnh giả/quá lớn và khóa checksum V31.
- Test frontend kiểm tra multipart qua backend, không lưu ảnh mới vào localStorage, giữ ảnh cũ khi upload lỗi và chỉ chuyển ảnh của đúng tài khoản.

Chỉ metadata hồ sơ (gồm URL avatar) có thể nằm trong bộ nhớ phiên đăng nhập frontend như các thông tin user khác; nội dung ảnh mới không được lưu vào localStorage.
