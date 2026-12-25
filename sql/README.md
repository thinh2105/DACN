# Cấu hình MySQL cho MiniMart

Cài MySQL 8.0 trở lên. Dự án có sẵn MySQL Connector/J trong `lib/`. Bảng và liên kết được định nghĩa tại [schema.sql](../src/dacn/data/schema.sql).

## Thiết lập ban đầu

1. Tạo một cơ sở dữ liệu thử nghiệm riêng. Có thể dùng [create-database.sql](create-database.sql) trong MySQL Workbench.
2. Dùng tài khoản MySQL được cấp quyền trên cơ sở dữ liệu này, gồm quyền tạo và cập nhật cấu trúc bảng khi khởi tạo hoặc nâng cấp.
3. Sao chép [database.example.properties](../config/database.example.properties) thành `config/database.properties`. Điều chỉnh tên cơ sở dữ liệu, máy chủ và tài khoản theo môi trường của bạn. Đặt mật khẩu bằng `MINIMART_DB_PASSWORD` hoặc trong tệp cấu hình cục bộ.
4. Mở `run.bat` để chạy ứng dụng. Có thể chạy `check-database.bat` trong cửa sổ dòng lệnh để khởi tạo và kiểm tra kết nối. Trên cơ sở dữ liệu trống, hãy đặt mật khẩu cho từng tài khoản khi được hỏi.
5. Chọn cơ sở dữ liệu trong MySQL Workbench, mở [queries.sql](queries.sql) và điều chỉnh lệnh `USE` nếu bạn đã chọn tên khác.

Biến môi trường `MINIMART_DB_HOST`, `MINIMART_DB_PORT`, `MINIMART_DB_NAME`, `MINIMART_DB_USER` và `MINIMART_DB_PASSWORD` được ưu tiên hơn tệp cấu hình. Tắt `db.createDatabase` khi đã tạo sẵn cơ sở dữ liệu. Chỉ bật `db.importLegacy` khi chủ động chuyển dữ liệu tin cậy từ tệp cũ. Việc thiết lập mật khẩu lần đầu chỉ áp dụng cho kho dữ liệu trống.

## Các bảng dữ liệu

| Bảng | Nội dung |
| --- | --- |
| `san_pham` | Mã, tên, nhóm, đơn vị, giá bán, tồn kho, trạng thái kinh doanh |
| `khuyen_mai` | Sản phẩm, loại ưu đãi, lượng mua/tặng, mức giảm, ngày áp dụng và trạng thái |
| `khach_hang` | Thành viên, điện thoại duy nhất, địa chỉ, số dư `diem_thuong` |
| `nha_cung_cap` | Thông tin liên hệ nhà cung cấp |
| `nhan_vien` | Tài khoản, vai trò, trạng thái, salt và hash mật khẩu |
| `hoa_don` | Hóa đơn đã thanh toán, thời gian, nhân viên/khách, phương thức, tổng thực trả, giảm giá và snapshot điểm dùng/cộng/số dư |
| `chi_tiet_hoa_don` | Sản phẩm, tên/giá tại thời điểm bán, số lượng |
| `hoa_don_tam` | Hóa đơn đang lập của từng nhân viên bán hàng |
| `chi_tiet_hoa_don_tam` | Các dòng hàng chưa thanh toán |
| `phieu_nhap` | Phiếu nhập đã xác nhận, nhà cung cấp, người lập, tổng tiền |
| `chi_tiet_phieu_nhap` | Các sản phẩm, số lượng, giá nhập của phiếu |
| `kiem_ke` | Số trước/thực tế, người lập và lý do điều chỉnh |
| `dot_kiem_ke` | Kỳ tháng, thời gian bắt đầu/hoàn tất, người mở/chốt đợt |
| `chi_tiet_dot_kiem_ke` | Từng mặt hàng, số hệ thống/thực tế, người đếm, thời gian, ghi chú; thực tế NULL là chưa đếm |
| `ca_ban_hang` | Nhân viên, thời gian mở/chốt, tiền đầu ca, tiền thực tế và ghi chú; chỉ một ca đang mở |
| `hoa_don_ca` | Liên kết rõ hóa đơn với ca, mỗi hóa đơn chỉ thuộc một ca |
| `chi_tiet_ca_ban_hang` | Tồn đầu/cuối, hàng bán/tặng, doanh thu và thông tin sản phẩm lưu theo ca |
| `app_metadata` | Phiên bản schema, bộ sinh mã, số phiên bản dữ liệu, cờ khởi tạo |

```mermaid
erDiagram
    nhan_vien ||--o{ hoa_don : lap
    khach_hang o|--o{ hoa_don : mua
    hoa_don ||--|{ chi_tiet_hoa_don : gom
    san_pham ||--o{ chi_tiet_hoa_don : duoc_ban
    san_pham ||--o{ khuyen_mai : co_uu_dai
    nhan_vien ||--o| hoa_don_tam : dang_lap
    hoa_don_tam ||--o{ chi_tiet_hoa_don_tam : gom
    san_pham ||--o{ chi_tiet_hoa_don_tam : duoc_chon
    nha_cung_cap ||--o{ phieu_nhap : giao_hang
    phieu_nhap ||--|{ chi_tiet_phieu_nhap : gom
    san_pham ||--o{ chi_tiet_phieu_nhap : duoc_nhap
    san_pham ||--o{ kiem_ke : doi_chieu
    dot_kiem_ke ||--|{ chi_tiet_dot_kiem_ke : gom
    san_pham ||--o{ chi_tiet_dot_kiem_ke : duoc_dem
    nhan_vien ||--o{ ca_ban_hang : phu_trach
    ca_ban_hang ||--o{ hoa_don_ca : co
    hoa_don ||--o| hoa_don_ca : thuoc_ca
    ca_ban_hang ||--o{ chi_tiet_ca_ban_hang : luu_ton
    san_pham ||--o{ chi_tiet_ca_ban_hang : trong_ca
```

DDL đầy đủ nằm tại `src/dacn/data/schema.sql`, cũng được đóng vào JAR. Mọi bảng dùng InnoDB và `utf8mb4`; mã là khóa chính, các liên kết có khóa ngoại, tên đăng nhập/điện thoại thành viên có ràng buộc duy nhất. Tiền dùng BIGINT, không dùng số thực.

## Dữ liệu file cũ và giao dịch

Khi `db.importLegacy=true` và MySQL chưa khởi tạo, hệ thống đọc `data/minimart.dat` và nhập toàn bộ dữ liệu trong **một transaction**. File cũ không bị thay đổi/xóa. Sau đó, dữ liệu chỉ được ghi vào MySQL. Nếu database đã có dữ liệu, việc mở lại ứng dụng không tạo lại tài khoản mẫu hoặc ghi đè bằng file cũ. Muốn tạo dữ liệu demo mới, chọn một tên database mới trong cấu hình.

Khi bán hàng, ứng dụng kiểm tra lại tồn kho và điểm thành viên rồi ghi hóa đơn, chi tiết, giảm tồn, trừ/cộng điểm và xóa hóa đơn tạm trong cùng transaction. Lỗi SQL trước commit sẽ rollback. Nếu kết nối bị mất đúng lúc commit, chương trình yêu cầu mở lại và kiểm tra hóa đơn trước khi thử lại để tránh ghi trùng.

Schema v2 thêm `khach_hang.diem_thuong` và bốn cột của `hoa_don`: `giam_gia`, `diem_da_dung`, `diem_tich_luy`, `diem_sau_giao_dich`. Các cột BIGINT có mặc định 0 và ràng buộc không âm. `tong_tien` lưu tiền thực trả sau giảm, còn chi tiết giữ nguyên đơn giá lịch sử. `MySqlDataStore` tự nâng database v1 bằng ALTER bổ sung, giữ nguyên số dư khởi tạo, ID, revision, khách hàng và hóa đơn cũ. Phiên bản chỉ đổi thành 2 sau khi hoàn tất; nếu gián đoạn, lần mở sau tiếp tục các cột còn thiếu. `schema.sql` dùng để tạo database mới; database cũ nên nâng qua ứng dụng để chạy migration.

Schema **v3** thêm `khuyen_mai`, `hoa_don.giam_khuyen_mai` và ba cột của cả `chi_tiet_hoa_don`/`chi_tiet_hoa_don_tam`: `so_luong_tang`, `giam_khuyen_mai`, `ten_khuyen_mai`. `so_luong` tiếp tục là số mua, còn số xuất thực tế là số mua cộng số tặng. Tổng hóa đơn bằng tổng giá trị hàng giao trừ khuyến mãi và trừ đổi điểm. Dữ liệu cũ nhận số tặng/giảm khuyến mãi 0 và tên rỗng.

Schema **v4** thêm `dot_kiem_ke` và `chi_tiet_dot_kiem_ke` để lưu kiểm kê hằng tháng, không sửa nội dung các bảng cũ. Kỳ kiểm kê có dạng `YYYY-MM` và duy nhất; chi tiết có khóa chính ghép `(ma_dot_kiem_ke, ma_san_pham)` và giữ thứ tự, tên, đơn vị, giá bán tại đợt. `so_luong_thuc_te` và thời gian đếm cho phép NULL để phân biệt chưa đếm với đã đếm ra 0. Lưu số đếm chưa làm đổi tồn kho; khi xác nhận hoàn tất, chi tiết đợt, tồn kho, lịch sử `kiem_ke` và revision được ghi trong cùng transaction. Những lần nhập tiếp theo chỉ ghi các dòng thay đổi.

Schema **v5** thêm `ca_ban_hang`, `hoa_don_ca` và `chi_tiet_ca_ban_hang`. Tiền thực tế NULL nghĩa là ca chưa chốt, khác đã chốt với 0 đồng. Cột sinh `quay_dang_mo` với chỉ mục duy nhất giới hạn một ca mở cho quầy. Khóa chính `hoa_don_ca.ma_hoa_don` ngăn cộng một hóa đơn vào hai ca; thứ tự hóa đơn và mặt hàng được lưu riêng. Mở ca lưu tồn đầu, các lần thanh toán chỉ thêm liên kết hóa đơn cùng giao dịch với kho/điểm; chốt lưu tồn hệ thống thực tại thời điểm chốt và tiền đếm thực tế. Các khoản tiền thu được tổng hợp từ hóa đơn bất biến; tiền mặt dùng tổng thực trả, không dùng tiền khách đưa.

Schema hiện tại là **v6**. Migration gỡ chỉ mục duy nhất `uq_dkk_ky` để lưu nhiều đợt kiểm kê trong cùng một tháng theo từng mã đợt. MiniMart dùng quyền mở đợt và khóa phiên MySQL để quản lý tối đa một đợt đang mở.

Migration từ v1 lần lượt qua v2, v3, v4, v5 rồi v6. Có thể chạy tiếp sau gián đoạn. Ứng dụng từ chối phiên bản mới hơn trước khi chạy DDL. Dữ liệu file cũ chưa có đợt kiểm kê hoặc ca được đọc với danh sách tương ứng rỗng.

Phiên bản này chỉ cho một cửa sổ ứng dụng dùng mỗi database cùng lúc. Cần đóng ứng dụng trước khi sửa dữ liệu bằng SQL và mở lại để tải dữ liệu mới. Chưa phải phiên bản bán hàng nhiều quầy đồng thời.

## Kiểm tra

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1 -Test -MySqlTest
```

46 kiểm tra MySQL chạy trên database tạm `minimart_test_*`, bao gồm cố ý gây lỗi khi ghi hóa đơn để xác minh rollback tồn kho, các ràng buộc SQL, lưu/đọc lại và chuyển file. Database chính không bị thay đổi bởi bộ kiểm thử.

Hai lớp kiểm tra điểm thưởng chạy thêm trên `minimart_loyalty_test_*`: migration v1→v2, tiếp tục migration sau gián đoạn, bảo toàn hóa đơn cũ, từ chối schema tương lai, tích/đổi điểm qua checkout, rollback toàn bộ khi SQL lỗi và lưu số dư qua khởi động lại. Các database tạm chỉ được xóa sau khi xác nhận đúng tên thuộc lần kiểm thử.

`MonthlyInventoryMySqlTest` kiểm tra nâng v3→v4, NULL so với 0, lưu/đọc tiến độ và lịch sử, rollback khi chốt sau khi đã ghi thay đổi kho, và ghi từng dòng có thay đổi. Các kiểm tra chạy trên database tạm riêng, không chỉnh database chính.

`ShiftMySqlTest` kiểm tra nâng từ v4 lên phiên bản hiện tại, một ca mở duy nhất, hóa đơn chỉ thuộc một ca, rollback khi gắn hóa đơn/chốt ca, đọc lại sau khởi động và dữ liệu file cũ chưa có ca. Database chính không bị thay đổi bởi bộ kiểm thử.
