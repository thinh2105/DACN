package dacn;

import dacn.data.*;
import dacn.model.Models.*;
import dacn.service.StoreService;
import dacn.ui.AppPanel;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.sql.*;
import java.time.LocalDate;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/** Database kiểm thử riêng; không thêm/sửa/xóa dữ liệu trong minimart của người dùng. */
public final class MySqlIntegrationTest {
    private static int checks;
    private static final LocalDate FIRST = LocalDate.of(2000, 1, 1);
    private static final LocalDate LAST = LocalDate.of(2100, 1, 1);
    private MySqlIntegrationTest() { }

    public static void main(String[] args) throws Exception {
        DatabaseConfig real = DatabaseConfig.load(Path.of(System.getProperty("dacn.db.config", "config/database.properties")));
        String name = "minimart_test_" + Long.toUnsignedString(System.nanoTime());
        DatabaseConfig config = real.forDatabase(name);
        if (!config.database().equals(name)) throw new IllegalStateException("Bỏ MINIMART_DB_NAME khi chạy test để tránh dùng nhầm database.");
        try {
            run(config);
            migration(real, name + "_migration");
            System.out.println("PASS: " + checks + " MySQL integration checks (CRUD, UTF-8, SQL transactions, rollback, restart, migration, UI).");
        } finally { dropOwnedDatabase(config, name); }
    }

    private static void run(DatabaseConfig config) throws Exception {
        Path directory = Files.createTempDirectory(Path.of("build"), "mysql-test-");
        StoreService service = TestAccounts.open(new MySqlDataStore(config, directory));
        try (Connection db = config.connect()) {
            check(count(db, "information_schema.tables", "table_schema=DATABASE()") == 18, "all 18 tables");
            check(count(db, "san_pham", "1=1") == 500, "SQL sample products");
            check(count(db, "nhan_vien", "1=1") == 4, "SQL role accounts");
            check(count(db, "hoa_don", "1=1") == 4, "SQL sample invoices");
            check(count(db, "chi_tiet_hoa_don", "1=1") == 12, "SQL sample invoice lines");
            reject(() -> new MySqlDataStore(config, directory), "exclusive database lock");
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            Session warehouse = login(service, "kho");
            service.saveProduct(manager, new Product("SP_SQL", "Cà phê 'Đắk Lắk' ☕", "Đồ uống", "Hộp", 15000, 20, true), true);
            check(string(db, "SELECT ten_san_pham FROM san_pham WHERE ma_san_pham='SP_SQL'").equals("Cà phê 'Đắk Lắk' ☕"), "prepared SQL and utf8mb4");
            Customer customer = service.registerCustomer(cashier, "Khách SQL mẫu", "0000090008", "Đà Nẵng");
            check(count(db, "khach_hang", "dien_thoai='0000090008'") == 1, "member SQL creation");
            service.saveSupplier(warehouse, new Supplier("NCC_SQL", "NCC kiểm thử", "0000090009", "Huế"), true);
            service.saveSupplier(warehouse, new Supplier("NCC_SQL", "NCC đổi tên", "0000090009", "Huế"), false);
            check(string(db, "SELECT ten_nha_cung_cap FROM nha_cung_cap WHERE ma_nha_cung_cap='NCC_SQL'").equals("NCC đổi tên"), "supplier SQL update");
            service.saveEmployee(manager, null, "Nhân viên SQL", "sqluser", TestAccounts.password(), Role.CASHIER, true);
            check(!string(db, "SELECT password_hash FROM nhan_vien WHERE ten_dang_nhap='sqluser'").equals(new String(TestAccounts.password())), "password remains hashed");
            service.addToDraft(cashier, "SP_SQL", 2);
            check(count(db, "hoa_don_tam", "ma_nhan_vien='NV002'") == 1, "draft header persisted");
            check(number(db, "SELECT so_luong FROM chi_tiet_hoa_don_tam WHERE ma_nhan_vien='NV002'") == 2, "draft lines persisted");
            check(number(db, "SELECT so_luong FROM san_pham WHERE ma_san_pham='SP_SQL'") == 20, "draft does not deduct SQL stock");

            service.close();
            service = TestAccounts.open(new MySqlDataStore(config, directory));
            manager = login(service, "admin");
            cashier = login(service, "banhang");
            warehouse = login(service, "kho");
            check(service.draft(cashier).total() == 30000, "draft reload from SQL");
            StoreService active = service;
            Session cashierSession = cashier;
            Session managerSession = manager;
            reject(() -> active.setProductActive(managerSession, "SP_SQL", false), "pending SQL draft blocks deactivation");
            reject(() -> active.checkout(cashierSession, customer.id(), PaymentMethod.TRANSFER, 0, false), "failed payment");
            check(count(db, "hoa_don", "1=1") == 4 && number(db, "SELECT so_luong FROM san_pham WHERE ma_san_pham='SP_SQL'") == 20, "failed payment unchanged in SQL");
            Invoice paid = service.checkout(cashier, customer.id(), PaymentMethod.CASH, 50000, true);
            check(paid.total() == 30000 && paid.change() == 20000, "payment totals");
            check(number(db, "SELECT so_luong FROM san_pham WHERE ma_san_pham='SP_SQL'") == 18, "payment SQL stock");
            check(count(db, "hoa_don", "1=1") == 5 && count(db, "hoa_don_tam", "1=1") == 0, "invoice and draft transaction");
            service.saveProduct(manager, new Product("SP_SQL", "Tên và giá mới", "Đồ uống", "Hộp", 20000, 18, true), false);
            check(number(db, "SELECT don_gia FROM chi_tiet_hoa_don WHERE ma_san_pham='SP_SQL'") == 15000, "historical price in SQL");
            service.receiveGoods(warehouse, "NCC_SQL", List.of(new ReceiptLine("SP_SQL", "", 2, 9000), new ReceiptLine("SP_SQL", "", 3, 10000)));
            check(number(db, "SELECT so_luong FROM san_pham WHERE ma_san_pham='SP_SQL'") == 23, "receipt stock transaction");
            check(count(db, "phieu_nhap", "1=1") == 1 && count(db, "chi_tiet_phieu_nhap", "1=1") == 2, "receipt SQL detail lines");
            service.checkStock(warehouse, "SP_SQL", 23, 22, "Thiếu một hộp", true);
            check(number(db, "SELECT so_luong FROM san_pham WHERE ma_san_pham='SP_SQL'") == 22, "stock check SQL update");
            check(string(db, "SELECT ghi_chu FROM kiem_ke LIMIT 1").equals("Thiếu một hộp"), "stock check audit UTF-8");

            service.addToDraft(cashier, "SP_SQL", 1);
            long beforeRevision = number(db, "SELECT revision FROM app_metadata WHERE id=1");
            try (Statement statement = db.createStatement()) {
                statement.executeUpdate("CREATE TRIGGER minimart_test_fail BEFORE INSERT ON hoa_don FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Simulated invoice insert failure'");
            }
            try { reject(() -> active.checkout(cashierSession, "", PaymentMethod.CASH, 20000, true), "SQL error mid-transaction"); }
            finally { try (Statement statement = db.createStatement()) { statement.executeUpdate("DROP TRIGGER minimart_test_fail"); } }
            check(number(db, "SELECT so_luong FROM san_pham WHERE ma_san_pham='SP_SQL'") == 22, "SQL rollback restores deducted stock");
            check(count(db, "hoa_don", "1=1") == 5, "SQL rollback leaves no invoice");
            check(count(db, "hoa_don_tam", "1=1") == 1 && service.draft(cashier).total() == 20000, "SQL rollback preserves draft and memory");
            check(number(db, "SELECT revision FROM app_metadata WHERE id=1") == beforeRevision, "SQL rollback metadata revision");
            service.checkout(cashier, "", PaymentMethod.CASH, 20000, true);
            check(count(db, "hoa_don", "1=1") == 6 && number(db, "SELECT so_luong FROM san_pham WHERE ma_san_pham='SP_SQL'") == 21, "retry commits exactly once");
            sqlReject(db, "UPDATE san_pham SET so_luong=-1 WHERE ma_san_pham='SP_SQL'", "SQL negative stock constraint");
            sqlReject(db, "INSERT INTO khach_hang (ma_khach_hang,ho_ten,dien_thoai,dia_chi) VALUES ('KH_DUP','Duplicate','0000090008','')", "SQL unique member constraint");
            sqlReject(db, "INSERT INTO hoa_don_tam VALUES ('MISSING',NULL)", "SQL foreign key constraint");
            Session accountant = login(service, "ketoan");
            check(service.bestSellers(accountant, FIRST, LAST).stream().anyMatch(b -> b.productId().equals("SP_SQL") && b.quantity() == 3 && b.revenue() == 50000), "reports after SQL sales");
            service.setProductActive(manager, "SP_SQL", false);
            check(number(db, "SELECT dang_ban FROM san_pham WHERE ma_san_pham='SP_SQL'") == 0, "product status persisted");
            Staff user = service.employees(manager).stream().filter(u -> u.username().equals("sqluser")).findFirst().orElseThrow();
            service.saveEmployee(manager, user.id(), "Nhân viên đổi tên", user.username(), new char[0], Role.CASHIER, false);
            reject(() -> active.login("sqluser", TestAccounts.password()), "locked SQL employee");
            check(number(db, "SELECT hoat_dong FROM nhan_vien WHERE ten_dang_nhap='sqluser'") == 0, "employee lock persisted");
            service.close();
            service = TestAccounts.open(new MySqlDataStore(config, directory));
            Session reopenedManager = login(service, "admin");
            check(service.invoices(reopenedManager, FIRST, LAST).size() == 6, "invoice history reload");
            check(service.receipts(reopenedManager).get(0).total() == 48000, "receipt details reload");
            check(service.stockChecks(reopenedManager).size() == 1, "audit reload");
            check(service.invoices(reopenedManager, FIRST, LAST).stream().filter(i -> i.id().equals(paid.id())).findFirst().orElseThrow().customerName().equals(customer.name()), "invoice customer snapshot reload");
            StoreService rendered = service;
            SwingUtilities.invokeAndWait(() -> {
                AppPanel app = new AppPanel(rendered, reopenedManager, () -> { });
                app.navigate("Báo cáo");
                app.setSize(1360, 820);
                layout(app);
                BufferedImage image = new BufferedImage(1360, 820, BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics = image.createGraphics();
                app.printAll(graphics);
                graphics.dispose();
                try {
                    Files.createDirectories(Path.of("build", "previews"));
                    ImageIO.write(image, "png", Path.of("build", "previews", "mysql-report.png").toFile());
                } catch (IOException ex) { throw new IllegalStateException(ex); }
            });
            checks++;
        } finally { service.close(); }
    }

    private static void migration(DatabaseConfig original, String name) throws Exception {
        DatabaseConfig config = original.forDatabase(name);
        if (!config.database().equals(name)) throw new IllegalStateException("Unexpected migration test schema.");
        Path directory = Files.createTempDirectory(Path.of("build"), "migration-test-");
        try {
            try (StoreService legacy = TestAccounts.open(directory)) {
                legacy.saveProduct(login(legacy, "admin"), new Product("MIGRATED", "Sản phẩm từ file cũ", "Test", "Cái", 100, 7, true), true);
            }
            byte[] originalFile = Files.readAllBytes(directory.resolve("minimart.dat"));
            try (StoreService mysql = TestAccounts.open(Stores.mysql(config, directory))) {
                check(mysql.products(login(mysql, "admin")).stream().anyMatch(p -> p.id().equals("MIGRATED") && p.stock() == 7), "legacy file migrates to SQL");
            }
            check(java.util.Arrays.equals(originalFile, Files.readAllBytes(directory.resolve("minimart.dat"))), "migration preserves original file");
            try (StoreService legacy = TestAccounts.open(directory)) {
                legacy.saveProduct(login(legacy, "admin"), new Product("FILE_ONLY", "New file data", "Test", "Cái", 100, 1, true), true);
            }
            try (StoreService mysql = TestAccounts.open(Stores.mysql(config, directory))) {
                check(mysql.products(login(mysql, "admin")).stream().noneMatch(p -> p.id().equals("FILE_ONLY")), "initialized SQL never reimports file");
            }
        } finally { dropOwnedDatabase(config, name); }
    }
    private static void dropOwnedDatabase(DatabaseConfig config, String expected) throws Exception {
        if (!expected.startsWith("minimart_test_") || !config.database().equals(expected) || !expected.matches("[a-z0-9_]+")) {
            throw new IllegalStateException("Refusing to remove a database outside this test.");
        }
        try (Connection db = config.connect(); Statement statement = db.createStatement()) {
            statement.executeUpdate("DROP DATABASE `" + expected + "`");
        }
    }
    private static Session login(StoreService service, String user) { return service.login(user, TestAccounts.password()); }
    private static long count(Connection db, String table, String where) throws SQLException { return number(db, "SELECT COUNT(*) FROM " + table + " WHERE " + where); }
    private static long number(Connection db, String sql) throws SQLException {
        try (Statement statement = db.createStatement(); ResultSet rows = statement.executeQuery(sql)) { rows.next(); return rows.getLong(1); }
    }
    private static String string(Connection db, String sql) throws SQLException {
        try (Statement statement = db.createStatement(); ResultSet rows = statement.executeQuery(sql)) { rows.next(); return rows.getString(1); }
    }
    private static void check(boolean condition, String label) { if (!condition) throw new AssertionError(label); checks++; }
    private static void reject(Throwing operation, String label) throws Exception {
        try { operation.run(); }
        catch (IllegalArgumentException | IllegalStateException | IOException expected) { checks++; return; }
        throw new AssertionError("Expected rejection: " + label);
    }
    private static void sqlReject(Connection db, String sql, String label) throws SQLException {
        try (Statement statement = db.createStatement()) { statement.executeUpdate(sql); }
        catch (SQLException expected) { checks++; return; }
        throw new AssertionError("Expected SQL rejection: " + label);
    }
    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) if (child instanceof Container nested) layout(nested);
    }
    @FunctionalInterface private interface Throwing { void run() throws Exception; }
}
