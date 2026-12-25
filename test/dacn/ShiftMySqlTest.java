package dacn;

import dacn.data.*;
import dacn.data.DataStore.State;
import dacn.model.Models.*;
import dacn.service.StoreService;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;
import javax.tools.ToolProvider;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Every SQL mutation is confined to uniquely named databases created by this test. */
public final class ShiftMySqlTest {
    private static final String PREFIX = "minimart_shift_test_";
    private static int checks;
    private ShiftMySqlTest() { }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("build"));
        legacyFile();
        DatabaseConfig original = DatabaseConfig.load(Path.of(args.length == 0 ? "config/database.properties" : args[0]));
        String run = PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        owned(original, run + "_checkout", ShiftMySqlTest::migrationAndCheckout);
        owned(original, run + "_resume", ShiftMySqlTest::resumeMigration);
        owned(original, run + "_future", ShiftMySqlTest::futureVersion);
        System.out.println("PASS: " + checks + " shift SQL checks (v4 migration, legacy files, invoice membership, payment totals, register uniqueness, snapshot preservation, rollback and restart).");
    }

    private static void owned(DatabaseConfig original, String name, DatabaseTest operation) throws Exception {
        DatabaseConfig config = original.forDatabase(name);
        requireOwned(config, name);
        Path directory = Files.createTempDirectory(Path.of("build"), "shift-sql-");
        try { operation.run(config, directory); }
        finally {
            requireOwned(config, name);
            try (Connection db = config.connect()) { execute(db, "DROP DATABASE `" + name + "`"); }
        }
    }

    private static void migrationAndCheckout(DatabaseConfig config, Path directory) throws Exception {
        prepareV4(config);
        Map<String, List<List<String>>> before;
        try (Connection db = config.connect()) { before = oldRows(db); }
        String shiftId;
        SalesShift closed;
        try (StoreService service = TestAccounts.open(new MySqlDataStore(config, directory)); Connection db = config.connect()) {
            check(number(db, "SELECT schema_version FROM app_metadata WHERE id=1") == 6 && tableCount(db) == 18,
                    "v4 upgrades add exactly three shift tables and reach schema v6");
            check(before.equals(oldRows(db)), "migration preserves all original columns and rows");
            check(number(db, "SELECT revision FROM app_metadata WHERE id=1") == 27
                    && number(db, "SELECT sequence_value FROM app_metadata WHERE id=1") == 4321, "migration preserves revision and ID sequence");
            Session cashier = service.login("cashier", TestAccounts.password());
            check(service.salesShifts(cashier).isEmpty() && number(db, "SELECT COUNT(*) FROM hoa_don_ca") == 0,
                    "historical invoices remain outside new shifts");
            SalesShift opened = service.openShift(cashier, 50000);
            shiftId = opened.id();
            check(number(db, "SELECT COUNT(*) FROM chi_tiet_ca_ban_hang") == 2
                    && number(db, "SELECT COUNT(*) FROM ca_ban_hang WHERE tien_dem_thuc_te IS NULL") == 1,
                    "opening snapshot includes inactive zero-stock products and leaves actual cash NULL");
            check(service.activeShift(cashier).id().equals(shiftId), "new shift is active for its owner");
            rejectSql(db, "INSERT INTO ca_ban_hang (ma_ca,ma_nhan_vien,ten_nhan_vien,thoi_gian_mo,tien_dau_ca) "
                    + "VALUES ('SECOND','U1','Thu ngân',NOW(6),0)", "database enforces one globally open register");
            rejectSql(db, "UPDATE ca_ban_hang SET tien_dau_ca=-1 WHERE ma_ca='" + shiftId + "'", "negative opening cash is rejected");
            service.discardDraft(cashier);
            service.addToDraft(cashier, "P1", 2);
            long revision = number(db, "SELECT revision FROM app_metadata WHERE id=1");
            long sequence = number(db, "SELECT sequence_value FROM app_metadata WHERE id=1");
            for (String action : List.of("INSERT", "UPDATE", "DELETE")) execute(db,
                    "CREATE TRIGGER block_shift_snapshot_" + action.toLowerCase(Locale.ROOT) + " BEFORE " + action
                            + " ON chi_tiet_ca_ban_hang FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='opening snapshot must not be rewritten'");
            execute(db, "CREATE TRIGGER fail_shift_membership BEFORE INSERT ON hoa_don_ca FOR EACH ROW "
                    + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='test membership failure'");
            reject(() -> service.checkoutInShift(cashier, "K1", PaymentMethod.CASH, 50000, true, 20),
                    "membership failure rejects the complete checkout");
            execute(db, "DROP TRIGGER fail_shift_membership");
            check(number(db, "SELECT so_luong FROM san_pham WHERE ma_san_pham='P1'") == 10
                    && number(db, "SELECT diem_thuong FROM khach_hang WHERE ma_khach_hang='K1'") == 500,
                    "membership failure rolls back stock and member points");
            check(number(db, "SELECT COUNT(*) FROM hoa_don") == 1 && number(db, "SELECT COUNT(*) FROM hoa_don_ca") == 0
                    && number(db, "SELECT COUNT(*) FROM hoa_don_tam") == 1, "failed checkout restores invoice, membership and draft");
            check(number(db, "SELECT revision FROM app_metadata WHERE id=1") == revision
                    && number(db, "SELECT sequence_value FROM app_metadata WHERE id=1") == sequence
                    && service.activeShift(cashier).invoiceIds().isEmpty(), "SQL and in-memory shift/revision/ID sequence remain unchanged");
            Invoice cash = service.checkoutInShift(cashier, "K1", PaymentMethod.CASH, 50000, true, 20);
            check(cash.total() == 38000 && cash.change() == 12000 && cash.lines().get(0).giftQuantity() == 1,
                    "shift checkout retains gifts, discounts and returned cash");
            check(number(db, "SELECT COUNT(*) FROM hoa_don_ca") == 1
                    && number(db, "SELECT ton_cuoi_ca FROM chi_tiet_ca_ban_hang WHERE ma_san_pham='P1'") == 10,
                    "checkout appends invoice membership without rewriting opening stock snapshots");
            service.addToDraft(cashier, "P1", 1);
            service.checkoutInShift(cashier, "", PaymentMethod.TRANSFER, 20000, true);
            service.addToDraft(cashier, "P1", 1);
            service.checkoutInShift(cashier, "", PaymentMethod.TRANSFER, 20000, true);
            ShiftSummary summary = service.summaryShift(cashier, shiftId);
            check(summary.invoiceCount() == 3 && summary.soldQuantity() == 4 && summary.giftQuantity() == 1
                    && summary.totalRevenue() == 78000, "shift totals separate paid and gifted units and conserve net revenue");
            check(summary.cashSales() == 38000 && summary.transferSales() == 40000 && summary.cardSales() == 0
                    && summary.expectedCash() == 88000, "drawer adds only net CASH receipts to opening cash");
            for (String action : List.of("INSERT", "UPDATE", "DELETE")) execute(db, "DROP TRIGGER block_shift_snapshot_" + action.toLowerCase(Locale.ROOT));
            revision = number(db, "SELECT revision FROM app_metadata WHERE id=1");
            execute(db, "CREATE TRIGGER fail_shift_close BEFORE UPDATE ON chi_tiet_ca_ban_hang FOR EACH ROW "
                    + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='test closing snapshot failure'");
            reject(() -> service.closeShift(cashier, shiftId, 87000, "Thiếu 1.000đ", true), "failed snapshot write rolls back shift close");
            execute(db, "DROP TRIGGER fail_shift_close");
            check(number(db, "SELECT COUNT(*) FROM ca_ban_hang WHERE thoi_gian_dong IS NULL AND tien_dem_thuc_te IS NULL") == 1
                    && number(db, "SELECT revision FROM app_metadata WHERE id=1") == revision
                    && !service.activeShift(cashier).closed(), "failed close preserves open state and NULL actual cash in DB and memory");
            closed = service.closeShift(cashier, shiftId, 87000, "Thiếu 1.000đ", true);
            check(closed.closed() && closed.actualCash() == 87000 && service.activeShift(cashier) == null,
                    "retry closes once and releases the register");
            ShiftLine sold = closed.lines().stream().filter(line -> line.productId().equals("P1")).findFirst().orElseThrow();
            check(sold.openingStock() == 10 && sold.remainingStock() == 5 && sold.soldQuantity() == 4
                    && sold.giftQuantity() == 1 && sold.revenue() == 78000, "closed stock snapshot records sales, gifts and remaining system stock");
            check(service.summaryShift(cashier, shiftId).cashDifference() == -1000, "actual cash shortage persists as a signed difference");
            rejectSql(db, "INSERT INTO hoa_don_ca (ma_ca,ma_hoa_don,thu_tu) VALUES ('" + shiftId + "','" + cash.id() + "',9)",
                    "invoice cannot be assigned to two memberships");
            SalesShift zero = service.openShift(cashier, 0);
            service.closeShift(cashier, zero.id(), 0, "", false);
            check(number(db, "SELECT COUNT(*) FROM ca_ban_hang WHERE tien_dem_thuc_te=0") == 1,
                    "counted zero remains distinct from uncounted NULL");
        }
        try (StoreService service = TestAccounts.open(new MySqlDataStore(config, directory)); Connection db = config.connect()) {
            Session cashier = service.login("cashier", TestAccounts.password());
            SalesShift reloaded = service.salesShift(cashier, shiftId);
            check(reloaded.invoiceIds().equals(closed.invoiceIds()) && reloaded.lines().equals(closed.lines())
                    && reloaded.actualCash().equals(closed.actualCash()) && reloaded.note().equals(closed.note()),
                    "reopen preserves invoice order, line snapshots and actual cash");
            check(service.summaryShift(cashier, shiftId).totalRevenue() == 78000
                    && service.summaryShift(cashier, shiftId).cashDifference() == -1000, "historical totals survive restart");
            execute(db, "UPDATE san_pham SET ten_san_pham='Tên mới',so_luong=99 WHERE ma_san_pham='P1'");
            check(service.salesShift(cashier, shiftId).lines().equals(closed.lines()), "closed shift history is independent from later product edits");
            check(tableCount(db) == 18 && number(db, "SELECT schema_version FROM app_metadata WHERE id=1") == 6,
                    "repeat open retains schema v6 without extra tables");
        }
        try (StoreService service = TestAccounts.open(new MySqlDataStore(config, directory))) {
            Session cashier = service.login("cashier", TestAccounts.password());
            Product edited = service.products(cashier).stream().filter(product -> product.id().equals("P1")).findFirst().orElseThrow();
            check(edited.stock() == 99 && edited.name().equals("Tên mới")
                    && service.salesShift(cashier, shiftId).lines().equals(closed.lines()),
                    "restart loads new product values while retaining the original closed stock snapshot");
        }
    }

    private static void resumeMigration(DatabaseConfig config, Path directory) throws Exception {
        prepareV4(config);
        String current = Files.readString(Path.of("src/dacn/data/schema.sql"), StandardCharsets.UTF_8);
        String header = current.substring(current.indexOf("CREATE TABLE IF NOT EXISTS `ca_ban_hang`"), current.indexOf("CREATE TABLE IF NOT EXISTS `hoa_don_ca`"));
        try (Connection db = config.connect()) { execute(db, header.strip().replaceFirst(";\\s*$", "")); }
        try (MySqlDataStore store = new MySqlDataStore(config, directory); Connection db = config.connect()) {
            check(store.load().salesShifts.isEmpty() && tableCount(db) == 18
                    && number(db, "SELECT schema_version FROM app_metadata WHERE id=1") == 6,
                    "partially installed shift schema resumes without resetting old data");
            check(number(db, "SELECT COUNT(*) FROM hoa_don") == 1 && number(db, "SELECT diem_thuong FROM khach_hang WHERE ma_khach_hang='K1'") == 500,
                    "resumed migration preserves invoice and points");
        }
    }

    private static void futureVersion(DatabaseConfig config, Path directory) throws Exception {
        prepareV4(config);
        try (Connection db = config.connect()) {
            execute(db, "UPDATE app_metadata SET schema_version=99 WHERE id=1");
            Map<String, List<List<String>>> before = oldRows(db);
            reject(() -> new MySqlDataStore(config, directory), "future schema refused before DDL");
            check(tableCount(db) == 15 && number(db, "SELECT schema_version FROM app_metadata WHERE id=1") == 99
                    && before.equals(oldRows(db)), "future refusal leaves every existing table and record untouched");
        }
    }

    private static void legacyFile() throws Exception {
        Path dir = Files.createTempDirectory(Path.of("build"), "shift-legacy-");
        Path source = dir.resolve("old-src/dacn/data/DataStore.java"); Files.createDirectories(source.getParent());
        String code = "package dacn.data; import java.io.*; import java.util.*; public final class DataStore { public static final class State implements Serializable {"
                + "private static final long serialVersionUID=1L; public final int version=1; public long sequence=123;"
                + "public final Map products=new LinkedHashMap(),customers=new LinkedHashMap(),suppliers=new LinkedHashMap(),users=new LinkedHashMap(),drafts=new LinkedHashMap(),invoices=new LinkedHashMap(),receipts=new LinkedHashMap(),checks=new LinkedHashMap(),promotions=new LinkedHashMap(),inventoryCycles=new LinkedHashMap(); }}";
        Files.writeString(source, code, StandardCharsets.UTF_8);
        Path classes = dir.resolve("old-classes"); Files.createDirectories(classes);
        if (ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", classes.toString(), source.toString()) != 0) throw new AssertionError("Legacy fixture compile failed");
        try (URLClassLoader loader = new URLClassLoader(new URL[]{classes.toUri().toURL()}, null);
                ObjectOutputStream output = new ObjectOutputStream(Files.newOutputStream(dir.resolve("minimart.dat")))) {
            output.writeObject(loader.loadClass("dacn.data.DataStore$State").getConstructor().newInstance());
        }
        try (DataStore store = new DataStore(dir)) {
            State state = store.load();
            check(state.salesShifts != null && state.salesShifts.isEmpty() && state.sequence == 123,
                    "UID1 file without shifts initializes an empty map and retains sequence");
            State copy = state.copy(); copy.salesShifts.put("C1", new SalesShift("C1", "U1", "Kho", LocalDateTime.of(2026, 1, 1, 8, 0), null, 0, null, "", List.of(), List.of()));
            check(state.salesShifts.isEmpty() && copy.salesShifts.size() == 1, "state copy isolates shift map");
            store.save(copy);
            check(store.load().salesShifts.equals(copy.salesShifts), "new shifts also round trip through explicit file storage");
        }
    }

    private static void prepareV4(DatabaseConfig config) throws Exception {
        try (Connection db = config.connect()) {
            for (String sql : V4_SCHEMA.replaceAll("(?m)^\\s*--.*$", "").split(";")) if (!sql.isBlank()) execute(db, sql.strip());
            execute(db, "INSERT INTO san_pham VALUES ('P1','Hàng bán','Nhóm A','Hộp',20000,10,TRUE),('P2','Hàng hết','Nhóm B','Gói',1000,0,FALSE)");
            execute(db, "INSERT INTO khach_hang VALUES ('K1','Khách cũ','0000090002','Hà Nội',500)");
            String salt = Base64.getEncoder().encodeToString(new byte[16]);
            PBEKeySpec key = new PBEKeySpec(TestAccounts.password(), Base64.getDecoder().decode(salt), 120000, 256);
            String hash;
            try { hash = Base64.getEncoder().encodeToString(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(key).getEncoded()); }
            finally { key.clearPassword(); }
            try (PreparedStatement st = db.prepareStatement("INSERT INTO nhan_vien VALUES ('U1','Thu ngân','cashier',?,?,'CASHIER',TRUE)")) {
                st.setString(1, salt); st.setString(2, hash); st.executeUpdate();
            }
            execute(db, "INSERT INTO hoa_don (ma_hoa_don,thoi_gian,ma_nhan_vien,ten_nhan_vien,ten_khach_hang,phuong_thuc,tien_khach_dua,tong_tien) VALUES ('H_OLD','2026-01-01 09:00:00','U1','Thu ngân','Khách lẻ','CASH',50000,40000)");
            execute(db, "INSERT INTO chi_tiet_hoa_don (ma_hoa_don,thu_tu,ma_san_pham,ten_san_pham,don_vi,don_gia,so_luong) VALUES ('H_OLD',0,'P1','Hàng cũ','Hộp',20000,2)");
            execute(db, "INSERT INTO khuyen_mai VALUES ('KM1','Mua 2 tặng 1','P1','BUY_X_GET_Y',2,1,0,'2026-01-01','9999-12-31',TRUE)");
            execute(db, "UPDATE app_metadata SET initialized=TRUE,revision=27,sequence_value=4321 WHERE id=1");
        }
    }

    private static Map<String, List<List<String>>> oldRows(Connection db) throws Exception {
        Map<String, List<List<String>>> result = new TreeMap<>();
        try (Statement st = db.createStatement(); ResultSet tables = st.executeQuery("SHOW TABLES")) {
            List<String> names = new ArrayList<>(); while (tables.next()) names.add(tables.getString(1));
            for (String table : names) {
                if (List.of("ca_ban_hang", "hoa_don_ca", "chi_tiet_ca_ban_hang").contains(table)) continue;
                List<List<String>> values = new ArrayList<>();
                try (Statement read = db.createStatement(); ResultSet rows = read.executeQuery("SELECT * FROM `" + table + "`")) {
                    while (rows.next()) {
                        List<String> row = new ArrayList<>();
                        for (int i = 1; i <= rows.getMetaData().getColumnCount(); i++) {
                            if (table.equals("app_metadata") && rows.getMetaData().getColumnName(i).equals("schema_version")) continue;
                            row.add(rows.getString(i));
                        }
                        values.add(row);
                    }
                }
                values.sort(Comparator.comparing(Object::toString)); result.put(table, values);
            }
        }
        return result;
    }
    private static void requireOwned(DatabaseConfig config, String name) {
        if (!name.startsWith(PREFIX) || !name.matches(PREFIX + "[a-z0-9_]+") || !config.database().equals(name)) throw new IllegalStateException("Unexpected shift test database");
    }
    private static long tableCount(Connection db) throws SQLException { return number(db, "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_TYPE='BASE TABLE'"); }
    private static long number(Connection db, String sql) throws SQLException { try (Statement st = db.createStatement(); ResultSet rows = st.executeQuery(sql)) { if (!rows.next()) throw new SQLException("Missing test result"); return rows.getLong(1); } }
    private static void execute(Connection db, String sql) throws SQLException { try (Statement st = db.createStatement()) { st.executeUpdate(sql); } }
    private static void check(boolean value, String description) { checks++; if (!value) throw new AssertionError(description); }
    private static void reject(Throwing action, String description) throws Exception { try { action.run(); } catch (IOException | IllegalArgumentException | IllegalStateException expected) { checks++; return; } throw new AssertionError(description); }
    private static void rejectSql(Connection db, String sql, String description) throws Exception { try { execute(db, sql); } catch (SQLException expected) { checks++; return; } throw new AssertionError(description); }
    @FunctionalInterface private interface Throwing { void run() throws Exception; }
    @FunctionalInterface private interface DatabaseTest { void run(DatabaseConfig config, Path directory) throws Exception; }

    // Frozen schema v4 baseline, independent of future production schema changes.
    private static final String V4_SCHEMA = """
-- MiniMart schema v4: monthly inventory cycles and counted stock snapshots.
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

CREATE TABLE IF NOT EXISTS `khuyen_mai` (
  `ma_khuyen_mai` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_khuyen_mai` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ma_san_pham` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `loai_khuyen_mai` enum('BUY_X_GET_Y','AMOUNT_OFF','PERCENT_OFF') COLLATE utf8mb4_unicode_ci NOT NULL,
  `so_luong_mua` int NOT NULL DEFAULT '1',
  `so_luong_tang` int NOT NULL DEFAULT '0',
  `gia_tri` bigint NOT NULL DEFAULT '0',
  `ngay_bat_dau` date NOT NULL,
  `ngay_ket_thuc` date NOT NULL,
  `hoat_dong` tinyint(1) NOT NULL DEFAULT '1',
  PRIMARY KEY (`ma_khuyen_mai`),
  KEY `idx_km_san_pham_ngay` (`ma_san_pham`,`ngay_bat_dau`,`ngay_ket_thuc`),
  CONSTRAINT `fk_km_sp` FOREIGN KEY (`ma_san_pham`) REFERENCES `san_pham` (`ma_san_pham`),
  CONSTRAINT `ck_km_gia_tri` CHECK ((`so_luong_mua` between 1 and 1000000) and (
    (`loai_khuyen_mai` = 'BUY_X_GET_Y' and `so_luong_tang` between 1 and 1000000 and `gia_tri` = 0) or
    (`loai_khuyen_mai` = 'AMOUNT_OFF' and `so_luong_tang` = 0 and `gia_tri` between 1 and 9000000000000000) or
    (`loai_khuyen_mai` = 'PERCENT_OFF' and `so_luong_tang` = 0 and `gia_tri` between 1 and 100))),
  CONSTRAINT `ck_km_ngay` CHECK ((`ngay_bat_dau` <= `ngay_ket_thuc`))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `khach_hang` (
  `ma_khach_hang` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ho_ten` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `dien_thoai` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `dia_chi` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `diem_thuong` bigint NOT NULL DEFAULT '0',
  PRIMARY KEY (`ma_khach_hang`),
  UNIQUE KEY `dien_thoai` (`dien_thoai`),
  CONSTRAINT `ck_kh_diem` CHECK ((`diem_thuong` >= 0))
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
  `giam_gia` bigint NOT NULL DEFAULT '0',
  `diem_da_dung` bigint NOT NULL DEFAULT '0',
  `diem_tich_luy` bigint NOT NULL DEFAULT '0',
  `diem_sau_giao_dich` bigint NOT NULL DEFAULT '0',
  `giam_khuyen_mai` bigint NOT NULL DEFAULT '0',
  PRIMARY KEY (`ma_hoa_don`),
  KEY `fk_hd_kh` (`ma_khach_hang`),
  KEY `idx_hd_thoi_gian` (`thoi_gian`),
  KEY `idx_hd_nv_ngay` (`ma_nhan_vien`,`thoi_gian`),
  CONSTRAINT `fk_hd_kh` FOREIGN KEY (`ma_khach_hang`) REFERENCES `khach_hang` (`ma_khach_hang`),
  CONSTRAINT `fk_hd_nv` FOREIGN KEY (`ma_nhan_vien`) REFERENCES `nhan_vien` (`ma_nhan_vien`),
  CONSTRAINT `ck_hd_tien` CHECK (((`tong_tien` >= 0) and (`tien_khach_dua` >= `tong_tien`))),
  CONSTRAINT `ck_hd_uu_dai` CHECK (((`giam_gia` >= 0) and (`diem_da_dung` >= 0) and (`diem_tich_luy` >= 0) and (`diem_sau_giao_dich` >= 0))),
  CONSTRAINT `ck_hd_km` CHECK ((`giam_khuyen_mai` >= 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `chi_tiet_hoa_don` (
  `ma_hoa_don` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thu_tu` int NOT NULL,
  `ma_san_pham` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_san_pham` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `don_vi` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `don_gia` bigint NOT NULL,
  `so_luong` int NOT NULL,
  `so_luong_tang` int NOT NULL DEFAULT '0',
  `giam_khuyen_mai` bigint NOT NULL DEFAULT '0',
  `ten_khuyen_mai` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  PRIMARY KEY (`ma_hoa_don`,`thu_tu`),
  UNIQUE KEY `uq_cthd_sp` (`ma_hoa_don`,`ma_san_pham`),
  KEY `fk_cthd_sp` (`ma_san_pham`),
  CONSTRAINT `fk_cthd_hd` FOREIGN KEY (`ma_hoa_don`) REFERENCES `hoa_don` (`ma_hoa_don`) ON DELETE CASCADE,
  CONSTRAINT `fk_cthd_sp` FOREIGN KEY (`ma_san_pham`) REFERENCES `san_pham` (`ma_san_pham`),
  CONSTRAINT `ck_cthd_gia` CHECK ((`don_gia` >= 0)),
  CONSTRAINT `ck_cthd_sl` CHECK ((`so_luong` > 0)),
  CONSTRAINT `ck_cthd_km` CHECK ((`so_luong_tang` between 0 and 1000000) and (`giam_khuyen_mai` between 0 and (`don_gia` * (`so_luong` + `so_luong_tang`))))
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
  `so_luong_tang` int NOT NULL DEFAULT '0',
  `giam_khuyen_mai` bigint NOT NULL DEFAULT '0',
  `ten_khuyen_mai` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  PRIMARY KEY (`ma_nhan_vien`,`thu_tu`),
  UNIQUE KEY `uq_cthdt_sp` (`ma_nhan_vien`,`ma_san_pham`),
  KEY `fk_cthdt_sp` (`ma_san_pham`),
  CONSTRAINT `fk_cthdt_sp` FOREIGN KEY (`ma_san_pham`) REFERENCES `san_pham` (`ma_san_pham`),
  CONSTRAINT `fk_cthdt_tam` FOREIGN KEY (`ma_nhan_vien`) REFERENCES `hoa_don_tam` (`ma_nhan_vien`) ON DELETE CASCADE,
  CONSTRAINT `ck_cthdt_gia` CHECK ((`don_gia` >= 0)),
  CONSTRAINT `ck_cthdt_sl` CHECK ((`so_luong` > 0)),
  CONSTRAINT `ck_cthdt_km` CHECK ((`so_luong_tang` between 0 and 1000000) and (`giam_khuyen_mai` between 0 and (`don_gia` * (`so_luong` + `so_luong_tang`))))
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

CREATE TABLE IF NOT EXISTS `dot_kiem_ke` (
  `ma_dot_kiem_ke` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ky_kiem_ke` char(7) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thoi_gian_bat_dau` datetime(6) NOT NULL,
  `thoi_gian_hoan_tat` datetime(6) DEFAULT NULL,
  `nguoi_bat_dau` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `nguoi_hoan_tat` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  PRIMARY KEY (`ma_dot_kiem_ke`),
  UNIQUE KEY `uq_dkk_ky` (`ky_kiem_ke`),
  KEY `idx_dkk_bat_dau` (`thoi_gian_bat_dau`),
  CONSTRAINT `ck_dkk_thoi_gian` CHECK (`thoi_gian_hoan_tat` IS NULL OR `thoi_gian_hoan_tat` >= `thoi_gian_bat_dau`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `chi_tiet_dot_kiem_ke` (
  `ma_dot_kiem_ke` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ma_san_pham` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thu_tu` int NOT NULL,
  `ten_san_pham` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `nhom_hang` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `don_vi` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `gia_ban` bigint NOT NULL,
  `so_luong_he_thong` int NOT NULL,
  `so_luong_thuc_te` int DEFAULT NULL,
  `nguoi_kiem_ke` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `thoi_gian_kiem_ke` datetime(6) DEFAULT NULL,
  `ghi_chu` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  PRIMARY KEY (`ma_dot_kiem_ke`,`ma_san_pham`),
  UNIQUE KEY `uq_ctdkk_thu_tu` (`ma_dot_kiem_ke`,`thu_tu`),
  KEY `fk_ctdkk_sp` (`ma_san_pham`),
  CONSTRAINT `fk_ctdkk_dkk` FOREIGN KEY (`ma_dot_kiem_ke`) REFERENCES `dot_kiem_ke` (`ma_dot_kiem_ke`),
  CONSTRAINT `fk_ctdkk_sp` FOREIGN KEY (`ma_san_pham`) REFERENCES `san_pham` (`ma_san_pham`),
  CONSTRAINT `ck_ctdkk_gia` CHECK (`gia_ban` BETWEEN 0 AND 1000000000),
  CONSTRAINT `ck_ctdkk_truoc` CHECK (`so_luong_he_thong` BETWEEN 0 AND 1000000),
  CONSTRAINT `ck_ctdkk_thuc_te` CHECK (`so_luong_thuc_te` IS NULL OR `so_luong_thuc_te` BETWEEN 0 AND 1000000),
  CONSTRAINT `ck_ctdkk_thu_tu` CHECK (`thu_tu` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO app_metadata (id, schema_version) VALUES (1, 4);
            """;
}
