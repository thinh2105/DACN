package dacn;

import dacn.data.DataStore;
import dacn.data.DataStore.State;
import dacn.data.DatabaseConfig;
import dacn.data.MySqlDataStore;
import dacn.model.Models.*;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import javax.tools.ToolProvider;

/** Migration and snapshot checks use only uniquely named databases owned by this test. */
public final class PromotionMySqlTest {
    private static final String PREFIX = "minimart_promotion_test_";
    private static int checks;
    private PromotionMySqlTest() { }

    public static void main(String[] args) throws Exception {
        legacyFileCompatibility();
        DatabaseConfig original = DatabaseConfig.load(Path.of(args.length == 0 ? "config/database.properties" : args[0]));
        String run = PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        owned(original, run + "_v2", PromotionMySqlTest::migrationAndSnapshots);
        owned(original, run + "_partial", PromotionMySqlTest::partialMigration);
        owned(original, run + "_future", PromotionMySqlTest::futureVersion);
        System.out.println("PASS: " + checks + " promotion storage checks (legacy files, v2-to-v3 migration, gift/discount snapshots, transaction rollback and restart).");
    }

    private static void owned(DatabaseConfig original, String name, DatabaseTest operation) throws Exception {
        DatabaseConfig config = original.forDatabase(name);
        requireOwned(config, name);
        Path directory = Files.createTempDirectory(Path.of("build"), "promotion-mysql-");
        try { operation.run(config, directory); }
        finally {
            requireOwned(config, name);
            try (Connection db = config.connect()) { execute(db, "DROP DATABASE `" + name + "`"); }
        }
    }

    private static void migrationAndSnapshots(DatabaseConfig config, Path directory) throws Exception {
        prepareV2(config);
        SaleLine gift = new SaleLine("P1", "Sản phẩm cũ", "Hộp", 20000, 2, 1, 20000, "Mua hai tặng một");
        State committed;
        try (MySqlDataStore store = new MySqlDataStore(config, directory); Connection db = config.connect()) {
            State state = store.load();
            check(number(db, "SELECT schema_version FROM app_metadata WHERE id=1") == 6 && tableCount(db) == 18,
                    "v2 upgrades to v6 and adds promotion, inventory and shift tables");
            check(state.sequence == 4321 && number(db, "SELECT revision FROM app_metadata WHERE id=1") == 27
                    && state.customers.get("K1").points() == 500, "migration preserves sequence, revision and member points");
            Invoice historical = state.invoices.get("H_OLD");
            check(historical.total() == 40000 && historical.promotionDiscount() == 0 && historical.lines().get(0).giftQuantity() == 0
                    && historical.lines().get(0).promotionName().isEmpty(), "historical invoice receives only zero promotion defaults");
            check(state.drafts.get("U1").lines().get(0).giftQuantity() == 0 && state.promotions.isEmpty(),
                    "existing draft and empty promotion catalogue survive migration");
            for (PromotionType type : PromotionType.values()) {
                Promotion promotion = new Promotion(type.name(), "Ưu đãi " + type.name(), "P1", type,
                        2, type == PromotionType.BUY_X_GET_Y ? 1 : 0, type == PromotionType.PERCENT_OFF ? 10 : type == PromotionType.AMOUNT_OFF ? 1000 : 0,
                        LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), true);
                state.promotions.put(promotion.id(), promotion);
            }
            state.drafts.put("U1", new Draft("U1", "K1", List.of(gift)));
            store.save(state);
            State reloaded = store.load();
            check(reloaded.promotions.equals(state.promotions), "all promotion types, dates, quantities and UTF-8 names reload");
            check(reloaded.drafts.get("U1").lines().equals(List.of(gift)), "draft preserves price, paid quantity, gift and discount snapshot");
            check(number(db, "SELECT so_luong_tang FROM chi_tiet_hoa_don_tam WHERE ma_nhan_vien='U1'") == 1
                    && number(db, "SELECT giam_khuyen_mai FROM chi_tiet_hoa_don_tam WHERE ma_nhan_vien='U1'") == 20000,
                    "draft promotion snapshots are persisted in SQL");
            sqlReject(db, "UPDATE chi_tiet_hoa_don_tam SET giam_khuyen_mai=-1 WHERE ma_nhan_vien='U1'", "negative draft promotion discount constraint");
            long revision = number(db, "SELECT revision FROM app_metadata WHERE id=1");
            State paid = reloaded.copy();
            paid.products.put("P1", reloaded.products.get("P1").withStock(7));
            paid.customers.put("K1", reloaded.customers.get("K1").withPoints(493));
            Promotion original = paid.promotions.get(PromotionType.BUY_X_GET_Y.name());
            paid.promotions.put(original.id(), new Promotion(original.id(), "Đã đổi tên sau giao dịch", original.productId(), original.type(),
                    original.buyQuantity(), original.giftQuantity(), original.value(), original.startsOn(), original.endsOn(), false));
            paid.invoices.put("H_GIFT", new Invoice("H_GIFT", LocalDateTime.of(2026, 1, 2, 9, 0), "U1", "Thu ngân", "K1", "Khách cũ",
                    List.of(gift), PaymentMethod.CASH, 50000, 1000, 10, 3, 493));
            paid.drafts.clear();
            paid.sequence++;
            execute(db, "CREATE TRIGGER promotion_test_fail BEFORE UPDATE ON app_metadata FOR EACH ROW "
                    + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Promotion rollback fixture'");
            try { reject(() -> store.save(paid), "late SQL failure rejects promotion transaction"); }
            finally { execute(db, "DROP TRIGGER promotion_test_fail"); }
            check(number(db, "SELECT so_luong FROM san_pham WHERE ma_san_pham='P1'") == 10
                    && number(db, "SELECT diem_thuong FROM khach_hang WHERE ma_khach_hang='K1'") == 500,
                    "rollback restores delivered stock and points");
            check(number(db, "SELECT hoat_dong FROM khuyen_mai WHERE ma_khuyen_mai='BUY_X_GET_Y'") == 1
                    && number(db, "SELECT COUNT(*) FROM hoa_don") == 1
                    && number(db, "SELECT so_luong_tang FROM chi_tiet_hoa_don_tam WHERE ma_nhan_vien='U1'") == 1,
                    "rollback restores promotion update, invoice insertion and deleted gift draft");
            check(number(db, "SELECT revision FROM app_metadata WHERE id=1") == revision
                    && number(db, "SELECT sequence_value FROM app_metadata WHERE id=1") == 4321,
                    "rollback preserves revision and invoice sequence");
            store.save(paid);
            committed = store.load();
            Invoice invoice = committed.invoices.get("H_GIFT");
            check(invoice.subtotal() == 60000 && invoice.promotionDiscount() == 20000 && invoice.discount() == 1000
                    && invoice.total() == 39000 && invoice.change() == 11000, "invoice net total subtracts promotion and points separately");
            check(invoice.lines().equals(List.of(gift)) && committed.products.get("P1").stock() == 7,
                    "invoice snapshots paid and free units while stock reflects all three delivered units");
            check(number(db, "SELECT giam_khuyen_mai FROM hoa_don WHERE ma_hoa_don='H_GIFT'") == 20000
                    && number(db, "SELECT giam_gia FROM hoa_don WHERE ma_hoa_don='H_GIFT'") == 1000,
                    "SQL header separates promotion discount from point discount");
            check(number(db, "SELECT so_luong_tang FROM chi_tiet_hoa_don WHERE ma_hoa_don='H_GIFT'") == 1
                    && number(db, "SELECT giam_khuyen_mai FROM chi_tiet_hoa_don WHERE ma_hoa_don='H_GIFT'") == 20000,
                    "SQL invoice detail retains gift and promotion discount");
            check(number(db, "SELECT COUNT(*) FROM hoa_don_tam") == 0
                    && number(db, "SELECT revision FROM app_metadata WHERE id=1") == revision + 1,
                    "successful retry clears draft and advances exactly one revision");
            sqlReject(db, "UPDATE chi_tiet_hoa_don SET so_luong_tang=-1 WHERE ma_hoa_don='H_GIFT'", "negative gift constraint");
            sqlReject(db, "UPDATE chi_tiet_hoa_don SET giam_khuyen_mai=-1 WHERE ma_hoa_don='H_GIFT'", "negative promotion discount constraint");
            sqlReject(db, "UPDATE chi_tiet_hoa_don SET so_luong_tang=1000001 WHERE ma_hoa_don='H_GIFT'", "gift stock limit constraint");
            sqlReject(db, "UPDATE chi_tiet_hoa_don SET giam_khuyen_mai=60001 WHERE ma_hoa_don='H_GIFT'", "promotion discount cannot exceed gross line value");
            sqlReject(db, "UPDATE khuyen_mai SET so_luong_mua=0 WHERE ma_khuyen_mai='BUY_X_GET_Y'", "promotion buy quantity cannot be zero");
            sqlReject(db, "UPDATE khuyen_mai SET gia_tri=101 WHERE ma_khuyen_mai='PERCENT_OFF'", "percentage promotion cannot exceed one hundred");
            sqlReject(db, "UPDATE khuyen_mai SET ma_san_pham='MISSING' WHERE ma_khuyen_mai='BUY_X_GET_Y'", "promotion product foreign key");
            execute(db, "UPDATE hoa_don SET giam_khuyen_mai=1 WHERE ma_hoa_don='H_GIFT'");
            try { reject(store::load, "header promotion discount must match immutable line snapshots"); }
            finally { execute(db, "UPDATE hoa_don SET giam_khuyen_mai=20000 WHERE ma_hoa_don='H_GIFT'"); }
            committed = store.load();
            Product old = committed.products.get("P1");
            committed.products.put("P1", new Product(old.id(), "Tên hàng đã đổi", old.category(), old.unit(), 30000, old.stock(), old.active()));
            store.save(committed);
        }
        try (MySqlDataStore store = new MySqlDataStore(config, directory); Connection db = config.connect()) {
            State reopened = store.load();
            check(reopened.promotions.equals(committed.promotions), "promotion changes survive reopening");
            check(reopened.invoices.get("H_GIFT").lines().equals(List.of(gift))
                    && reopened.invoices.get("H_GIFT").total() == 39000, "historical invoice ignores later product and promotion edits");
            check(reopened.customers.get("K1").points() == 493 && reopened.products.get("P1").stock() == 7
                    && reopened.drafts.isEmpty() && tableCount(db) == 18, "reopening preserves committed business state without extra tables");
            check(reopened.invoices.get("H_OLD").total() == 40000, "old invoice remains unchanged after new promotion transactions");
        }
    }

    private static void partialMigration(DatabaseConfig config, Path directory) throws Exception {
        prepareV2(config);
        try (Connection db = config.connect()) {
            execute(db, "ALTER TABLE chi_tiet_hoa_don ADD COLUMN so_luong_tang INT NOT NULL DEFAULT 0");
            execute(db, "ALTER TABLE hoa_don ADD COLUMN giam_khuyen_mai BIGINT NOT NULL DEFAULT 0");
        }
        try (MySqlDataStore store = new MySqlDataStore(config, directory); Connection db = config.connect()) {
            State loaded = store.load();
            check(number(db, "SELECT schema_version FROM app_metadata WHERE id=1") == 6 && tableCount(db) == 18,
                    "partial v2 migration resumes without duplicate columns");
            check(loaded.invoices.get("H_OLD").total() == 40000 && loaded.customers.get("K1").points() == 500,
                    "resumed migration preserves invoice totals and points");
            sqlReject(db, "UPDATE chi_tiet_hoa_don_tam SET so_luong_tang=-1 WHERE ma_nhan_vien='U1'", "migrated draft gift constraint");
        }
    }

    private static void futureVersion(DatabaseConfig config, Path directory) throws Exception {
        prepareV2(config);
        try (Connection db = config.connect()) {
            execute(db, "UPDATE app_metadata SET schema_version=99 WHERE id=1");
            execute(db, "DROP TABLE kiem_ke");
        }
        reject(() -> { try (MySqlDataStore ignored = new MySqlDataStore(config, directory)) { } }, "future schema refuses before DDL");
        try (Connection db = config.connect()) {
            check(tableCount(db) == 11 && number(db, "SELECT schema_version FROM app_metadata WHERE id=1") == 99,
                    "future schema does not recreate tables or change its version");
            check(number(db, "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND COLUMN_NAME='giam_khuyen_mai'") == 0,
                    "future schema receives no promotion columns");
            check(number(db, "SELECT diem_thuong FROM khach_hang WHERE ma_khach_hang='K1'") == 500
                    && number(db, "SELECT revision FROM app_metadata WHERE id=1") == 27, "future schema data and metadata remain untouched");
        }
    }

    private static void prepareV2(DatabaseConfig config) throws Exception {
        try (Connection db = config.connect()) {
            for (String sql : VERSION_TWO_SCHEMA.replaceAll("(?m)^\\s*--.*$", "").split(";")) if (!sql.isBlank()) execute(db, sql.strip());
            execute(db, "INSERT INTO san_pham VALUES ('P1','Sản phẩm cũ','Test','Hộp',20000,10,1)");
            execute(db, "INSERT INTO khach_hang VALUES ('K1','Khách cũ','0000090002','Hà Nội',500)");
            execute(db, "INSERT INTO nhan_vien VALUES ('U1','Thu ngân','cashier','salt','hash','CASHIER',1)");
            execute(db, "INSERT INTO hoa_don VALUES ('H_OLD','2026-01-01 09:00:00','U1','Thu ngân','K1','Khách cũ','CASH',50000,40000,0,0,0,0)");
            execute(db, "INSERT INTO chi_tiet_hoa_don VALUES ('H_OLD',0,'P1','Sản phẩm cũ','Hộp',20000,2)");
            execute(db, "INSERT INTO hoa_don_tam VALUES ('U1','K1')");
            execute(db, "INSERT INTO chi_tiet_hoa_don_tam VALUES ('U1',0,'P1','Sản phẩm cũ','Hộp',20000,2)");
            execute(db, "UPDATE app_metadata SET initialized=1,revision=27,sequence_value=4321 WHERE id=1");
        }
    }

    private static void legacyFileCompatibility() throws Exception {
        Path directory = Files.createTempDirectory(Path.of("build"), "promotion-legacy-file-");
        Path source = directory.resolve("old-source/dacn/data/DataStore.java");
        Path modelSource = directory.resolve("old-source/dacn/model/Models.java");
        Path classes = directory.resolve("old-classes");
        Files.createDirectories(source.getParent());
        Files.createDirectories(modelSource.getParent());
        Files.createDirectories(classes);
        Files.writeString(source, LEGACY_STATE_SOURCE, StandardCharsets.UTF_8);
        Files.writeString(modelSource, LEGACY_MODELS_SOURCE, StandardCharsets.UTF_8);
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) throw new IllegalStateException("A JDK is required to create the real legacy serialization fixture.");
        int result = compiler.run(null, null, null, "-encoding", "UTF-8", "--release", "21", "-d", classes.toString(), source.toString(), modelSource.toString());
        if (result != 0) throw new IllegalStateException("Could not compile legacy serialization fixture.");
        try (URLClassLoader loader = new URLClassLoader(new URL[]{classes.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
                ObjectOutputStream output = new ObjectOutputStream(Files.newOutputStream(directory.resolve("minimart.dat")))) {
            Object legacy = loader.loadClass("dacn.data.DataStore$State").getConstructor().newInstance();
            output.writeObject(legacy);
        }
        Promotion promotion = new Promotion("LEGACY_KM", "Ưu đãi mới", "OLD", PromotionType.BUY_X_GET_Y, 2, 1, 0,
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), true);
        try (DataStore file = new DataStore(directory)) {
            State state = file.load();
            check(state.sequence == 4321 && state.promotions != null && state.promotions.isEmpty(),
                    "real UID1 stream without promotion field initializes an empty map");
            Invoice oldInvoice = state.invoices.get("OLD_HD");
            check(oldInvoice.total() == 39000 && oldInvoice.promotionDiscount() == 0
                    && oldInvoice.lines().get(0).giftQuantity() == 0 && oldInvoice.lines().get(0).promotionName().isEmpty(),
                    "legacy five-field serialized SaleLine retains paid price and gets zero/empty promotion fields");
            check(state.customers.get("MEMBER").points() == 7 && state.drafts.get("U1").total() == 40000,
                    "legacy file preserves points and pending draft");
            state.promotions.put(promotion.id(), promotion);
            State copy = state.copy();
            copy.promotions.clear();
            check(state.promotions.size() == 1, "copied promotion map is independent of the original");
            file.save(state);
        }
        try (DataStore file = new DataStore(directory)) {
            check(file.load().promotions.get(promotion.id()).equals(promotion), "new promotion with LocalDate survives file save and reload");
        }
    }

    private static void requireOwned(DatabaseConfig config, String name) {
        if (!name.startsWith(PREFIX) || !name.matches("[a-z0-9_]{1,64}") || !name.equals(config.database())) {
            throw new IllegalStateException("Refusing to access a database outside this promotion test.");
        }
    }
    private static long tableCount(Connection db) throws SQLException { return number(db, "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_TYPE='BASE TABLE'"); }
    private static long number(Connection db, String sql) throws SQLException {
        try (Statement statement = db.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            if (!result.next()) throw new SQLException("Expected a scalar test result.");
            return result.getLong(1);
        }
    }
    private static void execute(Connection db, String sql) throws SQLException { try (Statement statement = db.createStatement()) { statement.executeUpdate(sql); } }
    private static void check(boolean condition, String description) { if (!condition) throw new AssertionError(description); checks++; }
    private static void reject(Operation operation, String description) throws Exception {
        try { operation.run(); } catch (IOException expected) { checks++; return; }
        throw new AssertionError("Expected rejection: " + description);
    }
    private static void sqlReject(Connection db, String sql, String description) throws SQLException {
        try { execute(db, sql); } catch (SQLException expected) { checks++; return; }
        throw new AssertionError("Expected SQL rejection: " + description);
    }
    @FunctionalInterface private interface Operation { void run() throws Exception; }
    @FunctionalInterface private interface DatabaseTest { void run(DatabaseConfig config, Path directory) throws Exception; }

    private static final String LEGACY_STATE_SOURCE = """
            package dacn.data;
            import java.io.Serializable;
            import java.util.*;
            import java.time.LocalDateTime;
            import dacn.model.Models;
            public final class DataStore {
                public static final class State implements Serializable {
                    private static final long serialVersionUID=1L;
                    public final int version=1;
                    public long sequence=4321;
                    public final Map<String,Object> products=new LinkedHashMap<>(), customers=new LinkedHashMap<>(), suppliers=new LinkedHashMap<>(),
                            users=new LinkedHashMap<>(), drafts=new LinkedHashMap<>(), invoices=new LinkedHashMap<>(), receipts=new LinkedHashMap<>(), checks=new LinkedHashMap<>();
                    public State() {
                        products.put("OLD",new Models.Product("OLD","Hàng cũ","Test","Hộp",20000,10,true));
                        customers.put("MEMBER",new Models.Customer("MEMBER","Thành viên cũ","0000090002","",7));
                        var line=new Models.SaleLine("OLD","Hàng cũ","Hộp",20000,2);
                        invoices.put("OLD_HD",new Models.Invoice("OLD_HD",LocalDateTime.of(2026,1,1,9,0),"U1","Thu ngân","MEMBER","Thành viên cũ",List.of(line),Models.PaymentMethod.CASH,50000,1000,10,3,7));
                        drafts.put("U1",new Models.Draft("U1","MEMBER",List.of(line)));
                    }
                }
            }
            """;
    private static final String LEGACY_MODELS_SOURCE = """
            package dacn.model;
            import java.io.Serializable;
            import java.time.LocalDateTime;
            import java.util.List;
            public final class Models {
                public enum PaymentMethod { CASH,TRANSFER,CARD }
                public record Product(String id,String name,String category,String unit,long price,int stock,boolean active) implements Serializable {}
                public record Customer(String id,String name,String phone,String address,long points) implements Serializable {}
                public record SaleLine(String productId,String productName,String unit,long price,int quantity) implements Serializable {}
                public record Draft(String employeeId,String customerId,List<SaleLine> lines) implements Serializable {}
                public record Invoice(String id,LocalDateTime createdAt,String employeeId,String employeeName,String customerId,String customerName,List<SaleLine> lines,PaymentMethod paymentMethod,long received,long discount,long pointsUsed,long pointsEarned,long pointsBalanceAfter) implements Serializable {}
            }
            """;
    // Immutable v2 baseline; do not derive this fixture from the current v3 resource.
    private static final String VERSION_TWO_SCHEMA = """
-- MiniMart schema v2: loyalty points and invoice reward snapshots.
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
  PRIMARY KEY (`ma_hoa_don`),
  KEY `fk_hd_kh` (`ma_khach_hang`),
  KEY `idx_hd_thoi_gian` (`thoi_gian`),
  KEY `idx_hd_nv_ngay` (`ma_nhan_vien`,`thoi_gian`),
  CONSTRAINT `fk_hd_kh` FOREIGN KEY (`ma_khach_hang`) REFERENCES `khach_hang` (`ma_khach_hang`),
  CONSTRAINT `fk_hd_nv` FOREIGN KEY (`ma_nhan_vien`) REFERENCES `nhan_vien` (`ma_nhan_vien`),
  CONSTRAINT `ck_hd_tien` CHECK (((`tong_tien` >= 0) and (`tien_khach_dua` >= `tong_tien`))),
  CONSTRAINT `ck_hd_uu_dai` CHECK (((`giam_gia` >= 0) and (`diem_da_dung` >= 0) and (`diem_tich_luy` >= 0) and (`diem_sau_giao_dich` >= 0)))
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

INSERT IGNORE INTO app_metadata (id, schema_version) VALUES (1, 2);
""";
}
