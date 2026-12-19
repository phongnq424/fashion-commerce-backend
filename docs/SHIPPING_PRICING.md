# Phí giao hàng mô phỏng từ checkout đến quyết toán

Áp dụng cho đơn mới sau migration `V37__checkout_shipping_plan.sql` và `V38__shipment_parcel_snapshot.sql`. Backend tính và lưu phí; frontend hiển thị báo giá.

## Chạy bản mới

1. Áp dụng migration V37 và V38 trên database phát triển qua Flyway (`DB_MIGRATIONS_ENABLED=true` khi khởi động backend trên database này). V37 giữ nguyên bản đã áp dụng; V38 bổ sung cột lưu kiện đã gửi. Không sửa các migration cũ hoặc xóa lịch sử Flyway.
2. Chạy backend và frontend cùng phiên bản. Không cần token của hãng vận chuyển để dùng MOCK.
3. Ở màn hình tạo sản phẩm, nhập **Đóng gói cho một sản phẩm**. Có thể mở cột nâng cao để chỉnh từng SKU. Ở màn hình sửa sản phẩm, bấm **Sửa** trên dòng SKU để đổi cân nặng/kích thước; hộp thêm SKU cũng có các trường này.

API sản phẩm dùng các trường sẵn có: `weightGrams`, `lengthMm`, `widthMm`, `heightMm`. Giao diện nhập g/cm và đổi cm sang mm khi gửi. Cho phép tối đa một chữ số thập phân cho cm; mỗi chiều tối đa 200 cm. SKU cũ thiếu kích thước dùng mặc định 30 × 20 × 3 cm cho phần còn thiếu; shop nên kiểm tra lại thông số trước khi bán. Đơn cũ giữ phí đã thỏa thuận và cách quyết toán cũ.

## Gộp số lượng của cùng shop

- Mỗi shop tạo một kiện ước tính, không nhân phí cơ bản theo số sản phẩm/SKU. Khác shop tính riêng.
- Khối lượng kiện = tổng `(khối lượng một sản phẩm × số lượng)` + **100 g** bao bì ngoài.
- Thể tích = tổng `(dài × rộng × cao của một sản phẩm × số lượng)`. Các chiều được đổi lên cm nguyên trước khi gộp, giống yêu cầu tạo vận đơn.
- Ước tính đáy kiện theo cạnh dài/rộng lớn nhất. Tăng chiều cao theo tổng thể tích; đơn nhiều hàng thì mở rộng đáy theo bội số nguyên để tránh chồng thành kiện quá cao. Đây là ước tính đóng gói, không đảm bảo cách xếp tối ưu cho mọi hình dạng hàng hóa.
- Kiện vượt **50 kg** hoặc **200 cm mỗi chiều** bị từ chối báo giá, khách cần giảm số lượng/chia thành các đơn nhỏ hơn. Không cắt bớt khối lượng để báo phí thấp hơn thực tế.

Biểu phí mô phỏng dùng chung tại checkout, báo giá và đặt vận đơn:

```text
Khối lượng thể tích (g) = làm tròn lên (dài_cm × rộng_cm × cao_cm / 5)
Khối lượng tính cước = lớn hơn giữa khối lượng thực và khối lượng thể tích
Phí = 16.500đ cho 500 g đầu + 2.500đ cho mỗi 500 g tiếp theo, làm tròn lên
```

Ví dụ mỗi áo 300 g, gói riêng 30 × 20 × 3 cm, cùng một shop, chưa có voucher:

| Số áo | Khối lượng kiện, đã cộng bao bì | Phí |
| --- | --- | --- |
| 1 | 400 g | 16.500đ |
| 2 | 700 g | 19.000đ |
| 3 | 1.000 g | 21.500đ |
| 10 | 3.100 g | 34.000đ |
| 99 | 29.800 g | 196.500đ |

Đây là biểu phí giả lập thống nhất, chưa phân tuyến theo khoảng cách/tỉnh thành. Chọn địa chỉ kích hoạt báo giá; không gọi API hãng thật.

## Chốt phí và sửa kiện sau khi đặt hàng

Checkout tự chọn MOCK và một hãng đã bật của shop có địa chỉ lấy hàng hợp lệ. Báo giá được lưu trong snapshot checkout và `shop_orders.shipping_plan`, gồm phương thức, hãng, khối lượng, kích thước và phí. Voucher giữ nguyên thông tin kiện. Việc shop sửa SKU sau đó không thay đổi báo giá đã chốt.

Trang tạo vận đơn điền sẵn kiện đã chốt. Phương thức/hãng giữ theo đơn; shop được sửa khối lượng/kích thước thực tế rồi bấm **Xem phí**. Trang hiển thị:

- **Phí vận chuyển khách trả**: sau giảm giá vận chuyển của shop.
- **Phí vận chuyển của kiện hàng**: báo giá cho kiện hiện tại, hoặc phí đã đặt thành công.
- **Chênh lệch shop chịu**: `max(0, phí kiện - phí khách trả)`.

Sửa kiện làm mất báo giá cũ trên form; phải xem phí lại trước khi gửi yêu cầu. Backend lưu kiện đã gửi trong `shipments.parcel_snapshot` và không cho đổi thông số khi gửi lại một yêu cầu đang PENDING/UNCERTAIN. Sau khi yêu cầu thất bại rõ ràng hoặc bị hủy, lần tạo mới được phép sửa kiện.

Không thay đổi tổng tiền đơn, số tiền QR đã tạo hoặc số COD đã thỏa thuận khi shop sửa kiện. Khi quyết toán đơn mới, ghi doanh thu theo tổng tiền khách trả, trừ phí sàn trên tiền hàng và ghi thêm một khoản **SHIPPING_FEE** bằng chi phí hãng đã xác nhận. Vì vậy shop chịu phần phí phát sinh; nếu phí hãng thấp hơn, phần tiết kiệm nằm trong số dư shop. Các lần chạy lại không ghi chi phí lần hai.

## Kiểm tra

Unit test backend bao phủ số lượng 1–99, gộp nhiều SKU, tách shop, khối lượng thể tích, giới hạn kiện, lưu báo giá vào đơn, sửa kiện giữ nguyên tổng tiền và trừ chi phí một lần. Backend demo Node dùng cùng quy tắc; test contract kiểm tra từ giỏ hàng tới quyết toán. Không cần kết nối database hay SePay để chạy các test này.

## Lỗi checksum V37 khi khởi động

Nếu log ghi V37 đã áp dụng với checksum `1395377300` nhưng file hiện tại là `412894653`, dùng bản V37 đã khôi phục và V38 trong cùng phiên bản code này. V37 giữ đúng nội dung đã áp dụng; phần `parcel_snapshot` chuyển sang V38. Build lại backend rồi Run lại để Flyway kiểm tra V37 và áp dụng V38. Không xóa database, không sửa checksum trong `flyway_schema_history` và không chạy repair để bỏ qua thay đổi.
