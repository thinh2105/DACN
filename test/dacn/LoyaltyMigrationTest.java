package dacn;

import dacn.data.DataStore.State;
import dacn.data.DatabaseConfig;
import dacn.data.MySqlDataStore;
import dacn.model.Models.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Uses only uniquely named databases owned by this test; never opens the configured application database. */
public final class LoyaltyMigrationTest {
    private static final String PREFIX = "minimart_loyalty_test_";
    private static int checks;

    private LoyaltyMigrationTest() { }

    public static void main(String[] args) throws Exception {
        DatabaseConfig original = DatabaseConfig.load(Path.of(args.length == 0 ? "config/database.properties" : args[0]));
        String run = PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        runOwned(original, run + "_fresh", LoyaltyMigrationTest::freshAndRollback);
        runOwned(original, run + "_v1", LoyaltyMigrationTest::versionOne);
        runOwned(original, run + "_partial", LoyaltyMigrationTest::partialMigration);
        runOwned(original, run + "_future", LoyaltyMigrationTest::unknownVersion);
        System.out.println("PASS: " + checks + " MySQL loyalty checks (fresh v6, v1 migration, resume, snapshots, rollback, future-version refusal).");
    }

    private static void runOwned(DatabaseConfig original, String name, DatabaseTest operation) throws Exception {
        DatabaseConfig config = original.forDatabase(name);
        requireOwned(config, name);
        Path directory = Files.createTempDirectory(Path.of("build"), "loyalty-migration-");
        try { operation.run(config, directory); }
        finally {
            requireOwned(config, name);
            try (Connection db = config.connect(); Statement statement = db.createStatement()) {
                statement.executeUpdate("DROP DATABASE `" + name + "`");
            }
        }
    }

    private static void requireOwned(DatabaseConfig config, String name) {
        if (!name.startsWith(PREFIX) || !name.matches("[a-z0-9_]{1,64}") || !name.equals(config.database())) {
            throw new IllegalStateException("Refusing to access a database outside this loyalty test.");
        }
    }

    private static void freshAndRollback(DatabaseConfig config, Path directory) throws Exception {
        State committed;
        try (MySqlDataStore store = new MySqlDataStore(config, directory); Connection db = config.connect()) {
            check(store.load() == null, "fresh v6 starts uninitialized");
            check(number(db, "SELECT schema_version FROM app_metadata WHERE id=1") == 6, "fresh schema is v6");
            check(tableCount(db) == 18, "fresh schema contains eighteen tables");
            State before = fixture(500);
            before.invoices.clear();
            store.save(before);
            long revision = number(db, "SELECT revision FROM app_metadata WHERE id=1");
            State paid = before.copy();
            paid.products.put("P1", before.products.get("P1").withStock(8));
            paid.customers.put("K1", new Customer("K1", "Khách thành viên", "0000090002", "Hà Nội", 483));
            paid.drafts.clear();
            paid.invoices.put("H_NEW", discountedInvoice());
            paid.sequence++;
            execute(db, "CREATE TRIGGER loyalty_test_fail BEFORE UPDATE ON app_metadata FOR EACH ROW "
                    + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Loyalty rollback fixture'");
            try { reject(() -> store.save(paid), "late SQL failure rejects full loyalty transaction"); }
            finally { execute(db, "DROP TRIGGER loyalty_test_fail"); }
            check(number(db, "SELECT diem_thuong FROM khach_hang WHERE ma_khach_hang='K1'") == 500, "rollback restores member balance");
            check(number(db, "SELECT so_luong FROM san_pham WHERE ma_san_pham='P1'") == 10, "rollback restores stock");
            check(number(db, "SELECT COUNT(*) FROM hoa_don") == 0, "rollback removes invoice and reward snapshot");
            check(number(db, "SELECT COUNT(*) FROM hoa_don_tam") == 1
                    && number(db, "SELECT COUNT(*) FROM chi_tiet_hoa_don_tam") == 1, "rollback restores deleted draft and lines");
            check(number(db, "SELECT revision FROM app_metadata WHERE id=1") == revision
                    && number(db, "SELECT sequence_value FROM app_metadata WHERE id=1") == before.sequence,
                    "rollback preserves revision and ID sequence");
            store.save(paid);
            check(number(db, "SELECT revision FROM app_metadata WHERE id=1") == revision + 1, "retry commits one revision");
            check(number(db, "SELECT diem_thuong FROM khach_hang WHERE ma_khach_hang='K1'") == 483
                    && number(db, "SELECT so_luong FROM san_pham WHERE ma_san_pham='P1'") == 8,
                    "stock and reward balance commit together");
            check(number(db, "SELECT COUNT(*) FROM hoa_don") == 1 && number(db, "SELECT COUNT(*) FROM hoa_don_tam") == 0,
                    "one invoice committed and draft cleared");
            committed = store.load();
            checkSnapshot(committed.invoices.get("H_NEW"));
            check(committed.customers.get("K1").points() == 483, "member balance reloads");
            sqlReject(db, "UPDATE khach_hang SET diem_thuong=-1 WHERE ma_khach_hang='K1'", "negative member points constraint");
            for (String field : List.of("giam_gia", "diem_da_dung", "diem_tich_luy", "diem_sau_giao_dich")) {
                sqlReject(db, "UPDATE hoa_don SET " + field + "=-1 WHERE ma_hoa_don='H_NEW'", "negative invoice " + field + " constraint");
            }
            execute(db, "UPDATE hoa_don SET tong_tien=1 WHERE ma_hoa_don='H_NEW'");
            try { reject(store::load, "stored net total must equal line subtotal minus discount"); }
            finally { execute(db, "UPDATE hoa_don SET tong_tien=38000 WHERE ma_hoa_don='H_NEW'"); }
            committed = store.load();
            Customer member = committed.customers.get("K1");
            committed.customers.put(member.id(), new Customer(member.id(), "Tên mới", member.phone(), "Địa chỉ mới", 3_000_000_000L));
            store.save(committed);
        }
        try (MySqlDataStore store = new MySqlDataStore(config, directory); Connection db = config.connect()) {
            State reopened = store.load();
            check(reopened.customers.get("K1").points() == 3_000_000_000L, "BIGINT balance survives repeated open");
            check(reopened.customers.get("K1").name().equals("Tên mới")
                    && reopened.customers.get("K1").address().equals("Địa chỉ mới"), "customer fields and balance update together");
            checkSnapshot(reopened.invoices.get("H_NEW"));
            check(tableCount(db) == 18, "reopen does not create extra tables");
        }
    }

    private static void versionOne(DatabaseConfig config, Path directory) throws Exception {
        prepareVersionOne(config);
        try (MySqlDataStore store = new MySqlDataStore(config, directory); Connection db = config.connect()) {
            State migrated = store.load();
            check(number(db, "SELECT schema_version FROM app_metadata WHERE id=1") == 6, "v1 upgrades to v6");
            check(number(db, "SELECT revision FROM app_metadata WHERE id=1") == 27
                    && number(db, "SELECT sequence_value FROM app_metadata WHERE id=1") == 4321
                    && number(db, "SELECT initialized FROM app_metadata WHERE id=1") == 1, "migration preserves metadata state");
            check(migrated.customers.get("K1").points() == 0, "old members start at zero points");
            Invoice historical = migrated.invoices.get("H_OLD");
            check(historical.subtotal() == 40000 && historical.total() == 40000 && historical.discount() == 0
                    && historical.pointsUsed() == 0 && historical.pointsEarned() == 0 && historical.pointsBalanceAfter() == 0,
                    "historical invoices remain unchanged with zero reward snapshots");
            check(migrated.products.get("P1").stock() == 10 && migrated.drafts.get("U1").lines().size() == 1,
                    "migration preserves stock and pending draft");
            check(tableCount(db) == 18, "migration adds promotion, inventory and shift tables");
            migrated.customers.put("K1", new Customer("K1", "Khách cũ", "0000090002", "Hà Nội", 1200));
            store.save(migrated);
        }
        try (MySqlDataStore store = new MySqlDataStore(config, directory); Connection db = config.connect()) {
            check(store.load().customers.get("K1").points() == 1200, "opening migrated database does not reset points");
            check(number(db, "SELECT revision FROM app_metadata WHERE id=1") == 28, "reopen does not reset or increment revision");
        }
    }

    private static void partialMigration(DatabaseConfig config, Path directory) throws Exception {
        prepareVersionOne(config);
        try (Connection db = config.connect()) {
            execute(db, "ALTER TABLE khach_hang ADD COLUMN diem_thuong BIGINT NOT NULL DEFAULT 0, "
                    + "ADD CONSTRAINT ck_kh_diem CHECK (diem_thuong>=0)");
            execute(db, "UPDATE khach_hang SET diem_thuong=12345 WHERE ma_khach_hang='K1'");
            execute(db, "ALTER TABLE hoa_don ADD COLUMN giam_gia BIGINT NOT NULL DEFAULT 0");
            execute(db, "UPDATE hoa_don SET giam_gia=1000,tong_tien=39000 WHERE ma_hoa_don='H_OLD'");
        }
        try (MySqlDataStore store = new MySqlDataStore(config, directory); Connection db = config.connect()) {
            State resumed = store.load();
            check(resumed.customers.get("K1").points() == 12345, "partial migration preserves already added balances");
            check(resumed.invoices.get("H_OLD").discount() == 1000 && resumed.invoices.get("H_OLD").total() == 39000,
                    "partial migration preserves already added invoice discounts");
            check(number(db, "SELECT schema_version FROM app_metadata WHERE id=1") == 6, "partial migration finishes at v6");
            sqlReject(db, "UPDATE hoa_don SET diem_tich_luy=-1 WHERE ma_hoa_don='H_OLD'", "resumed migration adds reward constraint");
        }
    }

    private static void unknownVersion(DatabaseConfig config, Path directory) throws Exception {
        prepareVersionOne(config);
        try (Connection db = config.connect()) {
            execute(db, "UPDATE app_metadata SET schema_version=99 WHERE id=1");
            // A missing empty table makes an accidental CREATE pass observable.
            execute(db, "DROP TABLE kiem_ke");
        }
        reject(() -> { try (MySqlDataStore ignored = new MySqlDataStore(config, directory)) { } }, "future schema version refused");
        try (Connection db = config.connect()) {
            check(number(db, "SELECT schema_version FROM app_metadata WHERE id=1") == 99
                    && number(db, "SELECT revision FROM app_metadata WHERE id=1") == 27
                    && number(db, "SELECT sequence_value FROM app_metadata WHERE id=1") == 4321, "future metadata untouched");
            check(number(db, "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND "
                    + "((TABLE_NAME='khach_hang' AND COLUMN_NAME='diem_thuong') OR (TABLE_NAME='hoa_don' "
                    + "AND COLUMN_NAME IN ('giam_gia','diem_da_dung','diem_tich_luy','diem_sau_giao_dich')))") == 0,
                    "future schema refused before any migration columns");
            check(tableCount(db) == 11 && number(db, "SELECT COUNT(*) FROM hoa_don") == 1, "future schema refused before any CREATE or data change");
        }
    }

    private static State fixture(long points) {
        State state = new State();
        state.sequence = 4321;
        state.products.put("P1", new Product("P1", "Sản phẩm kiểm thử", "Test", "Hộp", 20000, 10, true));
        state.customers.put("K1", new Customer("K1", "Khách cũ", "0000090002", "Hà Nội", points));
        state.users.put("U1", new User("U1", "Thu ngân", "cashier", "salt", "hash", Role.CASHIER, true));
        SaleLine line = new SaleLine("P1", "Sản phẩm kiểm thử", "Hộp", 20000, 2);
        state.invoices.put("H_OLD", new Invoice("H_OLD", LocalDateTime.of(2026, 1, 1, 9, 0), "U1", "Thu ngân",
                "K1", "Khách cũ", List.of(line), PaymentMethod.CASH, 50000));
        state.drafts.put("U1", new Draft("U1", "K1", List.of(line)));
        return state;
    }

    private static Invoice discountedInvoice() {
        return new Invoice("H_NEW", LocalDateTime.of(2026, 1, 2, 9, 0), "U1", "Thu ngân", "K1", "Khách thành viên",
                List.of(new SaleLine("P1", "Sản phẩm kiểm thử", "Hộp", 20000, 2)), PaymentMethod.CASH, 50000,
                2000, 20, 3, 483);
    }

    private static void checkSnapshot(Invoice invoice) {
        check(invoice.subtotal() == 40000 && invoice.discount() == 2000 && invoice.total() == 38000 && invoice.change() == 12000,
                "discounted invoice subtotal, net total and change reload");
        check(invoice.pointsUsed() == 20 && invoice.pointsEarned() == 3 && invoice.pointsBalanceAfter() == 483,
                "all invoice reward snapshots reload unchanged");
    }

    private static void prepareVersionOne(DatabaseConfig config) throws Exception {
        try (Connection db = config.connect()) {
            for (String sql : VERSION_ONE_SCHEMA.replaceAll("(?m)^\\s*--.*$", "").split(";")) {
                if (!sql.isBlank()) execute(db, sql.strip());
            }
            execute(db, "INSERT INTO san_pham VALUES ('P1','Sản phẩm kiểm thử','Test','Hộp',20000,10,1)");
            execute(db, "INSERT INTO khach_hang VALUES ('K1','Khách cũ','0000090002','Hà Nội')");
            execute(db, "INSERT INTO nhan_vien VALUES ('U1','Thu ngân','cashier','salt','hash','CASHIER',1)");
            execute(db, "INSERT INTO hoa_don VALUES ('H_OLD','2026-01-01 09:00:00','U1','Thu ngân','K1','Khách cũ','CASH',50000,40000)");
            execute(db, "INSERT INTO chi_tiet_hoa_don VALUES ('H_OLD',0,'P1','Sản phẩm kiểm thử','Hộp',20000,2)");
            execute(db, "INSERT INTO hoa_don_tam VALUES ('U1','K1')");
            execute(db, "INSERT INTO chi_tiet_hoa_don_tam VALUES ('U1',0,'P1','Sản phẩm kiểm thử','Hộp',20000,2)");
            execute(db, "UPDATE app_metadata SET initialized=1,sequence_value=4321,revision=27 WHERE id=1");
        }
    }

    private static long tableCount(Connection db) throws SQLException {
        return number(db, "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_TYPE='BASE TABLE'");
    }
    private static long number(Connection db, String sql) throws SQLException {
        try (Statement statement = db.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            if (!result.next()) throw new SQLException("Expected a scalar test result.");
            return result.getLong(1);
        }
    }
    private static void execute(Connection db, String sql) throws SQLException {
        try (Statement statement = db.createStatement()) { statement.executeUpdate(sql); }
    }
    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        checks++;
    }
    private static void reject(Operation operation, String description) throws Exception {
        try { operation.run(); }
        catch (IOException expected) { checks++; return; }
        throw new AssertionError("Expected rejection: " + description);
    }
    private static void sqlReject(Connection db, String sql, String description) throws SQLException {
        try { execute(db, sql); }
        catch (SQLException expected) { checks++; return; }
        throw new AssertionError("Expected SQL rejection: " + description);
    }
    @FunctionalInterface private interface Operation { void run() throws Exception; }
    @FunctionalInterface private interface DatabaseTest { void run(DatabaseConfig config, Path directory) throws Exception; }

    // Frozen v1 DDL, deliberately independent from the current schema resource.
    private static final String VERSION_ONE_SCHEMA = """
-- MiniMart schema v1, recovered from the existing database.
-- Schema only; no customer records, passwords or DROP statements.

CREATE TABLE IF NOT EXISTS `app_metadata` (
  `id` int NOT NULL,
  `schema_version` int NOT NULL,
  `sequence_value` bigint NOT NULL DEFAULT '100',
  `revision` bigint NOT NULL DEFAULT '0',
  `initialized` tinyint(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `san_pham` (
  `ma_san_pham` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_san_pham` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `nhom_hang` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `don_vi` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `gia_ban` bigint NOT NULL,
  `so_luong` int NOT NULL,
  `dang_ban` tinyint(1) NOT NULL DEFAULT '1',
  PRIMARY KEY (`ma_san_pham`),
  CONSTRAINT `ck_sp_gia` CHECK ((`gia_ban` between 0 and 1000000000)),
  CONSTRAINT `ck_sp_sl` CHECK ((`so_luong` between 0 and 1000000))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `khach_hang` (
  `ma_khach_hang` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ho_ten` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `dien_thoai` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `dia_chi` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  PRIMARY KEY (`ma_khach_hang`),
  UNIQUE KEY `dien_thoai` (`dien_thoai`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `nha_cung_cap` (
  `ma_nha_cung_cap` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_nha_cung_cap` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `dien_thoai` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `dia_chi` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`ma_nha_cung_cap`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `nhan_vien` (
  `ma_nhan_vien` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ho_ten` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_dang_nhap` varchar(40) COLLATE utf8mb4_unicode_ci NOT NULL,
  `password_salt` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL,
  `password_hash` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL,
  `vai_tro` enum('MANAGER','CASHIER','WAREHOUSE','ACCOUNTANT') COLLATE utf8mb4_unicode_ci NOT NULL,
  `hoat_dong` tinyint(1) NOT NULL DEFAULT '1',
  PRIMARY KEY (`ma_nhan_vien`),
  UNIQUE KEY `ten_dang_nhap` (`ten_dang_nhap`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `hoa_don` (
  `ma_hoa_don` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thoi_gian` datetime(6) NOT NULL,
  `ma_nhan_vien` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_nhan_vien` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ma_khach_hang` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `ten_khach_hang` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `phuong_thuc` enum('CASH','TRANSFER','CARD') COLLATE utf8mb4_unicode_ci NOT NULL,
  `tien_khach_dua` bigint NOT NULL,
  `tong_tien` bigint NOT NULL,
  PRIMARY KEY (`ma_hoa_don`),
  KEY `fk_hd_kh` (`ma_khach_hang`),
  KEY `idx_hd_thoi_gian` (`thoi_gian`),
  KEY `idx_hd_nv_ngay` (`ma_nhan_vien`,`thoi_gian`),
  CONSTRAINT `fk_hd_kh` FOREIGN KEY (`ma_khach_hang`) REFERENCES `khach_hang` (`ma_khach_hang`),
  CONSTRAINT `fk_hd_nv` FOREIGN KEY (`ma_nhan_vien`) REFERENCES `nhan_vien` (`ma_nhan_vien`),
  CONSTRAINT `ck_hd_tien` CHECK (((`tong_tien` >= 0) and (`tien_khach_dua` >= `tong_tien`)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `chi_tiet_hoa_don` (
  `ma_hoa_don` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thu_tu` int NOT NULL,
  `ma_san_pham` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_san_pham` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `don_vi` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `don_gia` bigint NOT NULL,
  `so_luong` int NOT NULL,
  PRIMARY KEY (`ma_hoa_don`,`thu_tu`),
  UNIQUE KEY `uq_cthd_sp` (`ma_hoa_don`,`ma_san_pham`),
  KEY `fk_cthd_sp` (`ma_san_pham`),
  CONSTRAINT `fk_cthd_hd` FOREIGN KEY (`ma_hoa_don`) REFERENCES `hoa_don` (`ma_hoa_don`) ON DELETE CASCADE,
  CONSTRAINT `fk_cthd_sp` FOREIGN KEY (`ma_san_pham`) REFERENCES `san_pham` (`ma_san_pham`),
  CONSTRAINT `ck_cthd_gia` CHECK ((`don_gia` >= 0)),
  CONSTRAINT `ck_cthd_sl` CHECK ((`so_luong` > 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `hoa_don_tam` (
  `ma_nhan_vien` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ma_khach_hang` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`ma_nhan_vien`),
  KEY `fk_hdt_kh` (`ma_khach_hang`),
  CONSTRAINT `fk_hdt_kh` FOREIGN KEY (`ma_khach_hang`) REFERENCES `khach_hang` (`ma_khach_hang`),
  CONSTRAINT `fk_hdt_nv` FOREIGN KEY (`ma_nhan_vien`) REFERENCES `nhan_vien` (`ma_nhan_vien`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `chi_tiet_hoa_don_tam` (
  `ma_nhan_vien` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thu_tu` int NOT NULL,
  `ma_san_pham` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_san_pham` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `don_vi` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `don_gia` bigint NOT NULL,
  `so_luong` int NOT NULL,
  PRIMARY KEY (`ma_nhan_vien`,`thu_tu`),
  UNIQUE KEY `uq_cthdt_sp` (`ma_nhan_vien`,`ma_san_pham`),
  KEY `fk_cthdt_sp` (`ma_san_pham`),
  CONSTRAINT `fk_cthdt_sp` FOREIGN KEY (`ma_san_pham`) REFERENCES `san_pham` (`ma_san_pham`),
  CONSTRAINT `fk_cthdt_tam` FOREIGN KEY (`ma_nhan_vien`) REFERENCES `hoa_don_tam` (`ma_nhan_vien`) ON DELETE CASCADE,
  CONSTRAINT `ck_cthdt_gia` CHECK ((`don_gia` >= 0)),
  CONSTRAINT `ck_cthdt_sl` CHECK ((`so_luong` > 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `phieu_nhap` (
  `ma_phieu_nhap` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thoi_gian` datetime(6) NOT NULL,
  `ma_nha_cung_cap` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_nha_cung_cap` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_nhan_vien` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `tong_tien` bigint NOT NULL,
  PRIMARY KEY (`ma_phieu_nhap`),
  KEY `fk_pn_ncc` (`ma_nha_cung_cap`),
  KEY `idx_pn_thoi_gian` (`thoi_gian`),
  CONSTRAINT `fk_pn_ncc` FOREIGN KEY (`ma_nha_cung_cap`) REFERENCES `nha_cung_cap` (`ma_nha_cung_cap`),
  CONSTRAINT `ck_pn_tien` CHECK ((`tong_tien` >= 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `chi_tiet_phieu_nhap` (
  `ma_phieu_nhap` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thu_tu` int NOT NULL,
  `ma_san_pham` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_san_pham` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `so_luong` int NOT NULL,
  `gia_nhap` bigint NOT NULL,
  PRIMARY KEY (`ma_phieu_nhap`,`thu_tu`),
  KEY `fk_ctpn_sp` (`ma_san_pham`),
  CONSTRAINT `fk_ctpn_pn` FOREIGN KEY (`ma_phieu_nhap`) REFERENCES `phieu_nhap` (`ma_phieu_nhap`) ON DELETE CASCADE,
  CONSTRAINT `fk_ctpn_sp` FOREIGN KEY (`ma_san_pham`) REFERENCES `san_pham` (`ma_san_pham`),
  CONSTRAINT `ck_ctpn_gia` CHECK ((`gia_nhap` >= 0)),
  CONSTRAINT `ck_ctpn_sl` CHECK ((`so_luong` > 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `kiem_ke` (
  `ma_kiem_ke` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thoi_gian` datetime(6) NOT NULL,
  `ma_san_pham` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_san_pham` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `so_luong_truoc` int NOT NULL,
  `so_luong_thuc_te` int NOT NULL,
  `ten_nhan_vien` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ghi_chu` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`ma_kiem_ke`),
  KEY `fk_kk_sp` (`ma_san_pham`),
  KEY `idx_kk_thoi_gian` (`thoi_gian`),
  CONSTRAINT `fk_kk_sp` FOREIGN KEY (`ma_san_pham`) REFERENCES `san_pham` (`ma_san_pham`),
  CONSTRAINT `ck_kk_sl` CHECK (((`so_luong_truoc` >= 0) and (`so_luong_thuc_te` >= 0)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO app_metadata (id, schema_version) VALUES (1, 1);
""";
}
