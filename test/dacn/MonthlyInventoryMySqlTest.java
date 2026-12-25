package dacn;

import dacn.data.DataStore;
import dacn.data.DataStore.State;
import dacn.data.DatabaseConfig;
import dacn.data.MySqlDataStore;
import dacn.model.Models.*;
import dacn.service.StoreService;
import dacn.service.StoreService.InventoryCountInput;
import java.io.*;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import javax.tools.ToolProvider;

/** Monthly stock-count persistence and migration use only databases created by this test. */
public final class MonthlyInventoryMySqlTest {
    private static final String PREFIX = "minimart_monthly_test_";
    private static final LocalDateTime START = LocalDateTime.of(2026, 11, 1, 8, 0);
    private static final List<String> OLD_TABLES = List.of("san_pham", "khach_hang", "nha_cung_cap", "nhan_vien",
            "hoa_don", "chi_tiet_hoa_don", "hoa_don_tam", "chi_tiet_hoa_don_tam", "phieu_nhap",
            "chi_tiet_phieu_nhap", "kiem_ke", "khuyen_mai");
    private static int checks;
    private MonthlyInventoryMySqlTest() { }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("build"));
        legacyFileCompatibility();
        DatabaseConfig original = DatabaseConfig.load(Path.of(args.length == 0 ? "config/database.properties" : args[0]));
        String run = PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        owned(original, run + "_v3", MonthlyInventoryMySqlTest::migrationAndTransaction);
        owned(original, run + "_v5", MonthlyInventoryMySqlTest::additionalCyclesAfterMigration);
        owned(original, run + "_partial", MonthlyInventoryMySqlTest::partialMigration);
        owned(original, run + "_future", MonthlyInventoryMySqlTest::futureVersion);
        System.out.println("PASS: " + checks + " monthly inventory SQL checks (legacy files, migrations, additional cycles, null/zero counts, partial save, atomic close, rollback and restart).");
    }

    private static void owned(DatabaseConfig original, String name, DatabaseTest operation) throws Exception {
        DatabaseConfig config = original.forDatabase(name);
        requireOwned(config, name);
        Path directory = Files.createTempDirectory(Path.of("build"), "monthly-inventory-sql-");
        try { operation.run(config, directory); }
        finally {
            requireOwned(config, name);
            try (Connection db = config.connect()) { execute(db, "DROP DATABASE `" + name + "`"); }
        }
    }

    private static void migrationAndTransaction(DatabaseConfig config, Path directory) throws Exception {
        prepareV3(config);
        Map<String, Set<List<String>>> oldRows;
        try (Connection db = config.connect()) { oldRows = snapshot(db); }
        State partial;
        State finished;
        long partialRevision;
        try (MySqlDataStore store = new MySqlDataStore(config, directory); Connection db = config.connect()) {
            State original = store.load();
            check(number(db, "SELECT schema_version FROM app_metadata WHERE id=1") == 6 && tableCount(db) == 18,
                    "v3 upgrades to v6 and adds inventory and shift tables");
            check(oldRows.equals(snapshot(db)) && number(db, "SELECT revision FROM app_metadata WHERE id=1") == 27
                    && number(db, "SELECT sequence_value FROM app_metadata WHERE id=1") == 300,
                    "migration preserves every old row, revision and ID sequence");
            check(original.inventoryCycles.isEmpty() && original.promotions.size() == 1
                    && original.customers.get("K1").points() == 17 && original.invoices.get("H1").promotionDiscount() == 10000,
                    "migration preserves member points, promotion and historical gift snapshots");
            InventoryCycle cycle = openCycle();
            partial = original.copy();
            partial.inventoryCycles.put(cycle.id(), cycle);
            partial.sequence++;
            store.save(partial);
            partialRevision = number(db, "SELECT revision FROM app_metadata WHERE id=1");
            check(store.load().inventoryCycles.get(cycle.id()).equals(cycle), "partial cycle and ordered snapshot lines reload exactly");
            check(number(db, "SELECT COUNT(*) FROM chi_tiet_dot_kiem_ke WHERE so_luong_thuc_te IS NULL") == 1
                    && number(db, "SELECT COUNT(*) FROM chi_tiet_dot_kiem_ke WHERE so_luong_thuc_te=0") == 1,
                    "uncounted NULL is stored separately from a counted zero");
            check(number(db, "SELECT COUNT(*) FROM dot_kiem_ke WHERE thoi_gian_hoan_tat IS NULL AND nguoi_hoan_tat=''") == 1
                    && number(db, "SELECT COUNT(*) FROM chi_tiet_dot_kiem_ke WHERE ma_san_pham='P2' AND thoi_gian_kiem_ke IS NULL") == 1,
                    "open cycle and untouched line retain nullable completion and count timestamps");
            check(oldRows.equals(snapshot(db)), "saving partial counts changes no stock, points, sales, promotions or other old rows");
            check(number(db, "SELECT sequence_value FROM app_metadata WHERE id=1") == 301 && partialRevision == 28,
                    "partial save commits one revision and the supplied cycle ID sequence");
            sqlReject(db, "UPDATE chi_tiet_dot_kiem_ke SET so_luong_thuc_te=-1 WHERE ma_san_pham='P1'", "negative count constraint");
            sqlReject(db, "UPDATE chi_tiet_dot_kiem_ke SET so_luong_thuc_te=1000001 WHERE ma_san_pham='P1'", "count upper-bound constraint");
            sqlReject(db, "UPDATE chi_tiet_dot_kiem_ke SET so_luong_he_thong=-1 WHERE ma_san_pham='P1'", "expected stock constraint");
            sqlReject(db, "UPDATE chi_tiet_dot_kiem_ke SET gia_ban=1000000001 WHERE ma_san_pham='P1'", "snapshot price constraint");
            sqlReject(db, "UPDATE chi_tiet_dot_kiem_ke SET ma_san_pham='MISSING' WHERE ma_san_pham='P1'", "cycle product foreign key");
            sqlReject(db, "INSERT INTO dot_kiem_ke VALUES ('D_MONTH','2026-12','2026-12-01 08:00:00',NULL,'Kho','')", "cycle identifier remains unique");

            State reordered = partial.copy();
            InventoryCycle reversed = new InventoryCycle(cycle.id(), cycle.period(), cycle.startedAt(), null,
                    cycle.startedBy(), "", List.of(cycle.lines().get(1), cycle.lines().get(0)));
            reordered.inventoryCycles.put(cycle.id(), reversed);
            store.save(reordered);
            check(store.load().inventoryCycles.get(cycle.id()).equals(reversed),
                    "differential row reordering preserves unique ordinal positions and exact list order");
            InventoryCycle oneLine = new InventoryCycle(cycle.id(), cycle.period(), cycle.startedAt(), null,
                    cycle.startedBy(), "", List.of(cycle.lines().get(1)));
            reordered.inventoryCycles.put(cycle.id(), oneLine);
            store.save(reordered);
            check(number(db, "SELECT COUNT(*) FROM chi_tiet_dot_kiem_ke") == 1
                    && store.load().inventoryCycles.get(cycle.id()).equals(oneLine),
                    "differential mapper removes only missing detail IDs");
            store.save(partial);
            check(store.load().inventoryCycles.get(cycle.id()).equals(cycle),
                    "a restored detail row and shifted old position persist without unique-key collisions");
            partialRevision = number(db, "SELECT revision FROM app_metadata WHERE id=1");

            finished = partial.copy();
            InventoryCycle complete = completedCycle();
            finished.inventoryCycles.put(complete.id(), complete);
            finished.products.put("P1", finished.products.get("P1").withStock(0));
            finished.products.put("P2", finished.products.get("P2").withStock(7));
            finished.checks.put("KK_MONTH_1", new StockCheck("KK_MONTH_1", complete.completedAt(), "P1", "Sản phẩm thứ nhất",
                    10, 0, "Nhân viên kho", "Chốt kiểm kê tháng 2026-11"));
            finished.checks.put("KK_MONTH_2", new StockCheck("KK_MONTH_2", complete.completedAt(), "P2", "Sản phẩm thứ hai",
                    5, 7, "Nhân viên kho", "Chốt kiểm kê tháng 2026-11"));
            finished.sequence++;
            Map<String, Set<List<String>>> beforeFailedClose = snapshot(db);
            execute(db, "CREATE TRIGGER monthly_close_fail BEFORE UPDATE ON app_metadata FOR EACH ROW "
                    + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Monthly inventory rollback fixture'");
            try {
                State closing = finished;
                reject(() -> store.save(closing), "late failure rejects whole cycle completion");
            } finally { execute(db, "DROP TRIGGER monthly_close_fail"); }
            check(beforeFailedClose.equals(snapshot(db)) && number(db, "SELECT COUNT(*) FROM kiem_ke") == 0,
                    "failed close rolls back both product quantities and stock-check history");
            check(store.load().inventoryCycles.get(cycle.id()).equals(cycle), "failed close restores open header and deleted/reinserted partial lines");
            check(number(db, "SELECT revision FROM app_metadata WHERE id=1") == partialRevision
                    && number(db, "SELECT sequence_value FROM app_metadata WHERE id=1") == 301,
                    "failed close preserves revision and sequence");
            // An unchanged snapshot line must not be deleted, inserted or updated while another row changes.
            for (String operation : List.of("INSERT", "UPDATE", "DELETE")) execute(db,
                    "CREATE TRIGGER monthly_keep_p1_" + operation.toLowerCase(Locale.ROOT) + " BEFORE " + operation
                    + " ON chi_tiet_dot_kiem_ke FOR EACH ROW BEGIN IF " + (operation.equals("DELETE") ? "OLD" : "NEW")
                    + ".ma_san_pham='P1' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Unchanged inventory row was rewritten'; END IF; END");
            try { store.save(finished); }
            finally {
                for (String operation : List.of("insert", "update", "delete")) execute(db, "DROP TRIGGER monthly_keep_p1_" + operation);
            }
            State committed = store.load();
            check(committed.inventoryCycles.get(complete.id()).equals(complete)
                    && committed.products.get("P1").stock() == 0 && committed.products.get("P2").stock() == 7,
                    "retry commits completed report and both stock adjustments together");
            check(committed.inventoryCycles.get(complete.id()).lines().get(1).equals(cycle.lines().get(1)),
                    "updating one count does not touch any unchanged detail row");
            check(committed.checks.size() == 2 && number(db, "SELECT COUNT(*) FROM kiem_ke") == 2
                    && committed.customers.equals(original.customers) && committed.invoices.equals(original.invoices)
                    && committed.drafts.equals(original.drafts) && committed.promotions.equals(original.promotions),
                    "successful close creates audit history while preserving unrelated business records");
            check(number(db, "SELECT revision FROM app_metadata WHERE id=1") == partialRevision + 1
                    && number(db, "SELECT sequence_value FROM app_metadata WHERE id=1") == 302,
                    "successful retry commits once");
        }
        try (MySqlDataStore store = new MySqlDataStore(config, directory); Connection db = config.connect()) {
            State reloaded = store.load();
            check(reloaded.inventoryCycles.equals(finished.inventoryCycles) && reloaded.products.equals(finished.products)
                    && reloaded.checks.equals(finished.checks), "closed report, stock and audit entries survive restart exactly");
            check(reloaded.customers.equals(finished.customers) && reloaded.invoices.equals(finished.invoices)
                    && reloaded.drafts.equals(finished.drafts) && reloaded.promotions.equals(finished.promotions),
                    "restart retains old member, invoice, gift and promotion data");
            check(number(db, "SELECT revision FROM app_metadata WHERE id=1") == partialRevision + 1 && tableCount(db) == 18,
                    "reopen does not rewrite metadata or create additional tables");
        }
    }

    private static void additionalCyclesAfterMigration(DatabaseConfig config, Path directory) throws Exception {
        InventoryCycle completed;
        try (MySqlDataStore store = new MySqlDataStore(config, directory); StoreService service = TestAccounts.open(store)) {
            Session warehouse = service.login("kho", TestAccounts.password());
            InventoryCycle first = service.startInventoryCycle(warehouse);
            Map<String, InventoryCountInput> counts = new LinkedHashMap<>();
            for (InventoryCountLine line : first.lines())
                counts.put(line.productId(), new InventoryCountInput(line.expected(), line.expected(), ""));
            service.recordInventoryCounts(warehouse, first.id(), counts);
            service.finishInventoryCycle(warehouse, first.id(), false);
            completed = store.load().inventoryCycles.get(first.id());
        }
        try (Connection db = config.connect()) {
            execute(db, "ALTER TABLE dot_kiem_ke ADD UNIQUE KEY uq_dkk_ky (ky_kiem_ke)");
            execute(db, "UPDATE app_metadata SET schema_version=5 WHERE id=1");
        }
        InventoryCycle extra;
        try (MySqlDataStore store = new MySqlDataStore(config, directory);
             StoreService service = TestAccounts.open(store); Connection db = config.connect()) {
            Session manager = service.login("admin", TestAccounts.password());
            Session warehouse = service.login("kho", TestAccounts.password());
            check(service.inventoryCycle(manager, completed.id()).equals(completed)
                            && number(db, "SELECT schema_version FROM app_metadata WHERE id=1") == 6,
                    "v5 upgrade retains the closed count and advances the schema");
            InventoryCycle opened = service.startInventoryCycle(manager);
            check(!opened.id().equals(completed.id()) && opened.period().equals(completed.period())
                            && number(db, "SELECT COUNT(*) FROM dot_kiem_ke") == 2,
                    "the migrated database stores a second cycle in the same period");
            check(service.startInventoryCycle(warehouse).id().equals(opened.id())
                            && number(db, "SELECT COUNT(*) FROM dot_kiem_ke WHERE thoi_gian_hoan_tat IS NULL") == 1,
                    "continuing an extra cycle leaves one open header");
            extra = store.load().inventoryCycles.get(opened.id());
        }
        try (Connection db = config.connect()) {
            execute(db, "UPDATE app_metadata SET schema_version=5 WHERE id=1");
        }
        try (StoreService service = TestAccounts.open(new MySqlDataStore(config, directory)); Connection db = config.connect()) {
            Session manager = service.login("admin", TestAccounts.password());
            check(service.inventoryCycles(manager).equals(List.of(extra, completed))
                            && number(db, "SELECT schema_version FROM app_metadata WHERE id=1") == 6,
                    "restart retains both cycles and resumes a migration after the old index was already removed");
        }
    }

    private static InventoryCycle openCycle() {
        // Deliberately reverse the product IDs to prove storage retains list order.
        return new InventoryCycle("D_MONTH", "2026-11", START, null, "Quản lý", "", List.of(
                new InventoryCountLine("P2", "Sản phẩm thứ hai", "Gia dụng", "Chai", 8000, 5, null, "", null, "Chờ đếm"),
                new InventoryCountLine("P1", "Sản phẩm thứ nhất", "Đồ uống", "Hộp", 10000, 10, 0, "Nhân viên kho", START.plusMinutes(5), "Kệ trống")));
    }
    private static InventoryCycle completedCycle() {
        return new InventoryCycle("D_MONTH", "2026-11", START, START.plusMinutes(30), "Quản lý", "Nhân viên kho", List.of(
                new InventoryCountLine("P2", "Sản phẩm thứ hai", "Gia dụng", "Chai", 8000, 5, 7, "Nhân viên kho", START.plusMinutes(20), "Thừa hai chai"),
                new InventoryCountLine("P1", "Sản phẩm thứ nhất", "Đồ uống", "Hộp", 10000, 10, 0, "Nhân viên kho", START.plusMinutes(5), "Kệ trống")));
    }

    private static void partialMigration(DatabaseConfig config, Path directory) throws Exception {
        prepareV3(config);
        try (Connection db = config.connect()) {
            execute(db, PARTIAL_HEADER_SCHEMA);
            execute(db, "INSERT INTO dot_kiem_ke VALUES ('D_RESUME','2026-10','2026-10-01 08:00:00',NULL,'Kho cũ','')");
        }
        try (MySqlDataStore store = new MySqlDataStore(config, directory); Connection db = config.connect()) {
            State state = store.load();
            check(number(db, "SELECT schema_version FROM app_metadata WHERE id=1") == 6 && tableCount(db) == 18,
                    "interrupted migration resumes after only the cycle header table exists");
            check(state.inventoryCycles.containsKey("D_RESUME") && state.inventoryCycles.get("D_RESUME").lines().isEmpty(),
                    "resumed migration preserves an existing cycle header");
            check(number(db, "SELECT revision FROM app_metadata WHERE id=1") == 27
                    && number(db, "SELECT sequence_value FROM app_metadata WHERE id=1") == 300,
                    "resumed migration leaves business metadata unchanged");
        }
    }

    private static void futureVersion(DatabaseConfig config, Path directory) throws Exception {
        prepareV3(config);
        try (Connection db = config.connect()) {
            execute(db, "UPDATE app_metadata SET schema_version=99 WHERE id=1");
            Map<String, Set<List<String>>> before = snapshot(db);
            reject(() -> new MySqlDataStore(config, directory), "future schema version is refused");
            check(tableCount(db) == 13 && number(db, "SELECT schema_version FROM app_metadata WHERE id=1") == 99,
                    "future version is rejected before creating inventory tables or changing version");
            check(before.equals(snapshot(db)), "future version refusal preserves every existing record");
        }
    }

    private static void prepareV3(DatabaseConfig config) throws Exception {
        try (Connection db = config.connect()) {
            String script = V3_SCHEMA.replaceAll("(?m)^\\s*--.*$", "");
            for (String statement : script.split(";")) if (!statement.isBlank()) execute(db, statement.strip());
            execute(db, "INSERT INTO san_pham VALUES ('P1','Sản phẩm thứ nhất','Đồ uống','Hộp',10000,10,1),('P2','Sản phẩm thứ hai','Gia dụng','Chai',8000,5,1)");
            execute(db, "INSERT INTO khach_hang VALUES ('K1','Thành viên cần giữ','0000090002','Huế',17)");
            execute(db, "INSERT INTO nhan_vien VALUES ('U1','Thu ngân cũ','oldcashier','salt','hash','CASHIER',1)");
            execute(db, "INSERT INTO khuyen_mai VALUES ('KM_OLD','Quà cũ','P1','BUY_X_GET_Y',2,1,0,'2026-01-01','2026-12-31',1)");
            execute(db, "INSERT INTO hoa_don (ma_hoa_don,thoi_gian,ma_nhan_vien,ten_nhan_vien,ma_khach_hang,ten_khach_hang,phuong_thuc,tien_khach_dua,tong_tien,giam_gia,diem_da_dung,diem_tich_luy,diem_sau_giao_dich,giam_khuyen_mai) "
                    + "VALUES ('H1','2026-01-01 09:00:00','U1','Thu ngân cũ','K1','Thành viên cần giữ','CASH',20000,20000,0,0,2,17,10000)");
            execute(db, "INSERT INTO chi_tiet_hoa_don VALUES ('H1',0,'P1','Sản phẩm thứ nhất','Hộp',10000,2,1,10000,'Quà cũ')");
            execute(db, "INSERT INTO hoa_don_tam VALUES ('U1','K1')");
            execute(db, "INSERT INTO chi_tiet_hoa_don_tam VALUES ('U1',0,'P1','Sản phẩm thứ nhất','Hộp',10000,2,1,10000,'Quà cũ')");
            execute(db, "UPDATE app_metadata SET initialized=TRUE,revision=27,sequence_value=300 WHERE id=1");
        }
    }

    private static void legacyFileCompatibility() throws Exception {
        Path directory = Files.createTempDirectory(Path.of("build"), "monthly-legacy-file-");
        Path source = directory.resolve("src/dacn/data/DataStore.java");
        Path classes = directory.resolve("classes");
        Files.createDirectories(source.getParent()); Files.createDirectories(classes);
        Files.writeString(source, LEGACY_STATE_SOURCE, StandardCharsets.UTF_8);
        int result = ToolProvider.getSystemJavaCompiler().run(null, null, null, "-encoding", "UTF-8", "--release", "21", "-d", classes.toString(), source.toString());
        if (result != 0) throw new AssertionError("Cannot compile legacy state fixture.");
        Promotion oldPromotion = new Promotion("OLD_KM", "Ưu đãi trước kiểm kê", "OLD", PromotionType.BUY_X_GET_Y,
                2, 1, 0, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), false);
        try (URLClassLoader loader = new URLClassLoader(new URL[]{classes.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            Class<?> legacyClass = loader.loadClass("dacn.data.DataStore$State");
            Object old = legacyClass.getConstructor().newInstance();
            @SuppressWarnings("unchecked") Map<String, Object> products = (Map<String, Object>) legacyClass.getField("products").get(old);
            @SuppressWarnings("unchecked") Map<String, Object> promotions = (Map<String, Object>) legacyClass.getField("promotions").get(old);
            products.put("OLD", new Product("OLD", "Hàng từ file v3", "Test", "Cái", 10000, 5, true));
            promotions.put(oldPromotion.id(), oldPromotion);
            try (ObjectOutputStream out = new ObjectOutputStream(Files.newOutputStream(directory.resolve("minimart.dat")))) { out.writeObject(old); }
        }
        try (DataStore store = new DataStore(directory)) {
            State restored = store.load();
            check(restored.inventoryCycles != null && restored.inventoryCycles.isEmpty(), "old UID1 file gets an empty inventory cycle map");
            check(restored.promotions.get(oldPromotion.id()).equals(oldPromotion) && restored.products.get("OLD").stock() == 5
                    && restored.sequence == 1234, "legacy file retains products, promotions and sequence");
            State copy = restored.copy(); copy.inventoryCycles.put("D_MONTH", openCycle());
            check(restored.inventoryCycles.isEmpty() && copy.inventoryCycles.size() == 1, "state copy isolates the new inventory cycle map");
            store.save(copy);
        }
        try (DataStore store = new DataStore(directory)) {
            InventoryCycle cycle = store.load().inventoryCycles.get("D_MONTH");
            check(cycle.equals(openCycle()) && cycle.lines().get(0).actual() == null && cycle.lines().get(1).actual() == 0,
                    "new cycle file roundtrip preserves order, nullable counts and counted zero");
        }
    }

    private static Map<String, Set<List<String>>> snapshot(Connection db) throws SQLException {
        Map<String, Set<List<String>>> result = new LinkedHashMap<>();
        for (String table : OLD_TABLES) {
            Set<List<String>> records = new HashSet<>();
            try (Statement statement = db.createStatement(); ResultSet rows = statement.executeQuery("SELECT * FROM " + table)) {
                while (rows.next()) {
                    List<String> values = new ArrayList<>();
                    for (int i = 1; i <= rows.getMetaData().getColumnCount(); i++) values.add(rows.getString(i));
                    records.add(Collections.unmodifiableList(values));
                }
            }
            result.put(table, Set.copyOf(records));
        }
        return Map.copyOf(result);
    }
    private static void requireOwned(DatabaseConfig config, String name) {
        if (!name.startsWith(PREFIX) || !name.matches("[a-z0-9_]{1,64}") || !config.database().equals(name)) {
            throw new IllegalStateException("Refusing access outside this monthly inventory test.");
        }
    }
    private static long tableCount(Connection db) throws SQLException {
        return number(db, "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_TYPE='BASE TABLE'");
    }
    private static long number(Connection db, String sql) throws SQLException {
        try (Statement statement = db.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            if (!rows.next()) throw new SQLException("Expected a scalar inventory test result.");
            return rows.getLong(1);
        }
    }
    private static void execute(Connection db, String sql) throws SQLException { try (Statement statement = db.createStatement()) { statement.executeUpdate(sql); } }
    private static void check(boolean condition, String label) { if (!condition) throw new AssertionError(label); checks++; }
    private static void reject(Operation operation, String label) throws Exception {
        try { operation.run(); } catch (IOException expected) { checks++; return; }
        throw new AssertionError("Expected rejection: " + label);
    }
    private static void sqlReject(Connection db, String sql, String label) throws SQLException {
        try { execute(db, sql); } catch (SQLException expected) { checks++; return; }
        throw new AssertionError("Expected SQL rejection: " + label);
    }
    @FunctionalInterface private interface Operation { void run() throws Exception; }
    @FunctionalInterface private interface DatabaseTest { void run(DatabaseConfig config, Path directory) throws Exception; }

    private static final String LEGACY_STATE_SOURCE = """
            package dacn.data;
            import java.io.Serializable;
            import java.util.*;
            public final class DataStore {
                public static final class State implements Serializable {
                    private static final long serialVersionUID=1L;
                    public final int version=1;
                    public long sequence=1234;
                    public final Map<String,Object> products=new LinkedHashMap<>(), customers=new LinkedHashMap<>(), suppliers=new LinkedHashMap<>(),
                            users=new LinkedHashMap<>(), drafts=new LinkedHashMap<>(), invoices=new LinkedHashMap<>(), receipts=new LinkedHashMap<>(), checks=new LinkedHashMap<>();
                    public Map<String,Object> promotions=new LinkedHashMap<>();
                }
            }
            """;

    private static final String PARTIAL_HEADER_SCHEMA = """
            CREATE TABLE dot_kiem_ke (
                ma_dot_kiem_ke VARCHAR(30) NOT NULL PRIMARY KEY, ky_kiem_ke CHAR(7) NOT NULL,
                thoi_gian_bat_dau DATETIME(6) NOT NULL, thoi_gian_hoan_tat DATETIME(6) NULL,
                nguoi_bat_dau VARCHAR(200) NOT NULL, nguoi_hoan_tat VARCHAR(200) NOT NULL DEFAULT '',
                UNIQUE KEY uq_dkk_ky (ky_kiem_ke), KEY idx_dkk_bat_dau (thoi_gian_bat_dau),
                CONSTRAINT ck_dkk_thoi_gian CHECK (thoi_gian_hoan_tat IS NULL OR thoi_gian_hoan_tat >= thoi_gian_bat_dau)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;

    // Immutable v3 baseline, intentionally independent of the evolving runtime schema.
    private static final String V3_SCHEMA = """
            -- MiniMart schema v3: promotions, gift quantities and historical discount snapshots.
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
            
            INSERT IGNORE INTO app_metadata (id, schema_version) VALUES (1, 3);
            """;
}
