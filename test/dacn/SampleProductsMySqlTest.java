package dacn;

import dacn.data.DatabaseConfig;
import dacn.data.MySqlDataStore;
import dacn.data.SampleProducts;
import dacn.model.Models.*;
import dacn.service.StoreService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;

/** Verifies additive catalogue import without changing existing store records. Uses its own temporary database. */
public final class SampleProductsMySqlTest {
    private static final String PREFIX = "minimart_samples_test_";
    private static final LocalDate FIRST = LocalDate.of(2000, 1, 1);
    private static final LocalDate LAST = LocalDate.of(2100, 1, 1);
    private static final List<String> TABLES = List.of("san_pham", "khach_hang", "nha_cung_cap", "nhan_vien",
            "hoa_don", "chi_tiet_hoa_don", "hoa_don_tam", "chi_tiet_hoa_don_tam", "phieu_nhap", "chi_tiet_phieu_nhap", "kiem_ke", "khuyen_mai");
    private static int checks;

    private SampleProductsMySqlTest() { }

    public static void main(String[] args) throws Exception {
        DatabaseConfig original = DatabaseConfig.load(Path.of(args.length == 0 ? "config/database.properties" : args[0]));
        String name = PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        DatabaseConfig config = original.forDatabase(name);
        requireOwned(config, name);
        Path directory = Files.createTempDirectory(Path.of("build"), "sample-products-sql-");
        try {
            run(config, directory, name);
            System.out.println("PASS: " + checks + " sample-product MySQL checks (mid-batch rollback, collision preservation, points/history/draft, retry and idempotency).");
        } finally {
            requireOwned(config, name);
            try (Connection db = config.connect(); Statement statement = db.createStatement()) {
                statement.executeUpdate("DROP DATABASE `" + name + "`");
            }
        }
    }

    private static void run(DatabaseConfig config, Path directory, String name) throws Exception {
        prepareLegacyFixture(config, directory, name);
        DatabaseSnapshot completedDatabase;
        ServiceSnapshot completedService;
        try (StoreService service = open(config, directory); Connection db = config.connect()) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            Product custom = product(service, manager, "SP017");
            check(!custom.active() && custom.price() == 17777 && custom.stock() == 13,
                    "fixture has a customized inactive product using a sample code");
            check(service.customers(manager).stream().anyMatch(member -> member.points() > 0)
                    && service.invoices(manager, FIRST, LAST).size() == 5 && service.draft(cashier).total() == 12000,
                    "fixture contains earned member points, paid history and an unsaved draft");
            DatabaseSnapshot beforeDatabase = databaseSnapshot(db);
            ServiceSnapshot beforeService = serviceSnapshot(service, manager, cashier);
            execute(db, "CREATE TRIGGER sample_catalogue_fail BEFORE INSERT ON san_pham FOR EACH ROW BEGIN "
                    + "IF NEW.ma_san_pham='SP060' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Sample catalogue rollback fixture'; "
                    + "END IF; END");
            try { reject(() -> service.addSampleProducts(manager), "SP060 failure rejects the batch"); }
            finally { execute(db, "DROP TRIGGER sample_catalogue_fail"); }
            check(number(db, "SELECT COUNT(*) FROM san_pham") == 17, "mid-batch failure leaves seventeen original products");
            check(databaseSnapshot(db).equals(beforeDatabase), "failed import rolls back every SQL record and metadata");
            check(serviceSnapshot(service, manager, cashier).equals(beforeService), "failed import publishes no in-memory record changes");

            check(service.addSampleProducts(manager) == 483, "retry inserts only the four hundred eighty-three missing sample IDs");
            completedDatabase = databaseSnapshot(db);
            completedService = serviceSnapshot(service, manager, cashier);
            check(number(db, "SELECT COUNT(*) FROM san_pham") == 500, "retry persists five hundred catalogue products");
            check(completedService.products().size() == 500, "service publishes the complete catalogue");
            check(product(service, manager, "SP017").equals(custom), "existing sample-code collision retains all custom fields and inactive state");
            check(completedDatabase.tables().get("san_pham").containsAll(beforeDatabase.tables().get("san_pham")),
                    "all existing SQL product rows, including stock, remain byte-for-byte values");
            check(unrelatedTablesEqual(beforeDatabase, completedDatabase), "points, customers, invoice snapshots, drafts and all other tables are preserved");
            check(completedDatabase.revision() == beforeDatabase.revision() + 1
                    && completedDatabase.sequence() == beforeDatabase.sequence()
                    && completedDatabase.version() == beforeDatabase.version()
                    && completedDatabase.initialized() == beforeDatabase.initialized(),
                    "one import advances only the transaction revision, not IDs or schema metadata");
            check(existingServiceRecordsEqual(beforeService, completedService), "service preserves every existing product and business record");
            check(SampleProducts.additional().stream().allMatch(sample -> sample.id().equals("SP017")
                    || sample.equals(completedService.products().get(sample.id()))), "new SQL-backed products match the complete sample catalogue");

            check(service.addSampleProducts(manager) == 0, "second import reports no additions");
            check(databaseSnapshot(db).equals(completedDatabase), "second import leaves SQL data and revision unchanged");
            check(serviceSnapshot(service, manager, cashier).equals(completedService), "second import leaves in-memory state unchanged");
        }
        try (StoreService service = open(config, directory); Connection db = config.connect()) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            check(databaseSnapshot(db).equals(completedDatabase), "reopening preserves all imported and original SQL records");
            check(serviceSnapshot(service, manager, cashier).equals(completedService), "reopened service retains catalogue, stock, points, history and draft");
            check(service.addSampleProducts(manager) == 0 && databaseSnapshot(db).equals(completedDatabase),
                    "import remains a no-op after restart");
        }
    }

    private static void prepareLegacyFixture(DatabaseConfig config, Path directory, String name) throws Exception {
        try (StoreService ignored = open(config, directory)) { }
        // Delete only new, unreferenced seed rows in this test's uniquely owned database.
        requireOwned(config, name);
        try (Connection db = config.connect(); PreparedStatement statement = db.prepareStatement(
                "DELETE FROM san_pham WHERE ma_san_pham=?")) {
            for (Product sample : SampleProducts.additional()) {
                statement.setString(1, sample.id());
                statement.addBatch();
            }
            statement.executeBatch();
            check(number(db, "SELECT COUNT(*) FROM san_pham") == 16, "legacy fixture keeps the sixteen original products");
        }
        try (StoreService service = open(config, directory)) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            service.saveProduct(manager, new Product("SP017", "Sản phẩm riêng đã chỉnh sửa", "Nhóm riêng", "Túi", 17777, 13, true), true);
            service.setProductActive(manager, "SP017", false);
            Customer member = service.registerCustomer(cashier, "Khách có điểm cần giữ", "0000090001", "Huế");
            service.addToDraft(cashier, "SP005", 1);
            service.checkout(cashier, member.id(), PaymentMethod.CASH, 60000, true);
            service.addToDraft(cashier, "SP003", 2);
            service.savePromotion(manager, new Promotion("KM_KEEP", "Chương trình cần giữ", "SP003",
                    PromotionType.AMOUNT_OFF, 3, 0, 500, LocalDate.now(), LocalDate.now().plusDays(30), false), true);
        }
    }

    private static DatabaseSnapshot databaseSnapshot(Connection db) throws SQLException {
        Map<String, Set<List<String>>> tables = new LinkedHashMap<>();
        for (String table : TABLES) {
            Set<List<String>> rows = new HashSet<>();
            try (Statement statement = db.createStatement(); ResultSet result = statement.executeQuery("SELECT * FROM " + table)) {
                int columns = result.getMetaData().getColumnCount();
                while (result.next()) {
                    List<String> row = new ArrayList<>();
                    for (int column = 1; column <= columns; column++) row.add(result.getString(column));
                    rows.add(Collections.unmodifiableList(row));
                }
            }
            tables.put(table, Set.copyOf(rows));
        }
        try (Statement statement = db.createStatement(); ResultSet result = statement.executeQuery(
                "SELECT revision,sequence_value,schema_version,initialized FROM app_metadata WHERE id=1")) {
            if (!result.next()) throw new SQLException("Missing test schema metadata.");
            return new DatabaseSnapshot(Map.copyOf(tables), result.getLong(1), result.getLong(2), result.getInt(3), result.getBoolean(4));
        }
    }

    private static ServiceSnapshot serviceSnapshot(StoreService service, Session manager, Session cashier) {
        return new ServiceSnapshot(byId(service.products(manager), Product::id), byId(service.customers(manager), Customer::id),
                byId(service.suppliers(manager), Supplier::id), byId(service.employees(manager), Staff::id),
                byId(service.invoices(manager, FIRST, LAST), Invoice::id), byId(service.receipts(manager), GoodsReceipt::id),
                byId(service.stockChecks(manager), StockCheck::id), service.draft(cashier), byId(service.promotions(manager), Promotion::id));
    }

    private static boolean unrelatedTablesEqual(DatabaseSnapshot before, DatabaseSnapshot after) {
        return TABLES.stream().filter(table -> !table.equals("san_pham"))
                .allMatch(table -> Objects.equals(before.tables().get(table), after.tables().get(table)));
    }

    private static boolean existingServiceRecordsEqual(ServiceSnapshot before, ServiceSnapshot after) {
        return before.products().entrySet().stream().allMatch(entry -> entry.getValue().equals(after.products().get(entry.getKey())))
                && before.customers().equals(after.customers()) && before.suppliers().equals(after.suppliers())
                && before.staff().equals(after.staff()) && before.invoices().equals(after.invoices())
                && before.receipts().equals(after.receipts()) && before.checks().equals(after.checks()) && before.draft().equals(after.draft())
                && before.promotions().equals(after.promotions());
    }

    private static <T> Map<String, T> byId(List<T> records, Function<T, String> id) {
        Map<String, T> result = new LinkedHashMap<>();
        records.forEach(record -> result.put(id.apply(record), record));
        return Map.copyOf(result);
    }

    private static StoreService open(DatabaseConfig config, Path directory) throws IOException { return TestAccounts.open(new MySqlDataStore(config, directory)); }
    private static Session login(StoreService service, String user) { return service.login(user, TestAccounts.password()); }
    private static Product product(StoreService service, Session manager, String id) {
        return service.products(manager).stream().filter(item -> item.id().equals(id)).findFirst().orElseThrow();
    }
    private static long number(Connection db, String sql) throws SQLException {
        try (Statement statement = db.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            if (!result.next()) throw new SQLException("Expected a scalar fixture result.");
            return result.getLong(1);
        }
    }
    private static void execute(Connection db, String sql) throws SQLException { try (Statement statement = db.createStatement()) { statement.executeUpdate(sql); } }
    private static void requireOwned(DatabaseConfig config, String name) {
        if (!name.startsWith(PREFIX) || !name.matches("[a-z0-9_]{1,64}") || !config.database().equals(name)) {
            throw new IllegalStateException("Refusing to access a database outside this sample-product test.");
        }
    }
    private static void check(boolean condition, String description) { if (!condition) throw new AssertionError(description); checks++; }
    private static void reject(Operation operation, String description) throws Exception {
        try { operation.run(); }
        catch (IllegalStateException | IOException expected) { checks++; return; }
        throw new AssertionError("Expected rejection: " + description);
    }

    private record DatabaseSnapshot(Map<String, Set<List<String>>> tables, long revision, long sequence, int version, boolean initialized) { }
    private record ServiceSnapshot(Map<String, Product> products, Map<String, Customer> customers, Map<String, Supplier> suppliers,
            Map<String, Staff> staff, Map<String, Invoice> invoices, Map<String, GoodsReceipt> receipts, Map<String, StockCheck> checks,
            Draft draft, Map<String, Promotion> promotions) { }
    @FunctionalInterface private interface Operation { void run() throws Exception; }
}
