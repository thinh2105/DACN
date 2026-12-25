package dacn;

import dacn.data.*;
import dacn.service.StoreService;
import java.nio.file.Path;

/** Kiểm tra kết nối/khởi tạo/migration từ terminal mà không mở giao diện. */
public final class DatabaseCheck {
    private DatabaseCheck() { }
    public static void main(String[] args) {
        try (StoreService service = new StoreService(Stores.configured(
                Path.of(System.getProperty("dacn.data.dir", "data"))))) {
            System.out.println("CONNECTED: " + service.storageDescription());
            // Không yêu cầu đăng nhập ứng dụng và không in thông tin nhạy cảm.
            DatabaseConfig config = DatabaseConfig.load(Path.of(System.getProperty("dacn.db.config", "config/database.properties")));
            try (var connection = config.connect(); var statement = connection.createStatement();
                    var rows = statement.executeQuery("SELECT 'san_pham' AS entity, COUNT(*) AS total FROM san_pham"
                            + " UNION ALL SELECT 'khach_hang',COUNT(*) FROM khach_hang"
                            + " UNION ALL SELECT 'nha_cung_cap',COUNT(*) FROM nha_cung_cap"
                            + " UNION ALL SELECT 'nhan_vien',COUNT(*) FROM nhan_vien"
                            + " UNION ALL SELECT 'hoa_don',COUNT(*) FROM hoa_don"
                            + " UNION ALL SELECT 'dot_kiem_ke',COUNT(*) FROM dot_kiem_ke"
                            + " UNION ALL SELECT 'chi_tiet_dot_kiem_ke',COUNT(*) FROM chi_tiet_dot_kiem_ke"
                            + " UNION ALL SELECT 'ca_ban_hang',COUNT(*) FROM ca_ban_hang"
                            + " UNION ALL SELECT 'hoa_don_ca',COUNT(*) FROM hoa_don_ca"
                            + " UNION ALL SELECT 'chi_tiet_ca_ban_hang',COUNT(*) FROM chi_tiet_ca_ban_hang")) {
                while (rows.next()) System.out.println(rows.getString("entity") + ": " + rows.getLong("total"));
            }
            System.out.println("Database ready. Run run.bat or NetBeans F6.");
        } catch (Exception ex) {
            System.err.println("FAILED: " + ex.getMessage());
            System.exit(1);
        }
    }
}
