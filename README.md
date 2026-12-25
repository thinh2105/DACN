# MiniMart · Quản lý siêu thị mini

Ứng dụng desktop bằng Java 21 và Swing cho một cửa hàng bán lẻ. MiniMart quản lý bán hàng, khuyến mãi, điểm thành viên, nhập hàng, kiểm kê và đối soát tiền cuối ca. Phiên bản MySQL sử dụng JDBC và [18 bảng dữ liệu](src/dacn/data/schema.sql).

## Chạy thử bằng dữ liệu giả lập

Cài JDK 21, mở PowerShell tại thư mục gốc dự án rồi chạy

```powershell
.\build.bat
java '-Ddacn.storage=file' '-Ddacn.data.dir=data/demo' -jar dist/DACN.jar
```

Khi khởi tạo dữ liệu mới, hãy đặt mật khẩu riêng từ 12 đến 128 ký tự cho từng tài khoản. Nếu hủy giữa chừng, lần mở tiếp theo sẽ yêu cầu thiết lập lại. Các lần sau, dùng mật khẩu đã đặt cho đúng vai trò.

| Tài khoản | Vai trò | Thao tác chính |
| --- | --- | --- |
| `admin` | Quản lý | Danh mục, nhân viên, khuyến mãi, mở đợt kiểm kê và báo cáo |
| `banhang` | Thu ngân | Mở ca, lập hóa đơn, thanh toán và chốt ca |
| `kho` | Nhân viên kho | Phiếu nhập, kiểm đếm và chốt đợt kiểm kê |
| `ketoan` | Kế toán | Xem doanh thu, hóa đơn và tổng hợp ca |

Bộ dữ liệu khởi tạo gồm 500 sản phẩm, 43 nhà cung cấp, 3 khách hàng và 4 hóa đơn mẫu. Thông tin liên hệ là dữ liệu giả lập. Chế độ tệp lưu vào `data/demo/` với lệnh trên. Để thử bán hàng, đăng nhập bằng tài khoản thu ngân, nhập tiền đầu ca trong **Ca bán hàng** rồi mở **Bán hàng** và gõ `SP001*2`.

## Chạy với MySQL

1. Chuẩn bị MySQL 8.0 trở lên và tài khoản riêng cho cơ sở dữ liệu thử nghiệm.
2. Sao chép [tệp cấu hình mẫu](config/database.example.properties) thành `config/database.properties`. Điền thông tin của máy chạy hoặc đặt biến môi trường `MINIMART_DB_PASSWORD`.
3. Chạy `run.bat` hoặc mở dự án bằng NetBeans và nhấn F6. Lần chạy đầu trên cơ sở dữ liệu trống sẽ yêu cầu đặt mật khẩu cho bốn tài khoản như trên.

Tên cơ sở dữ liệu mẫu là `minimart_demo`. Chế độ nhập dữ liệu cũ mặc định tắt. Xem [hướng dẫn MySQL và sơ đồ quan hệ](sql/README.md) để cấu hình quyền, tạo bảng và chạy các truy vấn mẫu.

## Cấu trúc dự án

- [Giao diện Swing](src/dacn/ui) hiển thị các màn hình theo vai trò.
- [StoreService](src/dacn/service/StoreService.java) xử lý phân quyền, giỏ hàng, khuyến mãi, giao dịch kho và ca bán.
- [Lớp dữ liệu](src/dacn/data) quản lý lưu trữ, giao dịch MySQL, dữ liệu mẫu và nhập Excel.
- [VietQR](src/dacn/payment/VietQr.java) tạo mã tại máy khi quản lý cấu hình tài khoản nhận. Mặc định chuyển khoản chạy ở chế độ mô phỏng.

## Kiểm thử

```powershell
.\build.bat -Test
.\build.bat -MySqlTest
```

Lệnh đầu kiểm tra nghiệp vụ, giao diện và đóng gói JAR bằng dữ liệu tạm trong `build/`. Lệnh thứ hai cần cấu hình MySQL và quyền tạo, xóa cơ sở dữ liệu thử cùng quyền tạo trigger. Bộ kiểm thử tạo mật khẩu ngẫu nhiên trong từng tiến trình và dùng các cơ sở dữ liệu tạm riêng.

## Sản phẩm mẫu

Bộ mẫu có 500 sản phẩm thuộc 20 nhóm: sữa/đồ uống, bánh kẹo, thực phẩm khô, gia vị, thực phẩm tươi, đông lạnh, rau củ, trái cây, gia dụng, chăm sóc cá nhân, mẹ và bé, văn phòng phẩm, đồ dùng nhà bếp, thực phẩm ăn liền, nước giải khát, trà/cà phê, đồ hộp, hạt/ngũ cốc, chăm sóc thú cưng, bánh mì/bánh ngọt. Mỗi sản phẩm có tên tiếng Việt, đơn vị, giá minh họa và số lượng tồn kho. Có hàng tồn thấp/hết hàng để thử bộ lọc kho; giá chỉ dùng cho dữ liệu mô phỏng.

Với dữ liệu đã có, đăng nhập quản lý → **Sản phẩm → Bổ sung hàng mẫu** để thêm các mã còn thiếu từ `SP017` đến `SP500`. Toàn bộ lần nhập được lưu trong một giao dịch. Những mã đã tồn tại được giữ nguyên tên, giá, tồn kho và trạng thái, kể cả mặt hàng đã sửa hoặc ngừng bán. Bấm lại sẽ bỏ qua mã đã có; việc nhập mẫu không tạo hóa đơn hoặc cộng điểm thưởng. Danh sách bổ sung nằm tại `src/dacn/data/SampleProducts.java`.

## Tìm kiếm sản phẩm

Màn **Sản phẩm**, **Bán hàng** và **Kho hàng** tìm theo mã, tên, nhóm và đơn vị, không phân biệt hoa thường hoặc dấu tiếng Việt. Có thể nhập nhiều từ theo bất kỳ thứ tự nào, ví dụ `vinamilk sua`, `1l th sua`, `500 ml` hoặc `sp 003`; mọi từ đều phải xuất hiện trong thông tin sản phẩm. Mã trùng chính xác được đưa lên trước, sau đó đến tên và các từ khớp rõ hơn. Dữ liệu tìm kiếm được chuẩn hóa một lần và cập nhật khi danh mục thay đổi để tránh xử lý lại từng sản phẩm sau mỗi phím.

Tại **Sản phẩm** có bộ lọc nhóm, trạng thái kinh doanh và tồn kho; **Bán hàng** có nhóm và tồn kho. Có thể lọc còn hàng, sắp hết hoặc hết hàng. Khi đổi từ khóa/bộ lọc, dòng phù hợp nhất được chọn để kiểm tra; dùng **↑ / ↓** để chọn kết quả và **Enter** để thêm vào giỏ ở màn bán hàng. Nút **×** hoặc **Esc** xóa từ khóa và giữ các bộ lọc. Mã nhập nhanh `SP001*5` vẫn hoạt động; nếu mã bị bộ lọc che hoặc đã ngừng bán, cần đổi bộ lọc trước khi thêm để tránh bán nhầm mặt hàng không hiển thị.

## Tích điểm thành viên

Chọn khách đã đăng ký ở màn **Bán hàng**. Khung **Điểm thành viên** hiển thị điểm hiện có, số điểm muốn dùng, tiền giảm và số điểm dự kiến nhận sau thanh toán. Nhập số điểm nguyên hoặc bấm **Dùng tối đa**; chọn **Khách lẻ** để bán không tích/đổi điểm.

- Mỗi **10.000đ thực trả sau giảm giá** được **1 điểm**, lấy phần nguyên theo từng hóa đơn. Mỗi **1 điểm đổi được 100đ** giảm giá.
- Điểm chỉ cộng sau khi thanh toán thành công, dùng từ hóa đơn tiếp theo. Chỉ được dùng số điểm đã có và mức giảm không vượt tiền hàng. Có thể đổi đủ tiền hàng; hóa đơn thực trả 0đ không tích thêm điểm.
- Ví dụ: thành viên mua 200.000đ được 20 điểm. Ở đơn sau trị giá 100.000đ, dùng 20 điểm được giảm 2.000đ, trả 98.000đ và tích thêm 9 điểm.
- Cột **Điểm thưởng** ở **Khách hàng** cho biết số dư hiện tại. Hóa đơn in/TXT lưu tiền hàng, tiền giảm, thực trả, điểm dùng, điểm cộng và số dư tại thời điểm mua. Báo cáo và CSV tính doanh thu sau giảm; doanh thu sản phẩm được phân bổ theo tỷ lệ tiền hàng, giữ đúng tổng hóa đơn.

Khi mở bản mới, MySQL tự nâng schema v1–v5 lên v6, giữ nguyên dữ liệu và tổng tiền của hóa đơn cũ. Khi nâng từ v1, thành viên bắt đầu từ 0 điểm và không được cộng ngược cho các hóa đơn trước tính năng điểm thưởng; số dư đã có ở v2 được giữ nguyên. Phiên bản schema chưa hỗ trợ sẽ được từ chối trước khi sửa cấu trúc. Hóa đơn, tồn kho, điểm thành viên và xóa hóa đơn tạm được ghi trong cùng transaction; thanh toán lỗi không làm thay đổi số dư.

## Mở ca và chốt ca bán hàng

Đăng nhập nhân viên bán hàng → **Ca bán hàng**. Nhập **Tiền mặt đầu ca** đang có tại quầy rồi chọn **Mở ca**. Nếu chưa mở ca mà bấm thanh toán ở màn Bán hàng, ứng dụng yêu cầu nhập tiền đầu ca trước. Mỗi database dùng một quầy và chỉ có một ca đang mở; cần chốt ca của nhân viên trước khi bàn giao cho người khác. Một nhân viên có thể có nhiều ca trong ngày.

Tài khoản kế toán và quản lý mở **Ca bán hàng → Tổng hợp ca** để xem tổng doanh thu, tiền mặt đã thu và tiền chuyển khoản của nhiều ca. Có thể lọc theo ngày mở ca hoặc chọn **Tất cả ca**. Mỗi ca được tính trọn vẹn. Bấm đúp một dòng để xem chi tiết. Ô tiền quầy hiển thị số dự kiến của ca đang mở hoặc số đếm tại lần chốt gần nhất, kể cả khi ca đó nằm ngoài bộ lọc ngày.

- **Doanh thu** là tổng tiền thực trả của các hóa đơn trong ca, sau khuyến mãi và đổi điểm. Báo cáo tách tiền mặt, chuyển khoản và các khoản thu bằng thẻ đã lưu từ phiên bản cũ. Mỗi hóa đơn mới thuộc ca tại thời điểm bán.
- **Tiền quầy dự kiến = tiền mặt đầu ca + doanh thu thu bằng tiền mặt**. Doanh thu tiền mặt tính theo số tiền còn lại sau khi trả tiền thừa.
- **Hàng đã bán** là số lượng khách mua, **Hàng tặng** được tính riêng. Tab **Hàng bán / tồn cuối** liệt kê từng sản phẩm, tồn đầu ca, lượng bán/tặng, tồn còn lại và doanh thu phân bổ sau giảm giá. Tồn còn lại lấy từ hệ thống lúc chốt, gồm ảnh hưởng của nhập hàng/điều chỉnh và sản phẩm mới, không suy ra đơn giản bằng tồn đầu trừ hàng bán. Đây là tồn của cửa hàng.
- Cuối ca, nhập **Tiền đếm thực tế**, kể cả 0. Chênh lệch = tiền thực tế − tiền dự kiến; âm là thiếu, dương là thừa. Nếu có chênh lệch phải nhập ghi chú và xác nhận. Hoàn tất hoặc hủy hóa đơn tạm trước khi bấm **Chốt ca**.
- Có thể **Xuất CSV** gồm tổng hợp tiền và toàn bộ mặt hàng. Chọn ca cũ để xem báo cáo; số lượng, doanh thu và tồn cuối của ca đã chốt được giữ nguyên khi phát sinh giao dịch sau đó. Quản lý/kế toán xem được các ca; nhân viên bán hàng chỉ xem và chốt ca của mình.

Đăng xuất hoặc đóng ứng dụng khi chưa chốt sẽ có lời nhắc; ca vẫn được lưu để nhân viên đăng nhập lại tiếp tục. Không tự chốt hoặc tự đặt tiền thực tế bằng tiền dự kiến. Lỗi khi thanh toán hoặc chốt ca được rollback; dữ liệu ca, hóa đơn, điểm và tồn kho không được ghi một phần. Không khóa hoặc đổi vai trò nhân viên đang có ca chưa chốt.

## Kiểm kê hằng tháng

Mở **Kiểm kê → Đếm hàng → Bắt đầu kiểm kê**. Tài khoản kho có thể mở đợt định kỳ, còn quản lý (`admin`) có thể mở thêm đợt khi tháng đã có đợt hoàn tất. Mỗi thời điểm có tối đa một đợt đang mở. Nút mở đợt đưa người dùng vào đợt hiện tại nếu kho đang kiểm kê. Trước đợt đầu tiên, bảng hiển thị danh mục và tồn kho hiện tại để chuẩn bị đếm. Màn tổng quan nhắc kiểm kê khi tháng hiện tại chưa có đợt hoàn tất.

Để nhập nhanh, gõ `SP001*12` vào ô tìm hàng và nhấn **Enter** để lưu tổng số thực đếm là 12 cho mã SP001. Gõ `SP001*0` nếu đã đếm và hết hàng. Sau khi lưu, ô tìm hàng sẵn sàng nhận mã tiếp theo.

Trong đợt đang mở, bảng mặc định ẩn các dòng đã đếm và khớp tồn. Chọn bộ lọc **Khớp** để xem lại. Nếu tồn kho thay đổi sau khi đếm, dòng đó xuất hiện lại với trạng thái **Cần đếm lại**. Các dòng khớp vẫn được tính vào tiến độ và có trong bản CSV của đợt.

Để nhập hàng loạt, bấm **Tải mẫu Excel** để lấy mã hàng còn cần xử lý. Điền cột **Thực tế** và **Ghi chú** (nếu có), giữ nguyên cột **Mã SP**. Điền `0` cho hàng đã đếm và hết, để trống các dòng chưa đếm. Lưu dạng `.xlsx`, mở đợt kiểm kê rồi bấm **Nhập Excel**. Xem số mã khớp, thiếu, thừa và xác nhận lưu; nếu một dòng sai, ứng dụng báo dòng cần sửa và chưa lưu lô.

1. Chọn mặt hàng bằng bảng hoặc dùng **Ctrl + F**, gõ mã hay tên rồi nhấn **Enter** để vào ô **Thực tế**. Nhập số vừa đếm để xem ngay số thiếu hoặc thừa. Nhấn **Enter** để lưu và chuyển tới dòng cần đếm tiếp. Khi tìm đúng một mã, màn hình quay lại ô tìm kiếm để nhận mã kế tiếp. Nhập **0** khi đã đếm và hết hàng. Nhấn **Esc** để bỏ số đang nhập.
2. Theo dõi số mặt hàng đã đếm/tổng số, số mã có chênh lệch, tổng lượng thiếu và tổng lượng thừa. Chênh lệch = thực tế − số hệ thống tại lúc đếm. Giá trị ước tính dùng giá bán lưu trong đợt, không phải giá vốn. Bộ lọc giúp xem riêng chưa đếm, thiếu, thừa, khớp hoặc cần đếm lại.
3. **Hoàn tất** chỉ khả dụng khi đã nhập đủ tất cả mặt hàng, kể cả hàng tồn 0 hoặc ngừng bán. Nếu tồn kho đổi do bán/nhập/điều chỉnh sau khi đếm, hoặc số đếm đã sang tháng mới, phải đếm lại mặt hàng đó. Mặt hàng mới thêm vào danh mục trong đợt cũng phải được đếm.
4. Kiểm tra bản tổng hợp và xác nhận chốt. Chỉ lúc này tồn kho mới được cập nhật bằng số thực tế, đồng thời lưu lịch sử điều chỉnh cho các mặt hàng chênh lệch trong cùng giao dịch. Lỗi lưu không làm chốt đợt hoặc cập nhật kho một phần. Tài khoản kho nhập và chốt số đếm. Cả quản lý và nhân viên kho đều xem được các đợt đã hoàn tất.

Bảng kiểm kê hiển thị tồn hệ thống tại lúc đếm, số thực tế, thất thoát, số thừa và ngày đếm theo từng mặt hàng. Số thất thoát là phần tồn hệ thống lớn hơn số thực tế. Ô số đếm, thất thoát và số thừa để trống khi chưa đếm.

Trong **Kiểm kê → Đếm hàng**, chọn tháng rồi bấm **Xuất CSV tháng** để xuất toàn bộ mặt hàng của đợt, kể cả dòng chưa đếm hoặc không chênh lệch. Đợt đã chốt được tra theo tháng chốt. File có ngày đếm, ngày chốt, người đếm và ghi chú. Trong **Lịch sử kiểm kê**, chọn tháng để xem và xuất các phiếu kiểm kê lẻ và điều chỉnh kho ghi nhận trong tháng đó.

## Khuyến mãi

Đã có bộ **100 khuyến mãi mẫu** cho 20 nhóm hàng của danh mục 500 sản phẩm. Quản lý mở **Khuyến mãi → Bổ sung khuyến mãi mẫu** để thêm các chương trình còn thiếu. Mỗi nhóm chọn tối đa 5 mặt hàng đang bán và có giá lớn hơn 0; ưu đãi gồm mua 2/3/4/5/6 tặng 1/2, giảm tiền theo nhóm và giảm 5/10/15/20/25%. Mức giảm tiền được điều chỉnh theo giá sản phẩm để tránh giảm hết tiền hàng. Các chương trình mẫu bật từ ngày bổ sung đến hết 30 ngày sau.

Toàn bộ lô được lưu trong một giao dịch. Mã đã có và sản phẩm có chương trình đang bật trùng thời gian sẽ được bỏ qua; thao tác không sửa chương trình cũ, tồn kho, hóa đơn, điểm thành viên hay ca bán hàng. Bấm lại trên cùng danh mục sẽ không tạo trùng, kể cả chương trình mẫu đã được sửa/tắt. Danh sách được tạo tại `src/dacn/data/SamplePromotions.java`; nhập mẫu không tự tạo lại khuyến mãi khi khởi động ứng dụng.

Đăng nhập quản lý → **Khuyến mãi → Thêm khuyến mãi**. Nhập mã như `KM001`, tên, sản phẩm, hình thức, số lượng mua đủ mỗi nhóm, mức ưu đãi và ngày bắt đầu/kết thúc. Có thể sửa, bật/tắt và lọc chương trình đang áp dụng, sắp bắt đầu, đã kết thúc hoặc đã tắt. Mỗi sản phẩm chỉ có một chương trình đang bật trong cùng một khoảng ngày; ngày bắt đầu và kết thúc đều được tính.

- **Mua X tặng Y:** nhập số lượng mua, hệ thống tự thêm quà cùng mã. Ví dụ mua 2 tặng 1: nhập mua 2 sẽ giao 3 và chỉ thu tiền 2; mua 4 được tặng 2. Tồn kho phải đủ cả hàng mua và tặng.
- **Giảm tiền theo nhóm:** ví dụ mua 3 giảm **25.000đ**; mua 6 giảm 50.000đ, mua 4 chỉ giảm một nhóm. Tiền giảm của mỗi nhóm không vượt giá trị nhóm; sản phẩm lẻ còn lại tính giá thường.
- **Giảm phần trăm theo nhóm:** ví dụ mua 3 giảm 10% trên mỗi nhóm đủ 3. Tiền giảm được làm tròn xuống đồng cho từng nhóm.

Tại **Bán hàng**, sản phẩm có ưu đãi được ghi dưới tên. Giỏ hàng và hóa đơn hiển thị số lượng mua, số lượng tặng với giá 0 đồng và tiền giảm trực tiếp nếu có. **Tiền hàng tính phí − giảm trực tiếp − giảm điểm = tổng phải trả**. Khuyến mãi tự áp dụng theo ngày, sau đó mới đổi điểm thành viên. Điểm mới được tính trên tiền thực trả. CSV tách giá trị quà tặng, tiền hàng tính phí và tiền giảm trực tiếp. Hóa đơn đã thanh toán giữ tên ưu đãi, quà và mức giảm tại thời điểm mua dù chương trình được sửa sau đó. Số lượng xuất kho bao gồm quà tặng.

Ví dụ: dầu ăn giá 52.000đ, mua 3 giảm 25.000đ → tiền hàng 156.000đ, thực trả 131.000đ trước khi đổi điểm. Chương trình chỉ áp dụng khi đã được tạo và bật; thêm chức năng không tự thay đổi giá bán của sản phẩm hiện có.

## Thử một quy trình hoàn chỉnh

1. Đăng nhập `admin`, mở **Sản phẩm**, thêm sản phẩm với mã duy nhất, tên, nhóm, đơn vị, giá và số lượng. Có thể tìm không dấu, sắp xếp bằng tiêu đề cột hoặc đổi trạng thái kinh doanh.
2. Đăng nhập `kho`, vào **Kho hàng → Lập phiếu nhập** rồi chọn nhà cung cấp. Tìm mã hoặc tên sản phẩm và dùng **Enter** để chọn hàng, chuyển sang giá nhập rồi thêm dòng. Gõ `SP001*5@7000` và Enter để thêm 5 đơn vị với giá 7.000đ, hoặc `SP001*5` và Enter để nhập giá riêng. Các dòng cùng mã và giá được gộp. Chọn **Lưu phiếu nhập** hoặc **Ctrl + Enter** để cập nhật tồn kho.
3. Trong **Kho hàng**, chọn sản phẩm rồi **Kiểm kê sản phẩm đã chọn**. Nhập số thực tế và ghi chú. Nếu có chênh lệch, hệ thống hỏi xác nhận trước khi điều chỉnh. Lịch sử nhập và kiểm kê nằm ở các tab tương ứng.
4. Đăng nhập `banhang`, mở ca trong **Ca bán hàng**, sau đó mở **Khách hàng → Đăng ký thành viên**. Số điện thoại phải hợp lệ và chưa tồn tại.
5. Vào **Bán hàng**, tìm/chọn sản phẩm, nhập số lượng rồi **Thêm vào hóa đơn**. Có thể nhập mã như `SP001` và nhấn Enter; nhập `SP001*5` rồi Enter để thêm 5 sản phẩm cùng lúc. Máy quét dạng bàn phím có thể nhập mã theo cách này. Chọn một dòng trong giỏ để tăng/giảm bằng **− / +**, hoặc nhập số lượng mua mới rồi Enter; nhập **0** để xóa dòng. Số lượng tặng và tiền khuyến mãi được tính lại, tồn kho chỉ trừ khi thanh toán thành công. Chọn khách thành viên hoặc khách lẻ; thành viên có thể nhập điểm muốn dùng trong khung **Điểm thành viên**.
6. Chọn phương thức, kiểm tra tổng tiền, nhập tiền khách đưa nếu dùng tiền mặt, rồi **Thanh toán & xem hóa đơn**. Hóa đơn hiển thị tiền thừa, cho in và lưu TXT. Có thể xem/in lại từ **Hóa đơn** bằng nút hoặc nhấp đúp dòng.
7. Đăng nhập `admin` hoặc `ketoan`, mở **Báo cáo**, chọn ngày theo `yyyy-MM-dd` và bấm **Áp dụng**. Xem biểu đồ doanh thu, tab hàng bán chạy hoặc chi tiết hóa đơn. **Xuất CSV** xuất dữ liệu đã áp dụng; tại tab hàng bán chạy sẽ xuất bảng xếp hạng. File UTF-8 có BOM, phân cách bằng dấu chấm phẩy.

Ngoài 3 nhà cung cấp cơ bản, danh mục mẫu có 40 nhà cung cấp thuộc 20 nhóm hàng. Trong **Nhà cung cấp**, quản lý hoặc nhân viên kho có thể bấm **Bổ sung nhà cung cấp mẫu**. Các mã `NCCM001` đến `NCCM040` có tên và liên hệ mẫu để thử lập phiếu nhập. Thao tác bổ sung bỏ qua mã hoặc tên mẫu đã có.

Để bật **VietQR**, tài khoản quản lý mở **Tổng quan → Thiết lập VietQR**, bật tùy chọn và nhập tên ngân hàng, mã BIN 6 số, số tài khoản cùng tên chủ tài khoản. Thiết lập lưu tại máy trong `config/transfer.properties`.

Tại **Bán hàng**, chọn **Chuyển khoản → Tạo mã VietQR**. Mã được tạo tại máy với số tiền thực trả sau khuyến mãi và đổi điểm, kèm nội dung chuyển khoản. Nhân viên đối chiếu tiền về và nội dung trong ứng dụng ngân hàng rồi xác nhận để chốt hóa đơn. Trạng thái chuyển khoản được xác nhận thủ công. Hóa đơn 0 đồng có thể chốt ngay.

Hóa đơn mới dùng tiền mặt hoặc chuyển khoản. Khi chưa bật VietQR, chuyển khoản có chế độ mô phỏng giao dịch thất bại. In sử dụng hộp thoại in của hệ điều hành.
