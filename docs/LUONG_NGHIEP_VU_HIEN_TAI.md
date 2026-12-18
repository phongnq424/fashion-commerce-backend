# Các hành vi nghiệp vụ và các bước demo Fashion Commerce

**Bổ sung thanh toán QR qua SePay:** các bước cấu hình `.env`, ngân hàng/webhook, đặt đơn QR, hết hạn, hủy/hoàn tiền và giải ngân nằm trong [SEPAY_VIETQR.md](SEPAY_VIETQR.md). Phần bên dưới giữ kịch bản COD; QR phải nhận xác nhận thanh toán trước khi shop xác nhận đơn.

Tài liệu này dùng để **mở app và làm theo từng bước**. Đối chiếu source ngày 18/12/2026, gồm **127 hành vi/kịch bản** được nhóm theo chức năng. Một số kịch bản có nhánh chọn duyệt/từ chối hoặc bật/tắt. Phần chưa có giao diện hoặc còn lỗi được nói rõ; không yêu cầu bấm nút chưa tồn tại.

## Chuẩn bị trước khi demo

1. Mở web mua sắm ở `http://localhost:5173` và trang admin ở `http://localhost:5174`; máy chủ của ứng dụng phải đang chạy. Nếu cổng máy bạn khác thì dùng địa chỉ tương ứng.
2. Chuẩn bị tài khoản **người mua**, **chủ shop** và **admin/vận hành/tài chính** theo phần cần demo. Có thể dùng nhiều trình duyệt/profile để đổi vai trò dễ hơn. Web mua sắm và người bán dùng chung phiên; admin ở cổng khác có phiên riêng.
3. Chỉ dùng tài khoản, sản phẩm, hồ sơ và đơn thử. Chọn **Giả lập (MOCK)** cho kịch bản giao hàng miễn phí; không dùng dịch vụ vận chuyển Production hoặc chuyển tiền thật.
4. Để demo upload ảnh/giấy tờ, máy chủ cần Cloudinary hoạt động. Để demo OTP với máy chủ thật, email và nơi lưu OTP phải hoạt động. Nếu thiếu cấu hình thì ghi nhận chưa thực hiện được phần đó, không coi là bước đã chạy thành công.
5. Chuẩn bị ít nhất **hai đơn**: một đơn đi tới nhận hàng/hoàn tất; một đơn dùng trả hàng. Nếu muốn thử hủy, giao thất bại, hoàn về hoặc kiểm duyệt thì dùng thêm đối tượng thử riêng.
6. Trong mỗi kịch bản, đọc **Cần có** trước. Không có nút vì thiếu quyền/trạng thái thì đổi đúng tài khoản hoặc tạo dữ liệu phù hợp. Tên nút có thể khác nhẹ theo ngôn ngữ; tài liệu dùng tên tiếng Việt và mô tả vị trí.

### Vai trò cần dùng

| Vai trò khi demo | Dùng để làm gì |
| --- | --- |
| Khách chưa đăng nhập | Xem hàng, tìm kiếm, đăng ký |
| Người mua | Giỏ, địa chỉ, đặt đơn, nhận hàng, trả hàng, đánh giá |
| Người đăng ký bán | Khai và gửi hồ sơ mở shop |
| Chủ shop | Hồ sơ/cài đặt, nhân viên, sản phẩm/kho/đơn, hoàn tiền, tài chính shop |
| Nhân viên shop | Các việc được cấp như hàng/kho/đơn/vận chuyển/trả hàng; không mặc nhiên có quyền tài chính |
| Kiểm duyệt sàn | Duyệt người bán, xử lý shop/sản phẩm/đánh giá |
| Vận hành sàn | Hành trình vận chuyển, mô phỏng sự kiện, sai lệch, ghi nhận thu COD |
| Tài chính COD | Đối soát COD, xem/chạy xét quyết toán theo quyền |
| Admin/quản lý tài chính | Ngân hàng, phí sàn, yêu cầu rút tiền và quản trị quyền theo quyền được cấp |

### Trình tự demo nhanh: mua COD và hoàn tất

- [Thêm địa chỉ và đặt mặc định](#demo-22).
- [Thêm sản phẩm vào giỏ](#demo-25).
- [Xem trước tiền thanh toán](#demo-30).
- [Đặt đơn một shop hoặc nhiều shop](#demo-33).
- [Xem và xác nhận đơn shop](#demo-77).
- [Đánh dấu đã đóng gói, chờ lấy hàng](#demo-78).
- [Tạo yêu cầu vận chuyển và thử lại](#demo-81).
- [Vận hành mô phỏng lấy hàng và giao hàng](#demo-83).
- [Khách xác nhận đã nhận hàng](#demo-92).
- [Tài chính đối soát COD](#demo-91).
- [Hệ thống xét giải ngân/quyết toán một lần](#demo-94).

Khách xác nhận nhận và tài chính đối soát có thể làm trước/sau nhau; hệ thống chỉ quyết toán khi **đủ tất cả điều kiện**. Đơn thử này không làm tăng số dư rút thật.

### Trình tự demo nhanh: trả hàng và hoàn COD

Dùng **đơn khác đã giao**, còn hạn và **chưa bấm Đã nhận được hàng**. Sau đó làm lần lượt:

- [Người mua khai tài khoản nhận hoàn COD](#demo-96).
- [Gửi yêu cầu trả hàng](#demo-97).
- [Shop duyệt hoặc từ chối trả hàng](#demo-99).
- [Khách khai đã gửi hàng trả](#demo-100).
- [Shop nhận hàng trả và nhập lại kho](#demo-101).
- [Sàn xác minh hoặc từ chối tài khoản ngân hàng](#demo-105).
- [Shop ghi nhận hoàn tiền COD](#demo-102).

Ở nhánh demo đi hết luồng, chọn **duyệt** yêu cầu và **xác minh** tài khoản. Hoàn COD là ghi nhận thủ công, không tự chuyển tiền ngân hàng.

## Mục lục chức năng

- [1. Tài khoản cá nhân](#nhom-1)
- [2. Tìm và xem hàng](#nhom-2)
- [3. Địa chỉ và giỏ hàng](#nhom-3)
- [4. Thanh toán và đơn mua](#nhom-4)
- [5. Đăng ký mở shop](#nhom-5)
- [6. Quản lý shop và nhân viên](#nhom-6)
- [7. Sản phẩm, ảnh và tồn kho](#nhom-7)
- [8. Mã giảm giá của shop](#nhom-8)
- [9. Shop xử lý đơn và vận chuyển](#nhom-9)
- [10. COD, nhận hàng và quyết toán](#nhom-10)
- [11. Trả hàng và hoàn tiền](#nhom-11)
- [12. Tài khoản ngân hàng, phí sàn và rút tiền](#nhom-12)
- [13. Đánh giá và thông báo](#nhom-13)
- [14. Tổng quan và báo cáo](#nhom-14)
- [15. Người dùng và phân quyền](#nhom-15)

<a id="nhom-1"></a>
## 1. Tài khoản cá nhân

<a id="demo-1"></a>
### 001. Đăng ký tài khoản

**Ai làm:** Khách chưa có tài khoản.

**Cần có:** Có email nhận được thư và số điện thoại chưa được dùng.

**Các bước:**

1. Mở web mua sắm, chọn Đăng ký.
2. Nhập email và yêu cầu gửi mã xác minh.
3. Mở email, lấy OTP và nhập vào bước xác minh.
4. Xác minh thành công rồi nhập tên, số điện thoại, mật khẩu và hoàn tất đăng ký.

**Kết quả cần thấy:** Tạo được tài khoản người mua. Giao diện thử đăng nhập tự động; nếu không thành công thì đăng nhập lại bằng tài khoản vừa tạo.

**Lưu ý khi demo:** Chưa nhập đúng OTP thì chưa được đi tới bước tạo tài khoản. Đăng ký không tự cấp quyền admin.

<a id="demo-2"></a>
### 002. Gửi lại OTP hoặc nhập mã sai

**Ai làm:** Người đang đăng ký hoặc quên mật khẩu.

**Cần có:** Đang ở màn nhập OTP.

**Các bước:**

1. Thử nhập một mã sai và xác nhận.
2. Kiểm tra thông báo lỗi, sau đó nhập mã đúng còn hạn.
3. Để thử gửi lại, chờ hết thời gian đếm rồi chọn Gửi lại mã.
4. Dùng mã mới nhận được để xác minh.

**Kết quả cần thấy:** Mã sai/hết hạn bị từ chối; gửi lại chỉ được khi hết thời gian chờ.

**Lưu ý khi demo:** Mặc định mã sống 5 phút, chờ 60 giây để gửi lại, giới hạn số lần thử/gửi. Cấu hình máy chạy có thể khác.

<a id="demo-3"></a>
### 003. Đăng nhập và ghi nhớ đăng nhập

**Ai làm:** Người có tài khoản.

**Cần có:** Tài khoản đang hoạt động.

**Các bước:**

1. Chọn Đăng nhập trên web mua sắm.
2. Nhập email hoặc số điện thoại và mật khẩu.
3. Chọn hoặc bỏ Ghi nhớ đăng nhập rồi xác nhận.
4. Mở trang hồ sơ để kiểm tra đúng tên và tài khoản.

**Kết quả cần thấy:** Đăng nhập được; lựa chọn ghi nhớ quyết định phiên được giữ trên trình duyệt hay trong tab.

**Lưu ý khi demo:** Nhập sai nhiều lần có thể bị khóa tạm. Đổi tài khoản phải đăng xuất trước.

<a id="demo-4"></a>
### 004. Đăng nhập trang quản trị

**Ai làm:** Admin hoặc nhân viên sàn có vai trò phù hợp.

**Cần có:** Có tài khoản sàn, không chỉ là tài khoản người mua/chủ shop.

**Các bước:**

1. Mở trang quản trị ở cổng 5174.
2. Nhập email hoặc số điện thoại và mật khẩu.
3. Đăng nhập, sau đó mở chức năng đúng vai trò được cấp.

**Kết quả cần thấy:** Được vào trang quản trị nếu có vai trò sàn được hỗ trợ; tài khoản thường bị báo không có quyền.

**Lưu ý khi demo:** Đăng nhập web mua sắm ở 5173 không tự đăng nhập sang 5174. Vào được admin vẫn có thể bị chặn một số chức năng do thiếu quyền.

<a id="demo-5"></a>
### 005. Quên mật khẩu

**Ai làm:** Người có tài khoản.

**Cần có:** Có thể nhận thư tại email của tài khoản.

**Các bước:**

1. Mở Đăng nhập → Quên mật khẩu.
2. Nhập thông tin tài khoản và yêu cầu OTP.
3. Lấy OTP trong email, nhập để xác minh ở bước riêng.
4. Sau khi xác minh thành công, nhập mật khẩu mới và lưu.
5. Đăng nhập lại bằng mật khẩu mới.

**Kết quả cần thấy:** Chỉ đổi được mật khẩu sau khi xác minh OTP; mật khẩu cũ không còn dùng để đăng nhập mới.

**Lưu ý khi demo:** Giới hạn hiện tại: phiên làm mới bị thu hồi nhưng mã truy cập cũ có thể còn dùng được tới lúc hết hạn.

<a id="demo-6"></a>
### 006. Đổi mật khẩu khi đã đăng nhập

**Ai làm:** Người dùng.

**Cần có:** Đang đăng nhập và biết mật khẩu hiện tại.

**Các bước:**

1. Vào Tài khoản → Bảo mật.
2. Nhập mật khẩu hiện tại và mật khẩu mới khác mật khẩu cũ; nhập xác nhận nếu biểu mẫu yêu cầu.
3. Lưu thay đổi rồi đăng nhập lại bằng mật khẩu mới.

**Kết quả cần thấy:** Mật khẩu được đổi; màn hình yêu cầu đăng nhập lại.

**Lưu ý khi demo:** Nếu mật khẩu hiện tại sai hoặc mật khẩu mới không hợp lệ, app phải báo lỗi và không đổi.

<a id="demo-7"></a>
### 007. Sửa thông tin cá nhân

**Ai làm:** Người dùng.

**Cần có:** Đang đăng nhập đúng tài khoản thử nghiệm.

**Các bước:**

1. Vào trang Hồ sơ cá nhân.
2. Sửa tên hiển thị; muốn thử email/số điện thoại thì nhập thông tin mới chưa bị trùng.
3. Khi đổi email hoặc số điện thoại, nhập mật khẩu hiện tại theo yêu cầu.
4. Lưu, tải lại trang và kiểm tra dữ liệu.

**Kết quả cần thấy:** Thông tin mới được giữ sau khi tải lại; dữ liệu không hợp lệ hoặc trùng bị từ chối.

**Lưu ý khi demo:** Đổi email/số điện thoại sẽ mất trạng thái xác minh của thông tin đó. Chưa có bước xác minh lại email mới hoàn chỉnh tại hồ sơ.

<a id="demo-8"></a>
### 008. Tải hoặc thay avatar

**Ai làm:** Người dùng.

**Cần có:** Backend đã cấu hình Cloudinary; có ảnh thử hợp lệ.

**Các bước:**

1. Vào Hồ sơ cá nhân và chọn thay ảnh đại diện.
2. Chọn ảnh trên máy, chờ xử lý và tải lên.
3. Tải lại trang; có thể đăng nhập cùng tài khoản ở trình duyệt khác để kiểm tra.

**Kết quả cần thấy:** Avatar lấy từ tài khoản và xuất hiện lại sau khi tải trang/đăng nhập nơi khác.

**Lưu ý khi demo:** Nếu Cloudinary chưa cấu hình hoặc ảnh lỗi thì app phải báo thất bại. Ảnh cũ lưu trên trình duyệt có luồng chuyển lên server sau xác thực.

<a id="demo-9"></a>
### 009. Xóa avatar

**Ai làm:** Người dùng.

**Cần có:** Tài khoản đang có avatar.

**Các bước:**

1. Vào Hồ sơ cá nhân.
2. Chọn xóa ảnh đại diện.
3. Chờ thành công rồi tải lại trang.

**Kết quả cần thấy:** Không còn avatar cũ; giao diện dùng ảnh/chữ đại diện mặc định.

<a id="demo-10"></a>
### 010. Xem và thu hồi phiên đăng nhập

**Ai làm:** Người dùng.

**Cần có:** Có thể đăng nhập tài khoản thử ở hai trình duyệt để dễ demo.

**Các bước:**

1. Vào Tài khoản → Bảo mật, xem phần các phiên đăng nhập.
2. Chọn một phiên cần thu hồi và thực hiện thao tác thu hồi.
3. Tải lại danh sách và kiểm tra trạng thái phiên.

**Kết quả cần thấy:** Phiên được đánh dấu thu hồi và không tiếp tục làm mới đăng nhập được.

**Lưu ý khi demo:** Hiện thu hồi phiên chưa bảo đảm mã truy cập của phiên đó mất hiệu lực ngay lập tức.

<a id="demo-11"></a>
### 011. Đăng xuất

**Ai làm:** Người đang đăng nhập.

**Cần có:** Đang ở web mua sắm/người bán hoặc admin.

**Các bước:**

1. Chọn Đăng xuất.
2. Kiểm tra tên tài khoản biến mất hoặc app về trang đăng nhập.
3. Thử mở lại trang yêu cầu đăng nhập.

**Kết quả cần thấy:** App yêu cầu đăng nhập; không tiếp tục thao tác bằng phiên đã đăng xuất.

<a id="nhom-2"></a>
## 2. Tìm và xem hàng

<a id="demo-12"></a>
### 012. Xem trang chủ, danh mục và bộ sưu tập

**Ai làm:** Khách hoặc người mua.

**Cần có:** Có sản phẩm đang bán.

**Các bước:**

1. Mở trang chủ, xem hàng mới, hàng giảm giá và các shop.
2. Chọn một danh mục hoặc bộ sưu tập.
3. Bấm một sản phẩm để xem chi tiết.

**Kết quả cần thấy:** Hiển thị các sản phẩm phù hợp và đi tới được chi tiết.

**Lưu ý khi demo:** Gợi ý hiện là quy tắc sắp xếp; khối flash sale chưa phải hệ thống chiến dịch giá theo giờ đầy đủ.

<a id="demo-13"></a>
### 013. Tìm kiếm, lọc và sắp xếp

**Ai làm:** Khách hoặc người mua.

**Cần có:** Có sản phẩm/shop để tìm.

**Các bước:**

1. Nhập từ khóa vào ô tìm kiếm, có thể thử cả chữ không dấu.
2. Lọc theo các lựa chọn hiện trên trang như danh mục, khoảng giá, còn hàng, giảm giá hoặc shop.
3. Đổi thứ tự sắp xếp.
4. Bỏ bộ lọc để xem lại danh sách.

**Kết quả cần thấy:** Kết quả thay đổi theo từ khóa, bộ lọc và cách sắp xếp; không có kết quả thì báo rỗng.

<a id="demo-14"></a>
### 014. Xem sản phẩm và chọn size/màu

**Ai làm:** Khách hoặc người mua.

**Cần có:** Có sản phẩm nhiều lựa chọn để demo.

**Các bước:**

1. Mở chi tiết sản phẩm, chuyển ảnh và xem mô tả/đánh giá.
2. Chọn size, màu và số lượng.
3. Thử một lựa chọn hết hàng nếu có.
4. Chọn lại lựa chọn còn hàng để chuẩn bị thêm giỏ.

**Kết quả cần thấy:** Giá/tồn/lựa chọn phản ánh đúng biến thể; không mua được tổ hợp không tồn tại hoặc hết hàng.

<a id="demo-15"></a>
### 015. Xem và chia sẻ gian hàng

**Ai làm:** Khách hoặc người mua.

**Cần có:** Có shop đang hoạt động và có sản phẩm công khai.

**Các bước:**

1. Từ sản phẩm, bấm vào tên hoặc Xem shop.
2. Xem hồ sơ, sản phẩm và đánh giá của shop.
3. Thử lọc hàng trong shop nếu màn hình có bộ lọc.
4. Bấm Chia sẻ để chia sẻ hoặc sao chép liên kết.

**Kết quả cần thấy:** Xem đúng shop và lấy được liên kết của shop.

<a id="demo-16"></a>
### 016. Thêm và bỏ sản phẩm yêu thích

**Ai làm:** Người mua.

**Cần có:** Đã đăng nhập.

**Các bước:**

1. Bấm biểu tượng yêu thích trên sản phẩm.
2. Vào Tài khoản → Yêu thích để xem lại.
3. Bấm bỏ yêu thích rồi tải lại danh sách.

**Kết quả cần thấy:** Sản phẩm được thêm/bỏ theo tài khoản; bấm thêm lặp không tạo nhiều bản trùng.

<a id="demo-17"></a>
### 017. Mở chat với shop

**Ai làm:** Người mua.

**Cần có:** Có shop/sản phẩm để mở chat.

**Các bước:**

1. Bấm Chat với shop.
2. Nhập và gửi tin nhắn.
3. Xem câu trả lời xuất hiện.

**Kết quả cần thấy:** Giao diện hiển thị hội thoại mẫu.

**Lưu ý khi demo:** Đây đang là chat giả lập trên trình duyệt. Shop không nhận được tin thật; không demo như một hệ thống chat đã nối máy chủ.

<a id="demo-18"></a>
### 018. Gửi thông tin liên hệ

**Ai làm:** Khách hoặc người mua.

**Cần có:** Máy có ứng dụng email hoặc trình duyệt hỗ trợ mở email.

**Các bước:**

1. Mở trang Liên hệ.
2. Nhập tên, thông tin liên hệ và nội dung.
3. Bấm gửi để mở ứng dụng email với nội dung soạn sẵn.

**Kết quả cần thấy:** Mở được thư soạn sẵn; người dùng tự gửi thư trong ứng dụng email.

**Lưu ý khi demo:** App chưa tạo phiếu hỗ trợ và chưa tự gửi thư liên hệ qua máy chủ.

<a id="demo-19"></a>
### 019. Xem chính sách và hướng dẫn

**Ai làm:** Khách hoặc người mua.

**Cần có:** Web đang mở.

**Các bước:**

1. Chọn liên kết chính sách/hướng dẫn ở menu hoặc chân trang.
2. Đọc nội dung tương ứng; quay lại trang trước để tiếp tục mua.

**Kết quả cần thấy:** Mở đúng nội dung chính sách.

**Lưu ý khi demo:** Chưa có bộ quản trị nội dung chính sách/banner đầy đủ.

<a id="demo-20"></a>
### 020. Đổi ngôn ngữ và giao diện sáng/tối

**Ai làm:** Người sử dụng.

**Cần có:** Đang mở web hoặc admin có bộ chọn tương ứng.

**Các bước:**

1. Chọn ngôn ngữ Việt/Anh.
2. Chuyển sáng/tối.
3. Tải lại trang để kiểm tra lựa chọn được nhớ.

**Kết quả cần thấy:** Ngôn ngữ/giao diện thay đổi; không làm thay đổi đơn hoặc dữ liệu kinh doanh.

<a id="demo-21"></a>
### 021. Xem nội dung nổi bật của danh mục

**Ai làm:** Khách hoặc người mua.

**Cần có:** Trang có danh sách nội dung nổi bật/danh mục tương ứng.

**Các bước:**

1. Bấm một mục nổi bật để mở nội dung.
2. Đóng nội dung và kiểm tra dấu đã xem trên trình duyệt.

**Kết quả cần thấy:** Nội dung mở được và trạng thái đã xem được nhớ tại trình duyệt.

**Lưu ý khi demo:** Đây là thao tác xem nội dung, chưa phải theo dõi shop hoặc đăng ký nhận tin từ server.

<a id="nhom-3"></a>
## 3. Địa chỉ và giỏ hàng

<a id="demo-22"></a>
### 022. Thêm địa chỉ và đặt mặc định

**Ai làm:** Người mua.

**Cần có:** Đã đăng nhập.

**Các bước:**

1. Vào Tài khoản → Địa chỉ, chọn thêm địa chỉ.
2. Nhập người nhận, số điện thoại và địa chỉ.
3. Chọn làm mặc định nếu muốn rồi lưu.
4. Kiểm tra danh sách địa chỉ.

**Kết quả cần thấy:** Địa chỉ được lưu; địa chỉ đầu tiên tự là mặc định.

**Lưu ý khi demo:** Danh sách tỉnh/quận/phường hiện dùng dữ liệu cục bộ, chưa đồng bộ đầy đủ với mã địa chỉ hãng.

<a id="demo-23"></a>
### 023. Sửa địa chỉ

**Ai làm:** Người mua.

**Cần có:** Đã có địa chỉ.

**Các bước:**

1. Trong sổ địa chỉ, chọn sửa một địa chỉ.
2. Đổi nội dung và/hoặc chọn địa chỉ mặc định khác.
3. Lưu và tải lại danh sách.

**Kết quả cần thấy:** Thông tin mới được lưu; địa chỉ chụp trong đơn đã đặt trước đó không bị sửa theo.

<a id="demo-24"></a>
### 024. Xóa địa chỉ

**Ai làm:** Người mua.

**Cần có:** Có địa chỉ để xóa; nên có hai địa chỉ để thử đổi mặc định.

**Các bước:**

1. Chọn địa chỉ cần xóa và thực hiện thao tác xóa.
2. Kiểm tra địa chỉ biến mất.
3. Nếu xóa địa chỉ mặc định, kiểm tra địa chỉ còn lại được chọn lại phù hợp.

**Kết quả cần thấy:** Không còn địa chỉ đã xóa trong sổ địa chỉ; đơn cũ vẫn giữ địa chỉ lịch sử.

<a id="demo-25"></a>
### 025. Thêm sản phẩm vào giỏ

**Ai làm:** Người mua.

**Cần có:** Đã đăng nhập và SKU còn đủ hàng.

**Các bước:**

1. Mở sản phẩm, chọn size/màu nếu có và nhập số lượng.
2. Bấm Thêm vào giỏ.
3. Mở Giỏ hàng để kiểm tra sản phẩm, lựa chọn, số lượng và shop.

**Kết quả cần thấy:** Dòng hàng đúng SKU xuất hiện; thêm cùng SKU sẽ gộp số lượng theo điều kiện tồn.

**Lưu ý khi demo:** Chưa đăng nhập thì app mời đăng nhập. Thêm vào giỏ chưa trừ kho.

<a id="demo-26"></a>
### 026. Tăng hoặc giảm số lượng trong giỏ

**Ai làm:** Người mua.

**Cần có:** Giỏ đang có hàng.

**Các bước:**

1. Mở giỏ và tăng/giảm số lượng một dòng.
2. Thử tăng vượt tồn nếu muốn demo kiểm tra lỗi.
3. Kiểm tra lại tiền hàng sau cập nhật.

**Kết quả cần thấy:** Số lượng và tổng tiền thay đổi; vượt tồn bị chặn.

**Lưu ý khi demo:** Mỗi dòng tối đa 99 đơn vị; giỏ tối đa 100 SKU khác nhau.

<a id="demo-27"></a>
### 027. Đổi size/màu của hàng trong giỏ

**Ai làm:** Người mua.

**Cần có:** Dòng hàng có các biến thể khác.

**Các bước:**

1. Mở thao tác sửa lựa chọn của dòng hàng.
2. Chọn size/màu còn hàng và lưu.
3. Kiểm tra lựa chọn, giá và số lượng sau đổi.

**Kết quả cần thấy:** Giỏ phản ánh đúng biến thể được chọn; không giữ một lựa chọn không còn mua được.

<a id="demo-28"></a>
### 028. Chọn hàng thanh toán hoặc xóa hàng khỏi giỏ

**Ai làm:** Người mua.

**Cần có:** Giỏ có nhiều dòng để dễ thấy khác biệt.

**Các bước:**

1. Bỏ chọn một dòng, chọn dòng khác hoặc chọn theo shop.
2. Kiểm tra tổng tiền chỉ tính phần đang chọn.
3. Xóa dòng không mua nữa và kiểm tra giỏ.

**Kết quả cần thấy:** Chỉ dòng đang chọn được đưa sang thanh toán; dòng xóa không còn trong giỏ.

<a id="demo-29"></a>
### 029. Mua ngay một sản phẩm

**Ai làm:** Người mua.

**Cần có:** Đã chọn SKU còn hàng.

**Các bước:**

1. Ở chi tiết sản phẩm, bấm Mua ngay.
2. Kiểm tra app chuyển tới thanh toán.
3. Kiểm tra danh sách mua chỉ gồm dòng vừa chọn mua ngay.

**Kết quả cần thấy:** Đi thẳng tới thanh toán qua giỏ; không tự kéo mọi dòng khác trong giỏ vào lần mua này.

<a id="nhom-4"></a>
## 4. Thanh toán và đơn mua

<a id="demo-30"></a>
### 030. Xem trước tiền thanh toán

**Ai làm:** Người mua.

**Cần có:** Đã chọn hàng trong giỏ và có địa chỉ.

**Các bước:**

1. Bấm Thanh toán.
2. Chọn địa chỉ nhận hàng.
3. Tiếp tục để app tính tiền hàng, phí ship, giảm giá và tổng tiền theo từng shop.
4. Kiểm tra lỗi giá thay đổi/hết hàng nếu app thông báo; xử lý rồi thử lại.

**Kết quả cần thấy:** Có bản xem trước hợp lệ trước khi đặt đơn.

**Lưu ý khi demo:** Bản xem trước mặc định sống 15 phút. Phí ship khách thấy hiện lấy từ phí mặc định của shop.

<a id="demo-31"></a>
### 031. Chọn, nhập, bỏ hoặc thay mã giảm giá

**Ai làm:** Người mua.

**Cần có:** Có voucher đang dùng được của shop trong thanh toán.

**Các bước:**

1. Ở thanh toán, xem mã khả dụng hoặc nhập mã.
2. Áp dụng mã và kiểm tra tiền giảm/tổng tiền.
3. Bỏ hoặc thay mã để xem app tính lại.
4. Thử mã hết hạn/không đúng shop để xem thông báo từ chối.

**Kết quả cần thấy:** Tiền giảm đúng điều kiện; mỗi shop chỉ áp dụng một voucher trong cùng thanh toán.

**Lưu ý khi demo:** Xem trước chưa tiêu thụ lượt dùng; đặt đơn mới ghi nhận lượt. Chưa có ví lưu voucher hoặc cộng dồn voucher sàn + shop.

<a id="demo-32"></a>
### 032. Chọn phương thức thanh toán

**Ai làm:** Người mua.

**Cần có:** Đang ở bước thanh toán có bản xem trước hợp lệ.

**Các bước:**

1. Xem các phương thức app trả về.
2. Chọn Thanh toán khi nhận hàng nếu đang khả dụng.
3. Quan sát các phương thức online chưa hoạt động hoặc không được chọn.

**Kết quả cần thấy:** COD dùng được khi mọi shop trong thanh toán cho phép; phương thức chưa hỗ trợ bị khóa/báo không khả dụng.

**Lưu ý khi demo:** MoMo/ZaloPay/VNPay chưa có giao dịch hoàn chỉnh trong code hiện tại.

<a id="demo-33"></a>
### 033. Đặt đơn một shop hoặc nhiều shop

**Ai làm:** Người mua.

**Cần có:** Địa chỉ, hàng và COD đều hợp lệ. Có thể chọn hàng của hai shop để demo tách đơn.

**Các bước:**

1. Kiểm tra toàn bộ số tiền và ghi chú.
2. Bấm Đặt hàng một lần, chờ kết quả.
3. Mở Đơn mua và xem chi tiết đơn vừa tạo.
4. Kiểm tra từng phần hàng theo shop và giỏ sau khi mua.

**Kết quả cần thấy:** Có một đơn tổng, mỗi shop một đơn con. COD trừ tồn; chỉ hàng vừa mua được bỏ khỏi giỏ.

<a id="demo-34"></a>
### 034. Thử lại đặt đơn sau lỗi mạng

**Ai làm:** Người mua.

**Cần có:** Đang đặt đơn; chỉ thử trên dữ liệu demo.

**Các bước:**

1. Gửi đặt đơn từ màn hình hiện tại.
2. Nếu app báo lỗi mạng mà chưa biết đơn tạo chưa, dùng thao tác thử lại của màn đó thay vì tự tạo một thanh toán khác.
3. Mở danh sách đơn để đối chiếu kết quả.

**Kết quả cần thấy:** Cùng một yêu cầu thử lại không tạo thêm đơn trùng.

**Lưu ý khi demo:** Nút có thể bị khóa lúc đang gửi. Đây là kiểm tra chống trùng, không cần bấm đặt liên tục trên dữ liệu thật.

<a id="demo-35"></a>
### 035. Xem danh sách, chi tiết và hành trình đơn mua

**Ai làm:** Người mua.

**Cần có:** Có đơn của chính tài khoản.

**Các bước:**

1. Vào Tài khoản → Đơn mua.
2. Chọn đơn, xem từng đơn shop, hàng hóa, địa chỉ, thanh toán và lịch sử.
3. Nếu có vận đơn, xem mã và các mốc giao hàng.

**Kết quả cần thấy:** Chỉ xem được đơn của mình; đơn nhiều shop có trạng thái riêng từng phần.

<a id="demo-36"></a>
### 036. Khách hủy đơn chưa được xử lý

**Ai làm:** Người mua.

**Cần có:** Có đơn còn cho phép hủy; chọn đơn mới chưa shop xử lý để demo.

**Các bước:**

1. Mở đơn và chọn Hủy đơn.
2. Nhập lý do nếu biểu mẫu yêu cầu, xác nhận.
3. Kiểm tra trạng thái và thông báo.

**Kết quả cần thấy:** Đơn chuyển đã hủy, kho và phần tiền/COD liên quan được xử lý theo luồng hủy.

**Lưu ý khi demo:** Nếu shop đã xử lý làm đơn không còn hủy được, app từ chối. Chưa có quy trình gửi yêu cầu hủy chờ shop duyệt riêng.

<a id="nhom-5"></a>
## 5. Đăng ký mở shop

<a id="demo-37"></a>
### 037. Bắt đầu đăng ký bán và khai hồ sơ shop

**Ai làm:** Người muốn bán hàng.

**Cần có:** Đã có tài khoản, chưa sở hữu shop, chưa có hồ sơ đang xử lý và chưa là người bán đã được duyệt. Tài khoản làm nhân viên các shop khác vẫn được đăng ký shop riêng nếu đủ các điều kiện này.

**Các bước:**

1. Vào Kênh người bán và chọn đăng ký bán hàng.
2. Ở Thông tin shop, nhập tên, email, điện thoại, mô tả và ảnh nếu có.
3. Bấm Lưu & tiếp tục.

**Kết quả cần thấy:** Tạo hồ sơ nháp và chuyển sang bước tiếp theo; shop chưa được bán công khai.

**Lưu ý khi demo:** Mỗi tài khoản chỉ sở hữu một shop. Đã có hồ sơ nháp/bị từ chối thì chọn Tiếp tục đăng ký; hồ sơ chờ duyệt thì xem trạng thái. Shop đã đóng vẫn giữ liên kết chủ sở hữu nên không tự đăng ký shop mới được; màn hình sẽ báo rõ và hướng dẫn liên hệ hỗ trợ. Gửi đồng thời hai yêu cầu đăng ký chỉ tạo một shop, yêu cầu còn lại bị từ chối bằng lỗi nghiệp vụ.

<a id="demo-38"></a>
### 038. Khai địa chỉ lấy hàng

**Ai làm:** Người đăng ký bán.

**Cần có:** Đã có hồ sơ shop nháp.

**Các bước:**

1. Mở bước Địa chỉ lấy hàng.
2. Nhập người liên hệ, số điện thoại và địa chỉ chi tiết; chọn mặc định nếu cần.
3. Lưu và tiếp tục.

**Kết quả cần thấy:** Địa chỉ thuộc hồ sơ/shop được lưu để cấu hình lấy hàng.

<a id="demo-39"></a>
### 039. Chọn hãng vận chuyển cho shop

**Ai làm:** Người đăng ký bán.

**Cần có:** Đã lưu địa chỉ lấy hàng.

**Các bước:**

1. Mở bước Đơn vị vận chuyển.
2. Chọn địa chỉ lấy hàng của shop.
3. Bật ít nhất một hãng khả dụng, chẳng hạn GHN nếu được liệt kê.
4. Lưu và tiếp tục.

**Kết quả cần thấy:** Cấu hình hãng được lưu; bỏ hết hãng thì chưa hoàn thành bước này.

**Lưu ý khi demo:** Bật hãng ở đây chưa tạo vận đơn. Chế độ Giả lập/GHN Staging (môi trường thử nghiệm) được chọn lúc xử lý đơn sau này.

<a id="demo-40"></a>
### 040. Khai thông tin thuế

**Ai làm:** Người đăng ký bán.

**Cần có:** Hồ sơ còn được chỉnh sửa; có bộ thông tin thử phù hợp với loại hình.

**Các bước:**

1. Chọn Cá nhân, Hộ kinh doanh hoặc Doanh nghiệp.
2. Điền các trường bắt buộc tương ứng, địa chỉ đăng ký và email hóa đơn.
3. Nếu loại hình yêu cầu đăng ký kinh doanh, tải giấy tờ và nhập thông tin liên quan.
4. Lưu và tiếp tục.

**Kết quả cần thấy:** Hồ sơ thuế được lưu; thiếu trường bắt buộc thì báo lỗi.

**Lưu ý khi demo:** Đây là khai hồ sơ chờ sàn xét, chưa xác thực tự động với cơ quan thuế.

<a id="demo-41"></a>
### 041. Khai CCCD và tải giấy tờ riêng tư

**Ai làm:** Người đăng ký bán.

**Cần có:** Đã khai thông tin thuế; dùng hồ sơ thử được chuẩn bị cho demo.

**Các bước:**

1. Mở bước định danh.
2. Nhập tên pháp lý và bốn số cuối giấy tờ.
3. Tải ảnh mặt trước, mặt sau và selfie.
4. Lưu và tiếp tục.

**Kết quả cần thấy:** Thông tin được lưu riêng tư; tên không khớp hồ sơ cần đối chiếu thì bị từ chối.

**Lưu ý khi demo:** Upload cần Cloudinary hoạt động. Chưa có OCR/eKYC tự động; sàn xét hồ sơ thủ công.

<a id="demo-42"></a>
### 042. Chấp nhận chính sách và gửi hồ sơ duyệt

**Ai làm:** Người đăng ký bán.

**Cần có:** Các bước trước đã lưu hợp lệ.

**Các bước:**

1. Mở bước Chính sách.
2. Đọc và chấp nhận các chính sách bắt buộc.
3. Kiểm tra các bước đã hoàn thành rồi bấm gửi duyệt.
4. Mở trang trạng thái đăng ký.

**Kết quả cần thấy:** Hồ sơ chuyển Chờ duyệt; không được tiếp tục sửa như hồ sơ nháp.

**Lưu ý khi demo:** Thiếu bước, chưa lưu bước đang điền lại hoặc chưa chấp nhận chính sách thì chưa gửi được.

<a id="demo-43"></a>
### 043. Thoát và tiếp tục hồ sơ đã lưu

**Ai làm:** Người đăng ký bán.

**Cần có:** Hồ sơ đang nháp hoặc bị từ chối.

**Các bước:**

1. Lưu hoàn thành một bước.
2. Thoát khỏi trang đăng ký rồi mở lại.
3. Kiểm tra dữ liệu đã lưu và tiếp tục bước còn thiếu.

**Kết quả cần thấy:** Dữ liệu đã lưu được tải lại từ hệ thống; không cần khai lại mọi bước.

<a id="demo-44"></a>
### 044. Khôi phục hoặc bỏ nội dung đang điền dở

**Ai làm:** Người đăng ký bán.

**Cần có:** Đang ở bước có biểu mẫu nhập; chưa bấm lưu.

**Các bước:**

1. Nhập thử một phần nội dung rồi tải lại trang.
2. Quan sát thông báo khôi phục bản nháp nếu có.
3. Để bỏ phần khôi phục, bấm nút bỏ bản nháp rồi kiểm tra biểu mẫu.

**Kết quả cần thấy:** Có thể điền tiếp nội dung dở hoặc bỏ bản nháp.

**Lưu ý khi demo:** Bản nháp thuộc trình duyệt/tài khoản/hồ sơ/bước; chưa tương đương dữ liệu đã lưu trên máy chủ.

<a id="demo-45"></a>
### 045. Xóa nội dung một bước để điền lại

**Ai làm:** Người đăng ký bán.

**Cần có:** Hồ sơ còn được sửa, đang ở bước có nút Xóa nội dung bước này.

**Các bước:**

1. Mở bước cần khai lại.
2. Bấm Xóa nội dung bước này.
3. Nhập lại các thông tin bắt buộc rồi lưu.
4. Kiểm tra bước hoàn thành trở lại trước khi gửi duyệt.

**Kết quả cần thấy:** Form được đưa về chế độ điền lại; phải lưu lại bước để hoàn thành.

**Lưu ý khi demo:** Thao tác không xóa ngay bản ghi đã lưu trên server. Rời trang khi chưa lưu lại không được hiểu là hồ sơ server đã bị xóa.

<a id="demo-46"></a>
### 046. Điền lại hồ sơ đăng ký từ đầu

**Ai làm:** Người đăng ký bán.

**Cần có:** Hồ sơ nháp/bị từ chối; màn đăng ký có thao tác bắt đầu điền lại.

**Các bước:**

1. Chọn thao tác điền lại từ đầu.
2. Đọc hộp xác nhận và đồng ý.
3. Khai lại lần lượt các bước được đưa về chưa hoàn thành.
4. Lưu từng bước rồi gửi duyệt khi đầy đủ.

**Kết quả cần thấy:** Cho phép nhập lại hồ sơ qua giao diện và yêu cầu hoàn thành lại các bước.

**Lưu ý khi demo:** Không phải xóa hồ sơ/shop cũ khỏi database. Thông tin trên server chỉ được thay khi lưu các bước tương ứng.

<a id="demo-47"></a>
### 047. Xem kết quả và gửi lại hồ sơ bị từ chối

**Ai làm:** Người đăng ký bán.

**Cần có:** Đã gửi hồ sơ; muốn demo nhánh sửa thì sàn từ chối trước.

**Các bước:**

1. Mở Trạng thái đăng ký để xem đang chờ, đã duyệt hay bị từ chối.
2. Nếu bị từ chối, đọc lý do và quay về sửa thông tin liên quan.
3. Lưu lại các bước cần sửa rồi gửi duyệt lần nữa.

**Kết quả cần thấy:** Hồ sơ sửa hợp lệ quay về hàng chờ duyệt.

<a id="demo-48"></a>
### 048. Sàn xem và duyệt người bán

**Ai làm:** Người có quyền duyệt người bán.

**Cần có:** Có hồ sơ Chờ duyệt đầy đủ.

**Các bước:**

1. Đăng nhập admin → Duyệt hồ sơ bán hàng.
2. Chọn hồ sơ, đọc thông tin shop, thuế, định danh và mở giấy tờ cần xem.
3. Chọn duyệt, nhập ghi chú nếu có và xác nhận.
4. Đăng nhập lại phía người bán để xem shop.

**Kết quả cần thấy:** Hồ sơ được duyệt, shop hoạt động và người bán có thể vào quản lý shop.

<a id="demo-49"></a>
### 049. Sàn từ chối người bán

**Ai làm:** Người có quyền duyệt người bán.

**Cần có:** Có hồ sơ Chờ duyệt để thử nhánh từ chối.

**Các bước:**

1. Mở hồ sơ trong admin.
2. Chọn từ chối, nhập lý do rõ phần cần sửa.
3. Xác nhận rồi kiểm tra trạng thái và thông báo cho người đăng ký.

**Kết quả cần thấy:** Hồ sơ thành bị từ chối; người bán đọc lý do và sửa/gửi lại được.

<a id="nhom-6"></a>
## 6. Quản lý shop và nhân viên

<a id="demo-50"></a>
### 050. Chọn shop đang làm việc

**Ai làm:** Chủ hoặc nhân viên shop.

**Cần có:** Có ít nhất một shop được tham gia; hai shop sẽ dễ demo đổi shop.

**Các bước:**

1. Vào Kênh người bán.
2. Mở bộ chọn shop trên thanh đầu trang hoặc danh sách shop.
3. Chọn shop cần làm việc.
4. Mở danh sách hàng/đơn để kiểm tra dữ liệu.

**Kết quả cần thấy:** Chỉ xem dữ liệu của shop đang chọn; chỉ chọn được shop mình được tham gia.

<a id="demo-51"></a>
### 051. Sửa hồ sơ và ảnh shop

**Ai làm:** Chủ/người có quyền sửa hồ sơ shop.

**Cần có:** Shop hoạt động.

**Các bước:**

1. Vào Hồ sơ shop.
2. Sửa tên, mô tả, liên hệ, địa chỉ lấy hàng hoặc thông tin được biểu mẫu cho phép.
3. Tải logo/ảnh bìa nếu cần.
4. Lưu rồi mở trang công khai của shop để kiểm tra.

**Kết quả cần thấy:** Thông tin được lưu; các phần công khai cập nhật theo hồ sơ mới.

<a id="demo-52"></a>
### 052. Cài đặt bán hàng của shop

**Ai làm:** Chủ/người có quyền cài đặt.

**Cần có:** Shop hoạt động.

**Các bước:**

1. Vào Cài đặt bán hàng.
2. Sửa thời gian xử lý, thời hạn trả hàng và phí ship mặc định.
3. Bật/tắt nhận COD hoặc tự động nhận đơn.
4. Lưu và dùng một đơn mới để kiểm tra cấu hình.

**Kết quả cần thấy:** Cấu hình mới được áp dụng cho luồng tương ứng.

**Lưu ý khi demo:** Đổi thời hạn trả không mở lại hạn của đơn đã giao. Tắt COD ở một shop có thể làm thanh toán nhiều shop chứa shop đó không dùng COD được.

<a id="demo-53"></a>
### 053. Mời nhân viên vào shop

**Ai làm:** Chủ/người có quyền mời nhân viên.

**Cần có:** Người được mời có tài khoản đang hoạt động; không phải chủ đang tự mời mình.

**Các bước:**

1. Vào Nhân viên của đúng shop.
2. Nhập email tài khoản cần mời và chọn vai trò nhân viên.
3. Gửi lời mời rồi kiểm tra trạng thái chờ.

**Kết quả cần thấy:** Có lời mời cho đúng tài khoản; chưa chấp nhận thì chưa được làm nhân viên hoạt động.

**Lưu ý khi demo:** Hiện shop có chủ và nhân viên; không có trình chia bộ quyền tùy chỉnh từng nhân viên hoàn chỉnh.

<a id="demo-54"></a>
### 054. Chấp nhận hoặc từ chối lời mời nhân viên

**Ai làm:** Người nhận lời mời.

**Cần có:** Đã có lời mời từ shop.

**Các bước:**

1. Đăng nhập tài khoản người nhận, vào Kênh người bán → Lời mời.
2. Chọn Chấp nhận để vào shop; hoặc dùng một lời mời khác để thử Từ chối.
3. Kiểm tra bộ chọn shop và trạng thái lời mời.

**Kết quả cần thấy:** Chấp nhận thì shop xuất hiện trong danh sách được tham gia; từ chối thì không có quyền vận hành shop đó.

<a id="demo-55"></a>
### 055. Xem, gỡ nhân viên và mời lại

**Ai làm:** Chủ/người có quyền quản lý nhân viên.

**Cần có:** Shop có nhân viên để thử.

**Các bước:**

1. Vào Nhân viên, xem vai trò/trạng thái thành viên.
2. Chọn gỡ một nhân viên và xác nhận.
3. Thử đăng nhập tài khoản vừa bị gỡ để kiểm tra không còn thao tác shop được.
4. Muốn mời lại thì gửi lời mời mới và để tài khoản đó chấp nhận.

**Kết quả cần thấy:** Quyền bị thu hồi khi gỡ; mời lại không tự cấp quyền ngay trước khi chấp nhận.

**Lưu ý khi demo:** Không gỡ chủ shop như nhân viên thông thường.

<a id="demo-56"></a>
### 056. Nhân viên tự rời shop

**Ai làm:** Nhân viên shop.

**Cần có:** Đang là thành viên hoạt động, không phải chủ.

**Các bước:**

1. Vào Kênh người bán → Các shop của tôi.
2. Chọn Rời shop ở shop muốn rời và xác nhận.
3. Kiểm tra danh sách shop và thử mở lại dữ liệu shop vừa rời.

**Kết quả cần thấy:** Không còn tư cách nhân viên hoạt động của shop đó.

**Lưu ý khi demo:** Chủ không được rời như nhân viên; phải chuyển sở hữu hoặc xử lý đóng shop.

<a id="demo-57"></a>
### 057. Tạo yêu cầu chuyển chủ shop

**Ai làm:** Chủ hiện tại.

**Cần có:** Người nhận là thành viên hoạt động, có hồ sơ người bán được duyệt và chưa sở hữu shop khác.

**Các bước:**

1. Vào Chuyển quyền sở hữu.
2. Chọn người nhận và quyết định giữ chủ cũ làm nhân viên hay không.
3. Gửi yêu cầu rồi xem trạng thái chờ người nhận.

**Kết quả cần thấy:** Chưa đổi chủ ngay; tạo yêu cầu có thời hạn cho người nhận quyết định.

<a id="demo-58"></a>
### 058. Chấp nhận, từ chối hoặc hủy chuyển chủ

**Ai làm:** Người nhận hoặc chủ tạo yêu cầu.

**Cần có:** Đang có yêu cầu chuyển chủ còn hiệu lực.

**Các bước:**

1. Người nhận vào Lời mời, mở yêu cầu và chọn Chấp nhận hoặc Từ chối.
2. Để thử nhánh hủy, chủ tạo một yêu cầu khác rồi hủy trước khi người nhận quyết định.
3. Sau chấp nhận, kiểm tra chủ mới và quyền của chủ cũ theo lựa chọn ban đầu.

**Kết quả cần thấy:** Chỉ đổi chủ khi người nhận chấp nhận hợp lệ; từ chối/hủy không đổi chủ.

**Lưu ý khi demo:** Phần tái xác minh hồ sơ pháp lý/tài khoản ngân hàng theo chủ mới chưa hoàn chỉnh.

<a id="demo-59"></a>
### 059. Chủ đóng shop

**Ai làm:** Chủ shop.

**Cần có:** Chỉ dùng shop thử; tránh demo trên shop còn đơn cần xử lý.

**Các bước:**

1. Vào Kênh người bán → Hồ sơ shop.
2. Chọn Đóng shop và xác nhận.
3. Kiểm tra trạng thái và khả năng thao tác/bán hàng sau khi đóng.

**Kết quả cần thấy:** Shop thành đã đóng và không còn hoạt động bán bình thường. Trong Các shop của tôi, shop đã đóng không còn nút Vào shop khả dụng; màn đăng ký báo rõ chưa thể tạo shop mới với tài khoản này.

**Lưu ý khi demo:** Chưa có quy trình xử lý đầy đủ mọi đơn, trả hàng và tài chính còn mở trước khi đóng. Không dùng thao tác này trên shop chính để thử.

<a id="demo-60"></a>
### 060. Sàn khóa, khôi phục hoặc đóng shop

**Ai làm:** Admin/người có quyền xử lý shop.

**Cần có:** Có shop thử ở trạng thái phù hợp.

**Các bước:**

1. Vào admin → Shop, chọn shop.
2. Chọn tạm khóa, nhập lý do và xác nhận.
3. Thử khôi phục shop bị khóa để kiểm tra nhánh mở lại.
4. Nếu cần thử đóng, dùng shop thử riêng và chọn đóng kèm lý do.

**Kết quả cần thấy:** Trạng thái đổi đúng hành động; shop bị khóa không thao tác bán bình thường được.

**Lưu ý khi demo:** Khôi phục shop bị khóa khác với mở lại shop đã đóng; không giả định mọi trạng thái đều có nút mở lại.

<a id="nhom-7"></a>
## 7. Sản phẩm, ảnh và tồn kho

<a id="demo-61"></a>
### 061. Tạo sản phẩm nháp và SKU

**Ai làm:** Chủ/nhân viên có quyền hàng hóa.

**Cần có:** Shop hoạt động; có danh mục để chọn.

**Các bước:**

1. Vào Sản phẩm → Thêm sản phẩm.
2. Nhập thông tin hàng, danh mục, mô tả và các thông tin biểu mẫu yêu cầu.
3. Nhập size, bấm chọn các màu có tên như Đen, Trắng, Đỏ, Xanh. Có thể nhập tên màu khác; không cần chọn mã RGB.
4. Nhập giá bán, giá trước giảm nếu có và tồn kho. Nếu các dòng giống nhau, điền phần nhập nhanh rồi bấm Áp dụng cho tất cả. Bật Hiện cân nặng và mức cảnh báo khi cần sửa hai thông tin này.
5. Chọn màu dành cho ảnh rồi tải ảnh lên. Có thể đổi màu bằng danh sách dưới từng ảnh; chọn một ảnh chính.
6. Bấm Lưu bản nháp.

**Kết quả cần thấy:** Sản phẩm được tạo nháp, chưa tự xuất hiện như hàng đang bán.

**Lưu ý khi demo:** Mã nội bộ được sinh tự động. Có thể sửa SKU gợi ý nhưng không trùng SKU khác trong cùng shop; hai shop được dùng cùng SKU.

<a id="demo-62"></a>
### 062. Sửa thông tin sản phẩm

**Ai làm:** Chủ/nhân viên có quyền sửa hàng.

**Cần có:** Đã có sản phẩm được phép sửa.

**Các bước:**

1. Mở sản phẩm trong Kênh người bán.
2. Sửa tên, mô tả hoặc các trường cần đổi.
3. Lưu và mở lại để kiểm tra.

**Kết quả cần thấy:** Thông tin mới được lưu; đơn đã đặt vẫn giữ tên/giá lịch sử.

**Lưu ý khi demo:** Hàng bị sàn ẩn/gỡ bị giới hạn chỉnh sửa. Nếu người khác sửa trước, app có thể yêu cầu tải lại.

<a id="demo-63"></a>
### 063. Thêm hoặc sửa biến thể

**Ai làm:** Chủ/nhân viên có quyền sửa hàng.

**Cần có:** Sản phẩm đã có thuộc tính size/màu phù hợp.

**Các bước:**

1. Mở phần biến thể của sản phẩm.
2. Thêm tổ hợp mới hoặc sửa thông tin SKU theo biểu mẫu cho phép.
3. Kiểm tra mã, lựa chọn và thông tin rồi lưu.

**Kết quả cần thấy:** Có SKU hợp lệ; tổ hợp trùng hoặc chọn thuộc tính không có bị từ chối.

<a id="demo-64"></a>
### 064. Đổi giá bán và giá trước giảm

**Ai làm:** Chủ/nhân viên có quyền sửa giá.

**Cần có:** Có SKU để sửa.

**Các bước:**

1. Vào Sản phẩm, mở sản phẩm cần sửa, tới Phân loại hàng & giá.
2. Chỉ sửa một SKU thì bấm Giá tại dòng đó. Sửa nhiều SKU thì bấm Sửa giá nhiều phân loại.
3. Nhập giá riêng từng dòng, hoặc điền giá ở phần nhập nhanh rồi bấm Áp dụng cho tất cả. Ô để trống giữ nguyên từng dòng; muốn xóa giá trước giảm đồng loạt thì chọn Bỏ giá trước giảm cho tất cả.
4. Bấm Lưu bảng giá nếu đang sửa nhiều dòng; hoặc Lưu trong hộp thoại sửa một dòng.
5. Tải lại trang và mở sản phẩm công khai để kiểm tra.

**Kết quả cần thấy:** Giá công khai cập nhật; giá trước giảm thấp hơn giá bán bị từ chối.

**Lưu ý khi demo:** Giá mới không làm đổi tiền của đơn đã đặt. Bảng giá nhiều dòng được lưu cùng một lượt; có dòng không hợp lệ thì không lưu một phần của bảng.

<a id="demo-65"></a>
### 065. Bật hoặc tắt SKU

**Ai làm:** Chủ/nhân viên có quyền sửa SKU.

**Cần có:** Nên có sản phẩm nhiều SKU để demo.

**Các bước:**

1. Mở danh sách biến thể.
2. Tắt một SKU đang hoạt động và lưu.
3. Mở trang mua để kiểm tra không chọn mua SKU đó được.
4. Bật lại để kiểm tra nhánh khôi phục.

**Kết quả cần thấy:** SKU bật/tắt đúng trạng thái.

**Lưu ý khi demo:** Không tắt được SKU hoạt động cuối cùng của sản phẩm đang bán.

<a id="demo-66"></a>
### 066. Tải ảnh, chọn ảnh chính, sắp xếp và xóa ảnh

**Ai làm:** Chủ/nhân viên có quyền sửa hàng.

**Cần có:** Cloudinary đã cấu hình; có ảnh thử.

**Các bước:**

1. Mở sản phẩm, tới Hình ảnh. Khi tạo mới, chọn size/màu ở phần phía trên trước.
2. Tại Ảnh tải lên dành cho, chọn Đỏ, Trắng hoặc màu cần dùng rồi chọn ảnh từ máy. Chọn Ảnh chung nếu ảnh dùng giới thiệu chung.
3. Muốn gắn lại ảnh đã có, đổi lựa chọn ngay dưới ảnh. Mọi size cùng màu dùng chung ảnh; không cần tải lại ảnh cho từng size.
4. Chọn ảnh chính bằng nút ngôi sao. Ảnh của một màu vẫn có thể làm ảnh chính toàn sản phẩm.
5. Dùng nút mũi tên để đổi thứ tự; thử xóa một ảnh phụ.
6. Tải lại trang để kiểm tra. Mở trang mua, bấm màu tương ứng và kiểm tra ảnh lớn; thêm đúng phân loại vào giỏ để kiểm tra ảnh trong giỏ.

**Kết quả cần thấy:** Màu của ảnh, ảnh chính và thứ tự đúng sau tải lại. Trang mua và giỏ dùng đúng ảnh của màu đã chọn nếu màu đó đã có ảnh.

**Lưu ý khi demo:** Tối đa 30 ảnh/sản phẩm. Muốn xóa ảnh chính của hàng đang bán thì đặt ảnh chính khác trước. Nếu bỏ một màu lúc tạo sản phẩm, phải chọn lại màu cho các ảnh đang gắn với màu đó hoặc chuyển sang Ảnh chung trước khi lưu. Chức năng ảnh theo màu cần backend mới với migration V33.

<a id="demo-67"></a>
### 067. Đăng bán sản phẩm

**Ai làm:** Chủ/nhân viên có quyền đăng bán.

**Cần có:** Có hàng nháp/ngừng bán, ảnh chính, ít nhất một SKU hoạt động và dữ liệu kho.

**Các bước:**

1. Mở sản phẩm hoặc danh sách sản phẩm.
2. Chọn Đăng bán.
3. Mở danh sách hàng hoặc trang công khai của shop để tìm hàng vừa đăng.

**Kết quả cần thấy:** Sản phẩm thành đang bán và xuất hiện công khai nếu shop đủ điều kiện.

**Lưu ý khi demo:** Hiện không phải gửi mọi sản phẩm cho admin duyệt trước. Có bản ghi kho không có nghĩa chắc chắn còn hàng để đặt.

<a id="demo-68"></a>
### 068. Ngừng bán và đăng lại

**Ai làm:** Chủ/nhân viên có quyền đăng bán.

**Cần có:** Có sản phẩm đang bán.

**Các bước:**

1. Chọn Ngừng bán và xác nhận.
2. Kiểm tra sản phẩm không còn được mua như hàng hoạt động.
3. Mở lại sản phẩm và đăng bán lại nếu vẫn đủ điều kiện.

**Kết quả cần thấy:** Ngừng bán không xóa dữ liệu đơn cũ; đăng lại được theo điều kiện.

<a id="demo-69"></a>
### 069. Điều chỉnh tồn thực tế

**Ai làm:** Chủ/nhân viên có quyền kho.

**Cần có:** Có SKU và quyền điều chỉnh tồn.

**Các bước:**

1. Vào Tồn kho, chọn SKU.
2. Nhập tồn thực tế, ngưỡng cảnh báo và ghi chú nếu có.
3. Lưu và kiểm tra số lượng khả dụng/cảnh báo.

**Kết quả cần thấy:** Tồn được cập nhật và có lịch sử điều chỉnh.

**Lưu ý khi demo:** Không đặt tồn thực tế thấp hơn lượng đang giữ chỗ.

<a id="demo-70"></a>
### 070. Kiểm tra kho đi theo đơn và hàng trả

**Ai làm:** Chủ/nhân viên kho phối hợp người mua.

**Cần có:** Có SKU biết trước lượng tồn và dùng đơn thử.

**Các bước:**

1. Ghi lại tồn, để khách đặt một đơn COD và xem tồn giảm.
2. Dùng đơn thử khác còn hủy được, hủy rồi xem tồn được trả lại.
3. Với yêu cầu trả hàng hợp lệ, nhận hàng trả và xem lượng nhập lại.

**Kết quả cần thấy:** Đặt/hủy/nhận trả tạo biến động phù hợp; nhận trả lặp không cộng kho hai lần.

**Lưu ý khi demo:** Kiện hãng hoàn do giao thất bại chưa có bước nhận hoàn/đóng luồng đầy đủ như trả hàng do khách tạo.

<a id="demo-71"></a>
### 071. Người mua báo vi phạm sản phẩm

**Ai làm:** Người mua.

**Cần có:** Sản phẩm đang bán và không phải hàng của chính chủ đang tự báo.

**Các bước:**

1. Mở sản phẩm, chọn báo cáo vi phạm.
2. Chọn lý do, nhập mô tả rồi gửi.
3. Kiểm tra thông báo tiếp nhận.

**Kết quả cần thấy:** Có báo cáo để sàn xử lý; không tự ẩn sản phẩm chỉ vì khách gửi báo cáo.

<a id="demo-72"></a>
### 072. Sàn xử lý sản phẩm bị báo cáo

**Ai làm:** Người có quyền kiểm duyệt sản phẩm.

**Cần có:** Có hồ sơ vi phạm còn mở.

**Các bước:**

1. Vào admin → Sản phẩm bị báo cáo, mở hồ sơ.
2. Xem hàng và lý do, chọn cảnh báo/ẩn/gỡ/khôi phục hoặc bác báo cáo khi phù hợp.
3. Nhập lý do và xác nhận.
4. Mở lại hàng/phía shop để kiểm tra kết quả.

**Kết quả cần thấy:** Báo cáo và sản phẩm đổi theo quyết định; có thông báo/lịch sử.

**Lưu ý khi demo:** Cảnh báo, ẩn, gỡ và bác báo cáo là các kết quả khác nhau; không phải trạng thái nào cũng cho mọi hành động.

<a id="nhom-8"></a>
## 8. Mã giảm giá của shop

<a id="demo-73"></a>
### 073. Tạo voucher

**Ai làm:** Chủ/nhân viên có quyền mã giảm giá.

**Cần có:** Shop hoạt động.

**Các bước:**

1. Vào Mã giảm giá, chọn tạo mới.
2. Nhập mã, tên; chọn giảm tiền hàng hoặc phí ship.
3. Chọn giảm phần trăm hoặc số tiền cố định; nhập mức giảm/trần giảm nếu có.
4. Khai đơn tối thiểu, tổng lượt, lượt mỗi người, giờ bắt đầu/kết thúc và trạng thái bật.
5. Lưu.

**Kết quả cần thấy:** Có mã thuộc shop; cấu hình thiếu/sai bị từ chối.

**Lưu ý khi demo:** Ngày kết thúc phải sau bắt đầu. Hiện chưa có luồng voucher do sàn tài trợ hoàn chỉnh.

<a id="demo-74"></a>
### 074. Xem và sửa voucher

**Ai làm:** Chủ/nhân viên có quyền mã giảm giá.

**Cần có:** Đã có voucher.

**Các bước:**

1. Mở danh sách, xem chi tiết mã và số lượt dùng.
2. Chọn sửa tên/điều kiện/mức giảm/thời gian theo biểu mẫu.
3. Lưu và xem lại.

**Kết quả cần thấy:** Cấu hình mới được lưu; không được hạ tổng lượt xuống dưới số lượt đã sử dụng.

**Lưu ý khi demo:** Không có thao tác đổi mã đã tạo hoặc xóa voucher trong luồng hiện tại.

<a id="demo-75"></a>
### 075. Tạm tắt và bật lại voucher

**Ai làm:** Chủ/nhân viên có quyền mã giảm giá.

**Cần có:** Có voucher để thử.

**Các bước:**

1. Chọn tắt voucher trong danh sách.
2. Dùng thanh toán mới để kiểm tra mã không áp dụng được.
3. Bật lại và thử khi mã vẫn còn thời gian/lượt dùng.

**Kết quả cần thấy:** Mã tắt không dùng cho thanh toán mới; bật lại vẫn phải đáp ứng thời gian và hạn mức.

**Lưu ý khi demo:** Tắt không sửa lại số tiền của đơn đã đặt.

<a id="demo-76"></a>
### 076. Kiểm tra lượt dùng và trả lượt khi hủy đơn

**Ai làm:** Chủ shop phối hợp người mua.

**Cần có:** Có voucher biết trước số lượt đã dùng.

**Các bước:**

1. Khách áp dụng mã ở thanh toán và xem trước; shop kiểm tra chưa bị trừ lượt chỉ vì xem trước.
2. Khách đặt đơn thành công; shop kiểm tra lượt dùng tăng.
3. Hủy đơn đủ điều kiện rồi kiểm tra lượt được giải phóng theo luồng hủy.

**Kết quả cần thấy:** Lượt gắn với đơn thành công và được giải phóng theo điều kiện hủy, không trừ lặp do bấm thử lại.

**Lưu ý khi demo:** Trả hàng/hoàn tiền là luồng khác với hủy đơn; không mặc định coi mọi khoản hoàn là trả lại lượt voucher.

<a id="nhom-9"></a>
## 9. Shop xử lý đơn và vận chuyển

<a id="demo-77"></a>
### 077. Xem và xác nhận đơn shop

**Ai làm:** Chủ/nhân viên xử lý đơn.

**Cần có:** Khách đã đặt đơn chứa hàng của shop.

**Các bước:**

1. Vào Kênh người bán → Tất cả đơn hàng.
2. Lọc đơn chờ xác nhận, mở chi tiết.
3. Kiểm tra sản phẩm, người nhận, tiền và ghi chú.
4. Bấm xác nhận đơn, thêm ghi chú người bán nếu cần.

**Kết quả cần thấy:** Đơn chuyển sang Đang chuẩn bị hàng và khách nhận thông báo.

**Lưu ý khi demo:** Nếu shop bật tự nhận đơn thì đơn đã vào chuẩn bị ngay, không cần bấm xác nhận lần nữa.

<a id="demo-78"></a>
### 078. Đánh dấu đã đóng gói, chờ lấy hàng

**Ai làm:** Chủ/nhân viên xử lý đơn.

**Cần có:** Đơn đang chuẩn bị hàng.

**Các bước:**

1. Chuẩn bị hàng của đơn thử.
2. Trong chi tiết đơn, chọn thao tác sẵn sàng giao/chờ lấy hàng sau đóng gói.
3. Kiểm tra phần yêu cầu vận chuyển.

**Kết quả cần thấy:** Đơn chuyển Chờ lấy hàng, đủ điều kiện yêu cầu vận chuyển.

<a id="demo-79"></a>
### 079. Shop hủy một đơn con

**Ai làm:** Chủ/nhân viên xử lý đơn.

**Cần có:** Chọn đơn thử còn cho phép hủy, ưu tiên chưa tạo vận đơn.

**Các bước:**

1. Mở đơn của shop và chọn Hủy.
2. Nhập lý do, xác nhận.
3. Kiểm tra trạng thái đơn con, kho và đơn tổng phía khách.

**Kết quả cần thấy:** Phần đơn shop bị hủy; các shop khác trong cùng đơn không tự bị hủy theo.

**Lưu ý khi demo:** Lỗi hiện có: đã có vận đơn vẫn có trường hợp hủy đơn được nhưng vận đơn không hủy theo. Không dùng ca này để khẳng định hủy vận đơn đã hoàn chỉnh.

<a id="demo-80"></a>
### 080. Xin báo giá vận chuyển

**Ai làm:** Chủ/nhân viên có quyền yêu cầu vận chuyển.

**Cần có:** Đơn đã đóng gói; shop có hãng và địa chỉ lấy hàng.

**Các bước:**

1. Mở chi tiết đơn, tới phần yêu cầu vận chuyển.
2. Chọn hãng đã bật và chế độ Giả lập (MOCK) để demo miễn phí.
3. Nhập khối lượng, dài/rộng/cao.
4. Bấm báo giá và xem kết quả.

**Kết quả cần thấy:** Hiển thị phí báo giá; chưa tạo vận đơn chỉ vì xin giá.

**Lưu ý khi demo:** Phí hãng này tách với phí ship khách đã thấy khi thanh toán.

<a id="demo-81"></a>
### 081. Tạo yêu cầu vận chuyển và thử lại

**Ai làm:** Chủ/nhân viên có quyền vận chuyển.

**Cần có:** Đơn Chờ lấy hàng, thông tin kiện hợp lệ.

**Các bước:**

1. Chọn hãng và Giả lập (MOCK), điền thông tin kiện.
2. Bấm tạo yêu cầu vận chuyển.
3. Ghi lại mã vận đơn và tên đơn shop.
4. Nếu lỗi mạng, thử lại từ đơn đó rồi kiểm tra không sinh hai vận đơn.

**Kết quả cần thấy:** Có vận đơn gắn với đơn shop; trạng thái tạo thành công chưa đồng nghĩa hãng đã lấy hàng.

**Lưu ý khi demo:** Nếu chọn MANUAL phải nhập mã vận đơn ngoài hệ thống. Nếu kết quả tạo còn chưa rõ, không tự tạo một đơn mới để tránh trùng.

<a id="demo-82"></a>
### 082. Shop xem trạng thái và lịch sử vận đơn

**Ai làm:** Chủ/nhân viên được xem đơn.

**Cần có:** Đã có vận đơn.

**Các bước:**

1. Mở chi tiết đơn shop.
2. Xem mã vận đơn, chế độ, trạng thái và lịch sử.
3. Sau khi vận hành cập nhật, tải lại để xem mốc mới.

**Kết quả cần thấy:** Shop thấy hành trình nhưng không có quyền tự xác nhận giao thành công hoặc đối soát COD.

<a id="demo-83"></a>
### 083. Vận hành mô phỏng lấy hàng và giao hàng

**Ai làm:** Admin/vận hành có quyền vận chuyển.

**Cần có:** Có vận đơn Giả lập hoặc Thủ công (MANUAL); dùng mã đã ghi từ shop.

**Các bước:**

1. Vào admin → Vận chuyển, tìm và mở vận đơn.
2. Chọn trạng thái tương ứng Đã lấy hàng, nhập vị trí/mô tả nếu cần, gửi sự kiện.
3. Cập nhật tiếp Đang vận chuyển/Đang giao và cuối cùng Đã giao.
4. Quay lại đơn shop và đơn mua để kiểm tra từng mốc.

**Kết quả cần thấy:** Lấy hàng làm đơn thành Đang giao; giao thành công làm đơn Đã giao và ghi nhận COD đã thu.

**Lưu ý khi demo:** Chỉ admin/vận hành được mô phỏng. GHN Staging (môi trường thử nghiệm) không được cập nhật thành công bằng chức năng mô phỏng. Các mốc không hợp lệ có thể bị từ chối.

<a id="demo-84"></a>
### 084. Đồng bộ trạng thái GHN Staging (môi trường thử nghiệm)

**Ai làm:** Vận hành có quyền vận chuyển.

**Cần có:** Có token/ShopId Staging (môi trường thử nghiệm) đã cấu hình và vận đơn Staging (môi trường thử nghiệm) hợp lệ.

**Các bước:**

1. Shop tạo yêu cầu với GHN Staging (môi trường thử nghiệm) khi cấu hình sẵn sàng.
2. Vận hành mở vận đơn trong admin.
3. Bấm Đồng bộ để đọc trạng thái từ GHN.
4. Kiểm tra trạng thái/lịch sử được cập nhật theo hãng.

**Kết quả cần thấy:** App lấy trạng thái Staging (môi trường thử nghiệm) từ GHN; không tự chọn Đã giao thay hãng.

**Lưu ý khi demo:** Nếu chưa có cấu hình thì đánh dấu chưa demo được phần live Staging (môi trường thử nghiệm). Không dùng tài khoản/cấu hình Production.

<a id="demo-85"></a>
### 085. Nhận cập nhật tự động từ hãng

**Ai làm:** Hệ thống.

**Cần có:** Webhook hoặc polling GHN Staging (môi trường thử nghiệm) đã được người vận hành cấu hình.

**Các bước:**

1. Để trạng thái vận đơn Staging (môi trường thử nghiệm) thay đổi ở nguồn hãng theo điều kiện thử nghiệm của hãng.
2. Chờ webhook hoặc chu kỳ đồng bộ đã bật.
3. Mở lại vận đơn để xem sự kiện và trạng thái.

**Kết quả cần thấy:** Sự kiện hợp lệ được áp dụng; sự kiện trùng/cũ không làm cộng tiền hoặc cập nhật lặp.

**Lưu ý khi demo:** Không có nút mô phỏng webhook cho người mua/shop. Chưa cấu hình hoặc hãng không phát sự kiện thì không thể demo bằng cách chỉ chờ trên giao diện.

<a id="demo-86"></a>
### 086. Shop báo sai lệch vận chuyển

**Ai làm:** Chủ/nhân viên có quyền báo sai lệch.

**Cần có:** Đơn có vận đơn.

**Các bước:**

1. Trong chi tiết đơn, mở thao tác báo sai lệch.
2. Nhập lý do thử, ví dụ hành trình không khớp, rồi gửi.
3. Kiểm tra hồ sơ đang mở.

**Kết quả cần thấy:** Có báo sai lệch để vận hành xem; shop không tự sửa sự kiện hãng.

<a id="demo-87"></a>
### 087. Vận hành giải quyết sai lệch

**Ai làm:** Vận hành có quyền vận chuyển.

**Cần có:** Có hồ sơ sai lệch đang mở.

**Các bước:**

1. Vào admin → Sai lệch vận chuyển.
2. Mở hồ sơ, xem đơn và lý do.
3. Nhập kết quả xử lý rồi xác nhận giải quyết.

**Kết quả cần thấy:** Hồ sơ chuyển đã giải quyết; phần chặn nghiệp vụ liên quan không còn do hồ sơ OPEN đó.

**Lưu ý khi demo:** Đây chưa phải hệ thống tự đòi bồi thường từ hãng.

<a id="demo-88"></a>
### 088. Giao thất bại, giao lại hoặc hoàn về shop

**Ai làm:** Vận hành mô phỏng, shop/người mua theo dõi.

**Cần có:** Dùng một vận đơn Giả lập riêng đã được lấy hàng.

**Các bước:**

1. Ở admin, cập nhật Giao không thành công.
2. Thử nhánh giao lại bằng cách đưa về trạng thái đang giao hợp lệ rồi Đã giao.
3. Dùng vận đơn khác để thử Đang hoàn → Đã hoàn về.
4. Xem COD, đơn shop và lịch sử sau từng nhánh.

**Kết quả cần thấy:** Giao lại có thể đi tới đã giao; hoàn về ghi nhận trạng thái và COD thất bại theo điều kiện.

**Lưu ý khi demo:** Nhánh hãng hoàn về hiện còn thiếu bước nhận kiện hoàn/nhập kho/đóng đơn: có thể shipment đã RETURNED nhưng đơn shop vẫn SHIPPED.

<a id="nhom-10"></a>
## 10. COD, nhận hàng và quyết toán

<a id="demo-89"></a>
### 089. Kiểm tra COD tự ghi nhận sau giao thành công

**Ai làm:** Vận hành/admin, shop chỉ xem.

**Cần có:** Có đơn COD được hãng/giả lập báo đã giao.

**Các bước:**

1. Mở admin → Thu hộ COD, tìm khoản của đơn shop.
2. Kiểm tra số tiền dự kiến và đã thu.
3. Mở chi tiết/lịch sử thu hộ.

**Kết quả cần thấy:** Sau sự kiện đã giao hợp lệ, COD thường đã chuyển Đã thu; shop không phải tự bấm xác nhận thu.

<a id="demo-90"></a>
### 090. Ghi nhận thu COD thủ công hoặc thu thất bại

**Ai làm:** Vận hành có quyền thu COD.

**Cần có:** Có khoản ở trạng thái cho phép; chỉ dùng dữ liệu thử.

**Các bước:**

1. Vào admin → Thu hộ COD, chọn khoản phù hợp.
2. Nếu nút Xác nhận đã thu khả dụng, nhập đúng số tiền, tham chiếu và xác nhận.
3. Với khoản khác còn chờ thu và đủ điều kiện, thử Thu thất bại, nhập lý do.
4. Kiểm tra lịch sử từng khoản.

**Kết quả cần thấy:** Thao tác hợp lệ được lưu; số tiền sai hoặc đơn chưa đủ điều kiện bị chặn.

**Lưu ý khi demo:** Nếu hệ thống đã ghi Đã thu sau giao hàng thì không cần và có thể không có nút thu lại.

<a id="demo-91"></a>
### 091. Tài chính đối soát COD

**Ai làm:** Admin/người có quyền đối soát COD.

**Cần có:** Khoản COD đang Đã thu.

**Các bước:**

1. Vào admin → Thu hộ COD.
2. Lọc/ tìm khoản của đơn thử rồi bấm Đối soát.
3. Nhập mã tham chiếu nội bộ rõ là demo, ghi chú nếu cần.
4. Xác nhận rồi xem trạng thái và lịch sử.

**Kết quả cần thấy:** Khoản chuyển Đã đối soát; chưa tự có tiền rút cho shop chỉ vì bấm đối soát.

**Lưu ý khi demo:** App chưa xác minh mã với sao kê/hãng. Mã demo không phải chứng từ tiền thật đã về.

<a id="demo-92"></a>
### 092. Khách xác nhận đã nhận hàng

**Ai làm:** Người mua.

**Cần có:** Đơn đã được hãng báo Đã giao, không có trả hàng/sai lệch đang mở.

**Các bước:**

1. Vào Đơn mua, mở đúng đơn và phần shop.
2. Kiểm tra hàng xong rồi bấm Đã nhận được hàng.
3. Kiểm tra trạng thái phần đơn đó và các nút tiếp theo.

**Kết quả cần thấy:** Đơn shop thành Hoàn thành.

**Lưu ý khi demo:** Bấm xác nhận sẽ đóng quyền tạo yêu cầu trả hàng mới theo code hiện tại. Muốn demo trả hàng thì dùng đơn khác và đừng bấm nút này trước.

<a id="demo-93"></a>
### 093. Đơn tự hoàn tất khi khách không bấm nhận

**Ai làm:** Hệ thống; người demo theo dõi.

**Cần có:** Đã giao, không có khiếu nại đang mở, đã hết hạn riêng của đơn.

**Các bước:**

1. Giữ đơn ở Đã giao và không bấm xác nhận.
2. Chờ hết hạn trả hàng của đơn theo cấu hình demo.
3. Chờ tác vụ hệ thống hoặc để tài chính bấm chạy xét ở màn Giải ngân.
4. Kiểm tra đơn chuyển Hoàn thành.

**Kết quả cần thấy:** Đơn đủ điều kiện được hoàn tất tự động.

**Lưu ý khi demo:** Ngày thường không thể chờ vài giây rồi khẳng định đã hết hạn 7 ngày. Nếu chưa cấu hình thời gian demo ngắn thì dùng nhánh khách xác nhận để demo nhanh.

<a id="demo-94"></a>
### 094. Hệ thống xét giải ngân/quyết toán một lần

**Ai làm:** Hệ thống; tài chính có thể bấm chạy xét.

**Cần có:** Đơn đã giao, hoàn tất, COD đã đối soát và không còn yêu cầu đang chặn.

**Các bước:**

1. Vào admin → Giải ngân.
2. Bấm chạy xét ngay hoặc chờ tác vụ tự động.
3. Tìm bản ghi của đơn thử, xem nguồn và lý do đủ điều kiện.
4. Chạy xét thêm lần nữa để kiểm tra không có bản ghi trùng.

**Kết quả cần thấy:** Có tối đa một bản quyết toán cho đơn đủ điều kiện; thiếu điều kiện thì chưa có.

**Lưu ý khi demo:** Giả lập, Thủ công (MANUAL) và GHN Staging (môi trường thử nghiệm) hiện chỉ quyết toán mô phỏng. Số dư rút tiền thật không tăng.

<a id="demo-95"></a>
### 095. Shop xem thu hộ và quyết toán

**Ai làm:** Chủ/nhân viên có quyền xem COD.

**Cần có:** Có đơn COD của shop.

**Các bước:**

1. Vào Kênh người bán → Thu hộ COD.
2. Lọc các trạng thái, mở chi tiết/lịch sử khoản thu.
3. Xem phần quyết toán/quyết toán của đơn nếu đã có.

**Kết quả cần thấy:** Shop theo dõi được tiền dự kiến, đã thu, đối soát và bản quyết toán; không tự thực hiện đối soát.

<a id="nhom-11"></a>
## 11. Trả hàng và hoàn tiền

<a id="demo-96"></a>
### 096. Người mua khai tài khoản nhận hoàn COD

**Ai làm:** Người mua.

**Cần có:** Có đơn COD đang được phép yêu cầu trả hàng.

**Các bước:**

1. Từ đơn mua, chọn Trả hàng/hoàn tiền để mở biểu mẫu.
2. Trong phần tài khoản nhận tiền, chọn ngân hàng, nhập số tài khoản và tên chủ tài khoản.
3. Lưu, kiểm tra trạng thái Chờ xác minh.

**Kết quả cần thấy:** Có tài khoản nhận hoàn; có thể tiếp tục gửi yêu cầu nếu tài khoản không bị từ chối.

**Lưu ý khi demo:** Trước lúc ghi hoàn tiền thành công, sàn phải xác minh tài khoản. Không có kết nối tự kiểm tra tên/số tài khoản với ngân hàng.

<a id="demo-97"></a>
### 097. Gửi yêu cầu trả hàng

**Ai làm:** Người mua.

**Cần có:** Đã giao, còn hạn, chưa bấm Đã nhận được hàng; đã khai tài khoản nhận hoàn nếu là COD.

**Các bước:**

1. Mở đơn mua, bấm trả hàng tại phần hàng/đơn shop cần trả.
2. Kiểm tra danh sách hàng và tiền hoàn dự kiến.
3. Chọn lý do, nhập mô tả, tải minh chứng nếu cần.
4. Kiểm tra tài khoản nhận hoàn và bấm gửi.

**Kết quả cần thấy:** Có yêu cầu Chờ shop xem xét và thông báo cho shop.

**Lưu ý khi demo:** giao diện hiện tự chọn một dòng hoặc toàn phần đơn với đủ số lượng; chưa có biểu mẫu chỉnh số lượng trả linh hoạt. API có hỗ trợ trả một phần. Minh chứng dùng Cloudinary riêng tư.

<a id="demo-98"></a>
### 098. Khách hủy yêu cầu trả hàng

**Ai làm:** Người mua.

**Cần có:** Yêu cầu còn chờ shop xét.

**Các bước:**

1. Vào Tài khoản → Trả hàng/hoàn tiền, mở yêu cầu.
2. Chọn Hủy và xác nhận.
3. Kiểm tra trạng thái mới.

**Kết quả cần thấy:** Yêu cầu thành Đã hủy; không nhập kho hoặc hoàn tiền chỉ vì hủy yêu cầu.

<a id="demo-99"></a>
### 099. Shop duyệt hoặc từ chối trả hàng

**Ai làm:** Chủ/nhân viên có quyền trả hàng.

**Cần có:** Có yêu cầu mới của shop.

**Các bước:**

1. Vào Kênh người bán → Trả hàng/hoàn tiền.
2. Mở yêu cầu, xem lý do, số lượng, tiền dự kiến và minh chứng.
3. Chọn duyệt hoặc từ chối, nhập ghi chú/lý do phù hợp.
4. Kiểm tra trạng thái và thông báo phía khách.

**Kết quả cần thấy:** Duyệt thì khách có thể gửi hàng trả; từ chối thì yêu cầu kết thúc theo nhánh từ chối.

**Lưu ý khi demo:** Chưa có quy trình khách kháng nghị và sàn phân xử hoàn chỉnh trên giao diện.

<a id="demo-100"></a>
### 100. Khách khai đã gửi hàng trả

**Ai làm:** Người mua.

**Cần có:** Yêu cầu đã được shop duyệt.

**Các bước:**

1. Mở chi tiết yêu cầu trả hàng.
2. Sau khi gửi hàng bên ngoài, chọn khai thông tin gửi trả.
3. Nhập hãng và mã vận đơn thử, xác nhận.

**Kết quả cần thấy:** Yêu cầu chuyển Hàng đang gửi trả; shop thấy mã theo dõi.

**Lưu ý khi demo:** App đang ghi nhận mã người mua tự gửi; chưa tự gọi hãng tạo vận đơn chiều trả.

<a id="demo-101"></a>
### 101. Shop nhận hàng trả và nhập lại kho

**Ai làm:** Chủ/nhân viên có quyền trả hàng.

**Cần có:** Yêu cầu đã duyệt/đang gửi trả; dùng đơn thử.

**Các bước:**

1. Mở yêu cầu trong kênh người bán.
2. Kiểm tra hàng nhận rồi bấm đã nhận hàng trả, thêm ghi chú nếu cần.
3. Kiểm tra trạng thái và tồn kho.
4. Tải lại/thử lại thao tác để đối chiếu không nhập hai lần.

**Kết quả cần thấy:** Yêu cầu thành Đã nhận hàng trả; kho được nhập lại một lần. Trả hết hàng có thể làm đơn shop thành Đã trả hàng.

**Lưu ý khi demo:** Code nhận trả hiện tự nhập kho, chưa có phân loại hàng hỏng/không bán lại.

<a id="demo-102"></a>
### 102. Shop ghi nhận hoàn tiền COD

**Ai làm:** Chủ/người có quyền hoàn tiền.

**Cần có:** Shop đã nhận hàng trả; COD đã thu; tài khoản khách đã được sàn xác minh.

**Các bước:**

1. Mở yêu cầu, xem số tiền hoàn và tài khoản nhận đã xác minh.
2. Trong demo chỉ dùng tham chiếu đánh dấu là mô phỏng; không chuyển khoản thật.
3. Nhập đúng số tiền, tham chiếu và ghi chú rồi xác nhận ghi nhận hoàn tiền.
4. Kiểm tra trạng thái, chứng từ và tài khoản nhận được chụp lại.

**Kết quả cần thấy:** Yêu cầu thành Đã hoàn tiền; gửi lặp cùng dữ kiện không tạo khoản hoàn thứ hai.

**Lưu ý khi demo:** Đây là ghi nhận thủ công, chưa gọi ngân hàng. Tài khoản chưa xác minh, số tiền sai hoặc nhân viên thiếu quyền sẽ bị chặn.

<a id="demo-103"></a>
### 103. Theo dõi yêu cầu trả và xem minh chứng

**Ai làm:** Người mua hoặc nhân viên shop đúng quyền.

**Cần có:** Có yêu cầu đã gửi.

**Các bước:**

1. Mở danh sách trả hàng ở đúng phía người dùng.
2. Vào chi tiết để xem lịch sử duyệt, gửi trả, nhận và hoàn tiền.
3. Mở ảnh minh chứng; sau hoàn tiền xem tham chiếu/tài khoản nhận.

**Kết quả cần thấy:** Mỗi phía thấy đúng hồ sơ được phép; minh chứng riêng tư được xem qua quyền phù hợp.

<a id="nhom-12"></a>
## 12. Tài khoản ngân hàng, phí sàn và rút tiền

<a id="demo-104"></a>
### 104. Shop khai tài khoản ngân hàng nhận tiền

**Ai làm:** Chủ/người có quyền yêu cầu rút.

**Cần có:** Shop hoạt động.

**Các bước:**

1. Vào Số dư & rút tiền.
2. Trong Tài khoản ngân hàng, chọn ngân hàng và nhập số tài khoản/tên chủ tài khoản.
3. Lưu và xem trạng thái chờ xác minh.

**Kết quả cần thấy:** Tài khoản được lưu; tên không phù hợp hồ sơ pháp lý có thể bị từ chối.

**Lưu ý khi demo:** Mỗi shop một tài khoản nhận tiền hiện hành. Staff thông thường không có quyền tài chính này.

<a id="demo-105"></a>
### 105. Sàn xác minh hoặc từ chối tài khoản ngân hàng

**Ai làm:** Admin/người có quyền quản lý tài chính.

**Cần có:** Có tài khoản ngân hàng Chờ xác minh của khách hoặc shop.

**Các bước:**

1. Vào admin → Tài khoản ngân hàng.
2. Lọc Chờ xác minh, xem chủ tài khoản và thông tin cần đối chiếu.
3. Chọn Xác minh hoặc Từ chối; từ chối cần lý do.
4. Kiểm tra kết quả và thông báo cho chủ tài khoản.

**Kết quả cần thấy:** Tài khoản chuyển Đã xác minh hoặc Bị từ chối.

**Lưu ý khi demo:** Role tài chính COD mặc định chưa có toàn bộ quyền xác minh ngân hàng; dùng admin hoặc tài khoản được cấp quyền quản lý tài chính.

<a id="demo-106"></a>
### 106. Đổi tài khoản ngân hàng đã lưu

**Ai làm:** Chủ shop hoặc người mua sở hữu tài khoản.

**Cần có:** Có tài khoản đang lưu; chỉ đổi dữ liệu thử.

**Các bước:**

1. Mở biểu mẫu tài khoản nhận tiền tương ứng và chọn sửa.
2. Đổi thông tin rồi lưu.
3. Kiểm tra trạng thái trở về Chờ xác minh khi thông tin thay đổi.
4. Nếu đã có chứng từ yêu cầu rút tiền/refund cũ, mở lại để xem tài khoản cũ trên chứng từ.

**Kết quả cần thấy:** Tài khoản mới cần xác minh lại; chứng từ cũ không bị đổi theo.

**Lưu ý khi demo:** Người mua hiện khai tài khoản trong luồng trả hàng, chưa có một trang ngân hàng cá nhân riêng đầy đủ.

<a id="demo-107"></a>
### 107. Sàn sửa phí sàn và mức rút tối thiểu

**Ai làm:** Admin/người có quyền tài chính.

**Cần có:** Có shop cần xem cấu hình.

**Các bước:**

1. Vào admin → Shop, chọn Phí sàn tại shop đó.
2. Chờ tải cấu hình, nhập tỷ lệ phí và mức rút tối thiểu.
3. Bấm Lưu, mở lại hộp thoại để kiểm tra.

**Kết quả cần thấy:** Cấu hình được lưu; dữ liệu sai bị từ chối.

**Lưu ý khi demo:** Phí cho phép 0–50%, mức rút phải dương. Đổi phí không tạo tiền thật từ đơn sandbox.

<a id="demo-108"></a>
### 108. Shop xem số dư, bút toán và đối soát đã ghi sổ

**Ai làm:** Chủ/người có quyền xem tài chính.

**Cần có:** Có quyền vào Số dư & rút tiền.

**Các bước:**

1. Mở Số dư & rút tiền.
2. Xem số dư khả dụng, đang chờ rút và đã chi.
3. Chuyển giữa các tab yêu cầu rút, biến động số dư và đối soát đơn.

**Kết quả cần thấy:** Xem được dữ liệu tài chính đúng shop; có thể rỗng hoặc bằng 0.

**Lưu ý khi demo:** Đơn đã giao/đối soát/quyết toán mô phỏng không đồng nghĩa có số dư khả dụng.

<a id="demo-109"></a>
### 109. Shop yêu cầu rút tiền

**Ai làm:** Chủ/người có quyền rút.

**Cần có:** Ngân hàng đã xác minh, đủ số dư và đạt mức tối thiểu.

**Các bước:**

1. Trong Số dư & rút tiền, nhập số tiền và ghi chú.
2. Gửi yêu cầu rồi kiểm tra danh sách.
3. Xem số dư khả dụng và tiền đang chờ rút.

**Kết quả cần thấy:** Có yêu cầu Chờ duyệt; số tiền được giữ sang phần chờ rút.

**Lưu ý khi demo:** Với đơn Giả lập/GHN Staging (môi trường thử nghiệm)/Thủ công (MANUAL) hiện tại, số dư không tăng thật nên thường chỉ demo được việc bị chặn thiếu số dư. Không sửa số dư database thật để làm demo.

<a id="demo-110"></a>
### 110. Shop hủy yêu cầu rút tiền

**Ai làm:** Chủ/người có quyền rút.

**Cần có:** Có yêu cầu còn Chờ duyệt.

**Các bước:**

1. Mở danh sách yêu cầu rút tiền của shop.
2. Chọn hủy yêu cầu còn được hủy và xác nhận.
3. Kiểm tra trạng thái và số tiền giữ.

**Kết quả cần thấy:** Yêu cầu thành Đã hủy, tiền giữ được trả lại khả dụng.

**Lưu ý khi demo:** Yêu cầu đã được duyệt không còn hủy theo thao tác này.

<a id="demo-111"></a>
### 111. Sàn duyệt hoặc từ chối yêu cầu rút

**Ai làm:** Admin/người có quyền tài chính.

**Cần có:** Có yêu cầu rút tiền ở trạng thái cho phép.

**Các bước:**

1. Vào admin → Rút tiền, mở yêu cầu.
2. Xem tiền, tài khoản nhận và ghi chú.
3. Chọn duyệt hoặc từ chối, nhập lý do/ghi chú rồi xác nhận.
4. Kiểm tra trạng thái phía shop.

**Kết quả cần thấy:** Duyệt chuyển Đã duyệt; từ chối chuyển Bị từ chối và giải phóng tiền giữ.

**Lưu ý khi demo:** Không thể demo thành công nhánh này nếu chưa có yêu cầu rút tiền hợp lệ và số dư thử riêng.

<a id="demo-112"></a>
### 112. Sàn ghi nhận đã chi yêu cầu rút tiền

**Ai làm:** Admin/người có quyền tài chính.

**Cần có:** Có yêu cầu rút tiền Đã duyệt, dùng môi trường/dữ liệu thử.

**Các bước:**

1. Mở yêu cầu rút tiền đã duyệt trong admin.
2. Kiểm tra tài khoản được chụp trên yêu cầu.
3. Nhập tham chiếu mô phỏng và thời gian/ghi chú, xác nhận ghi nhận đã chi.
4. Xem trạng thái và số liệu chờ rút/đã chi.

**Kết quả cần thấy:** Payout thành Đã chi và số liệu ghi sổ thay đổi đúng.

**Lưu ý khi demo:** App chưa chuyển tiền qua ngân hàng. Trong demo không thực hiện chuyển khoản thật; tham chiếu nhập tay không chứng minh đã có giao dịch ngân hàng.

<a id="nhom-13"></a>
## 13. Đánh giá và thông báo

<a id="demo-113"></a>
### 113. Người mua viết đánh giá

**Ai làm:** Người mua.

**Cần có:** Có dòng hàng của mình đã giao/hoàn tất và chưa đánh giá.

**Các bước:**

1. Mở Đơn mua và chọn đánh giá tại sản phẩm phù hợp.
2. Chọn số sao, nhập nội dung/tiêu đề nếu cần.
3. Tải ảnh thử nếu muốn và chờ upload xong.
4. Gửi, sau đó mở đánh giá công khai của sản phẩm.

**Kết quả cần thấy:** Có đánh giá gắn với lần mua; mỗi dòng hàng chỉ có một đánh giá.

**Lưu ý khi demo:** Không đánh giá được dòng của khách khác hoặc chưa giao. Ảnh đánh giá cần Cloudinary hoạt động.

<a id="demo-114"></a>
### 114. Người mua sửa đánh giá

**Ai làm:** Người mua.

**Cần có:** Đã có đánh giá của mình còn công khai.

**Các bước:**

1. Mở lại đơn hoặc thao tác sửa đánh giá.
2. Sửa sao/nội dung/ảnh theo biểu mẫu.
3. Lưu và kiểm tra kết quả.

**Kết quả cần thấy:** Cập nhật đánh giá hiện có, không tạo thêm đánh giá trùng.

**Lưu ý khi demo:** Đánh giá bị sàn ẩn không được sửa như đánh giá công khai.

<a id="demo-115"></a>
### 115. Shop phản hồi đánh giá

**Ai làm:** Chủ/nhân viên có quyền phản hồi.

**Cần có:** Có đánh giá công khai của shop.

**Các bước:**

1. Vào kênh người bán → Đánh giá.
2. Mở đánh giá và nhập lời phản hồi.
3. Lưu; xem lại phía công khai và thông báo người mua.

**Kết quả cần thấy:** Có phản hồi của shop; shop không tự xóa đánh giá xấu bằng thao tác trả lời.

<a id="demo-116"></a>
### 116. Sàn ẩn và khôi phục đánh giá

**Ai làm:** Người có quyền kiểm duyệt đánh giá.

**Cần có:** Có đánh giá thử để xử lý.

**Các bước:**

1. Vào admin → Đánh giá, tìm đánh giá.
2. Chọn ẩn, nhập lý do và xác nhận.
3. Kiểm tra phía công khai không còn hiển thị.
4. Chọn khôi phục đánh giá bị ẩn, nhập lý do và kiểm tra lại.

**Kết quả cần thấy:** Đánh giá ẩn/hiện theo quyết định, có thông báo/lịch sử.

<a id="demo-117"></a>
### 117. Đọc và đánh dấu thông báo

**Ai làm:** Người dùng.

**Cần có:** Có thông báo từ đơn, lời mời, kiểm duyệt hoặc thao tác thử khác.

**Các bước:**

1. Mở chuông hoặc Tài khoản → Thông báo.
2. Chuyển xem tất cả/chưa đọc.
3. Bấm một thông báo để xem đối tượng liên quan và đánh dấu đọc.
4. Thử Đánh dấu tất cả đã đọc.

**Kết quả cần thấy:** Số chưa đọc cập nhật; đi đúng đơn/hồ sơ mà tài khoản có quyền xem.

**Lưu ý khi demo:** Chuông hỏi lại định kỳ, chưa phải push thời gian thực; sau thao tác bên tài khoản khác có thể cần chờ hoặc tải lại.

<a id="nhom-14"></a>
## 14. Tổng quan và báo cáo

<a id="demo-118"></a>
### 118. Shop xem dashboard và báo cáo

**Ai làm:** Chủ/người có quyền xem số liệu.

**Cần có:** Có dữ liệu đơn/hàng của shop; dữ liệu rỗng vẫn hợp lệ.

**Các bước:**

1. Mở Tổng quan shop để xem đơn, hàng, kho và việc cần xử lý theo quyền.
2. Vào Báo cáo, chọn khoảng ngày.
3. Xem doanh số, số đơn, biểu đồ, sản phẩm nổi bật và trạng thái đơn.
4. Thử xuất CSV tài chính nếu có quyền và kiểm tra file tải xuống.

**Kết quả cần thấy:** Số liệu đổi theo kỳ/shop và xuất file được.

**Lưu ý khi demo:** Doanh số/GMV không phải số dư rút tiền; dữ liệu sandbox có thể có doanh số nhưng ledger tiền thật bằng 0.

<a id="demo-119"></a>
### 119. Sàn xem tổng quan và tra cứu đơn

**Ai làm:** Admin/hỗ trợ có quyền đọc đơn toàn sàn.

**Cần có:** Có các đơn thử của nhiều shop.

**Các bước:**

1. Mở Tổng quan sàn, chọn kỳ xem số liệu.
2. Vào Đơn hàng, tìm theo thông tin đang có trên biểu mẫu hoặc lọc trạng thái.
3. Mở đơn tổng, xem từng phần shop, hàng, người nhận, thanh toán và lịch sử.

**Kết quả cần thấy:** Tra cứu được dữ liệu được cấp; tài khoản thiếu quyền không thấy số liệu tương ứng.

**Lưu ý khi demo:** Dashboard có giới hạn dữ liệu tải để tổng hợp. Quyền tra cứu không đồng nghĩa có nút sửa mọi trạng thái đơn.

<a id="nhom-15"></a>
## 15. Người dùng và phân quyền

<a id="demo-120"></a>
### 120. Sàn tìm và xem tài khoản

**Ai làm:** Admin/người có quyền đọc người dùng.

**Cần có:** Có tài khoản thử để tra cứu.

**Các bước:**

1. Vào admin → Người dùng.
2. Nhập từ khóa hoặc lọc trạng thái/vai trò.
3. Mở tài khoản để xem thông tin, trạng thái và vai trò.

**Kết quả cần thấy:** Xem đúng tài khoản, không lộ mật khẩu đăng nhập.

<a id="demo-121"></a>
### 121. Sàn khóa và mở lại tài khoản

**Ai làm:** Admin/người có quyền quản lý người dùng.

**Cần có:** Dùng một tài khoản thử khác, không phải admin cuối cùng.

**Các bước:**

1. Mở tài khoản, chọn tạm khóa và nhập lý do.
2. Thử đăng nhập/thao tác bằng tài khoản bị khóa để kiểm tra bị chặn.
3. Quay lại admin, mở lại tài khoản và thử đăng nhập lại.

**Kết quả cần thấy:** Trạng thái và quyền truy cập thay đổi theo quyết định.

**Lưu ý khi demo:** Không tự khóa chính mình hoặc khóa admin hoạt động cuối cùng.

<a id="demo-122"></a>
### 122. Sàn gán và gỡ vai trò cho tài khoản

**Ai làm:** Admin có quyền quản lý vai trò.

**Cần có:** Có tài khoản thử và vai trò đang hoạt động.

**Các bước:**

1. Mở người dùng trong admin.
2. Chọn vai trò phù hợp để gán và lưu theo thao tác hiện trên màn.
3. Đăng nhập lại tài khoản thử để kiểm tra chức năng vừa được cấp.
4. Gỡ vai trò thử rồi kiểm tra quyền không còn.

**Kết quả cần thấy:** Quyền thay đổi theo vai trò.

**Lưu ý khi demo:** Không gỡ CUSTOMER nền, không tự gỡ admin của mình hoặc gỡ admin hoạt động cuối cùng. Role sàn không tự biến thành quyền chủ mọi shop.

<a id="demo-123"></a>
### 123. Xem vai trò và bật/tắt vai trò tùy chỉnh

**Ai làm:** Admin có quyền quản lý vai trò.

**Cần có:** Muốn demo bật/tắt phải có vai trò không phải hệ thống.

**Các bước:**

1. Vào admin → Vai trò.
2. Xem tên, mã, danh sách quyền và trạng thái.
3. Với vai trò tùy chỉnh, chọn bật/tắt, nhập lý do và xác nhận.
4. Kiểm tra trạng thái và tác động quyền của tài khoản thử.

**Kết quả cần thấy:** Role tùy chỉnh được bật/tắt; vai trò hệ thống không có thao tác chỉnh sửa như vai trò thường.

**Lưu ý khi demo:** Nếu chỉ có vai trò hệ thống thì phần bật/tắt không có dữ liệu để demo.

<a id="demo-124"></a>
### 124. Tạo vai trò hoặc sửa bộ quyền — chỉ mới có máy chủ

**Ai làm:** Admin có quyền quản lý vai trò.

**Cần có:** Đây là phần chưa có biểu mẫu đầy đủ để demo bằng giao diện.

**Các bước:**

1. Mở Vai trò và kiểm tra những nút thật đang có.
2. Ghi nhận giao diện hiện chủ yếu xem quyền và bật/tắt; không tự tìm nút tạo/sửa quyền chưa được triển khai.
3. Nếu demo kỹ thuật riêng, máy chủ có API tạo vai trò, sửa tên/mô tả, thay bộ quyền; phải dùng công cụ gọi API và dữ liệu thử.

**Kết quả cần thấy:** Phân biệt được chức năng máy chủ có và màn hình người dùng chưa có.

**Lưu ý khi demo:** Role tự tạo có thể được API cấp quyền nhưng vẫn bị trang admin chặn đăng nhập do danh sách vai trò cố định. Đây là giới hạn hiện tại, không phải bước demo đã hoàn chỉnh.

<a id="demo-125"></a>
### 125. Tra cứu payment và hồ sơ người bán cũ — không có màn riêng đầy đủ

**Ai làm:** Người mua đúng đơn hoặc nhân viên sàn đúng quyền.

**Cần có:** Dùng để giải thích phạm vi còn trong source, không phải tuyến demo giao diện chính.

**Các bước:**

1. Trên giao diện, xem thanh toán trong chi tiết đơn và hồ sơ người bán theo luồng đăng ký mở shop hiện hành.
2. Ghi nhận máy chủ còn API đọc payment riêng và người bán application cũ.
3. Không coi đó là nút tự xác nhận thanh toán hoặc một quy trình đăng ký bán thứ hai.

**Kết quả cần thấy:** Không bỏ sót phần máy chủ còn có, đồng thời không hướng dẫn người demo bấm một màn chưa tồn tại.

<a id="demo-126"></a>
### 126. Kiểm tra không xem/sửa dữ liệu vượt quyền

**Ai làm:** Người demo dùng nhiều tài khoản thử.

**Cần có:** Có người mua A/B, chủ hai shop hoặc nhân viên và admin riêng.

**Các bước:**

1. Đăng nhập người mua B, thử mở liên kết chi tiết đơn của A.
2. Đăng nhập nhân viên shop thứ nhất, thử mở liên kết quản lý của shop thứ hai.
3. Thử mở màn tài chính bằng nhân viên shop thường.
4. Thử vào admin bằng tài khoản chỉ là người mua.

**Kết quả cần thấy:** Bị từ chối hoặc báo không tìm thấy theo từng tài nguyên; không thấy dữ liệu người khác.

**Lưu ý khi demo:** Admin sàn không tự có quyền thành viên mọi shop; phải dùng đúng chức năng quản trị thay vì giả làm chủ shop.

<a id="demo-127"></a>
### 127. Xem lịch sử của thao tác vừa demo

**Ai làm:** Người có quyền đọc đối tượng.

**Cần có:** Vừa thực hiện một thao tác đơn/vận chuyển/COD/trả hàng/yêu cầu rút tiền.

**Các bước:**

1. Mở lại chi tiết đối tượng vừa đổi.
2. Xem lịch sử/trạng thái, thời gian, người thực hiện hoặc ghi chú được màn hình trả về.
3. Đối chiếu với hành động vừa bấm.

**Kết quả cần thấy:** Có dấu vết ở các module hỗ trợ lịch sử; không chỉ thấy một thông báo thành công tạm thời.

**Lưu ý khi demo:** Chưa có trang xem toàn bộ audit hệ thống chung; không hướng dẫn người demo tìm một màn audit tổng chưa triển khai.

## Những điểm dễ demo nhầm

| Dễ hiểu nhầm | Cách hiểu đúng trong app hiện tại |
| --- | --- |
| Shop đóng gói xong là đã giao | Đóng gói chỉ chuyển chờ lấy hàng; vận hành/hãng cập nhật giao hàng. |
| Đã giao là Hoàn thành | Đã giao là sự kiện hãng; khách xác nhận hoặc hết hạn hợp lệ mới hoàn tất. |
| Đã thu COD là đã đối soát | Thu tiền và sàn xác nhận đối soát là hai thao tác khác nhau. |
| Đối soát là shop có tiền rút | Còn bước xét quyết toán: chỉ khi đơn hoàn tất, hết hạn khiếu nại và không còn trả hàng đang mở thì hệ thống mới giải ngân, cộng doanh thu trừ phí sàn vào số dư khả dụng. |
| Quyết toán là chuyển khoản | Quyết toán, số dư và yêu cầu rút tiền là các mốc khác nhau. App chưa tự chuyển khoản ngân hàng. |
| Bấm Đã nhận được hàng rồi vẫn tạo trả hàng bình thường | Nút này đóng quyền tạo yêu cầu trả mới; dùng đơn riêng để demo trả hàng. |
| Chat với shop là tin nhắn thật | Chat hiện giả lập trong trình duyệt. |
| Cứ thấy tên MoMo/VNPay là thanh toán được | Các cổng online chưa triển khai giao dịch đầy đủ. |
| Có quyền là có màn hình làm mọi việc | Một số API, nhất là chỉnh bộ quyền, chưa có giao diện tương ứng đầy đủ. |
| Đổi số ngày trả của shop sẽ sửa hạn đơn cũ | Hạn đã chốt riêng khi giao; đổi cấu hình không mở lại hạn đơn đã giao. |

## Kiểm tra mức đầy đủ của tài liệu

Đã rà lại các chức năng xử lý yêu cầu ở máy chủ, đối chiếu các màn hình của web mua sắm/người bán và admin, cùng những biểu mẫu không có trang riêng như OTP, avatar, phí sàn, ngân hàng, đánh giá và các bước đăng ký mở shop. Tài liệu trình bày theo hành vi để dễ demo, nên không có bảng đường dẫn API dài.

| Phần đã đối chiếu | Các thao tác đã được mô tả |
| --- | --- |
| Tài khoản | Đăng ký/xác minh/gửi lại OTP, đăng nhập/gia hạn phiên/nhớ phiên, đặt lại mật khẩu/đổi mật khẩu, hồ sơ/avatar, phiên và đăng xuất |
| Catalog và khách xem | Trang chủ/danh mục/bộ sưu tập, tìm/lọc/sắp xếp, sản phẩm/shop/đánh giá, yêu thích, chia sẻ, chat và liên hệ |
| Mua hàng | Địa chỉ, giỏ, chọn SKU/số lượng/dòng mua, mua ngay, xem trước/voucher/phương thức, đặt chống trùng, xem/hủy đơn |
| Người bán | Hồ sơ sáu bước, giấy tờ, chính sách, nháp/điền lại, gửi/sửa/gửi lại, duyệt/từ chối |
| Shop | Chọn shop, hồ sơ/ảnh/cài đặt, lời mời/thành viên/rời shop, chuyển chủ, đóng/khóa/khôi phục |
| Hàng và kho | Tạo/sửa hàng, SKU/giá/trạng thái, ảnh/ảnh chính/thứ tự/xóa, đăng/ngừng bán, điều chỉnh kho và báo cáo vi phạm |
| Voucher | Tạo, đọc/sửa/bật/tắt, điều kiện áp dụng, lượt dùng/giải phóng theo hủy |
| Đơn và giao hàng | Xác nhận/đóng gói/hủy, báo giá/vận đơn/theo dõi, giả lập/GHN sync/webhook/polling, thất bại/hoàn về và sai lệch |
| COD và hoàn tất | Thu/thất bại/đối soát, khách nhận, hết hạn, quyết toán một lần và xem theo shop |
| Trả/hoàn | Ngân hàng khách, tạo/xem/hủy, duyệt/từ chối, gửi trả/nhận/kho, minh chứng và hoàn COD |
| Tài chính | Ngân hàng/xác minh, phí, số dư/bút toán, yêu cầu rút tiền tạo/hủy/duyệt/từ chối/ghi đã chi |
| Đánh giá và quản trị | Viết/sửa/phản hồi/ẩn/khôi phục, thông báo, dashboard/report/CSV, user/vai trò, kiểm tra quyền và lịch sử |
| Backend chưa có giao diện đủ | Sửa bộ quyền, tra cứu payment riêng, người bán application cũ và sửa vai trò thành viên qua API; không bịa nút demo |

**Phần có API nhưng không nên tìm nút trên giao diện:** ngoài chỉnh vai trò cấp sàn, máy chủ còn có thao tác thay vai trò thành viên shop. giao diện hiện chỉ sử dụng chủ shop/nhân viên, chưa có trình chia quyền tùy chỉnh đầy đủ; không có thêm nhóm quản lý/kế toán shop riêng để chọn như các phiên bản cũ.

**Phần chưa hoàn chỉnh:** hủy đơn đã vận đơn chưa hủy hãng đầy đủ; hãng hoàn về chưa có nhận kiện/đóng đơn riêng; thu hồi token cũ sau đặt lại mật khẩu chưa tức thì; tái xác minh ngân hàng khi chuyển chủ, phân xử trả hàng, ngân hàng tự động và quản trị vai trò tùy chỉnh còn giới hạn. Các mục tương ứng đã ghi ngay trong bước demo.

Đối chiếu đủ thao tác theo source **không có nghĩa mọi nhánh đều đã chạy thành công trên máy demo**, hoặc mọi quy trình marketplace mong muốn đã được triển khai. Tài liệu này hướng dẫn những gì đang có, điều kiện để thử và kết quả cần quan sát. Không cần chạy build/migration chỉ để đọc tài liệu.
