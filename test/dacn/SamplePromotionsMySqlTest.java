package dacn;

import dacn.data.*;
import dacn.model.Models.*;
import dacn.service.StoreService;
import java.nio.file.*;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;

/** Every SQL write is limited to a uniquely named database owned by this test. */
public final class SamplePromotionsMySqlTest {
    private static final String PREFIX = "minimart_promo_samples_test_";
    private static int checks;
    private SamplePromotionsMySqlTest() { }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("build"));
        DatabaseConfig original = DatabaseConfig.load(Path.of(args.length == 0 ? "config/database.properties" : args[0]));
        String name = PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        DatabaseConfig config = original.forDatabase(name);
        owned(config, name);
        Path directory = Files.createTempDirectory(Path.of("build"), "sample-promotions-sql-");
        try {
            run(config, directory);
            System.out.println("PASS: " + checks + " sample-promotion SQL checks (batch rollback, safe overlap skips, old-data preservation, single transaction, idempotency and restart).");
        } finally {
            owned(config, name);
            try (Connection db = config.connect(); Statement st = db.createStatement()) { st.executeUpdate("DROP DATABASE `" + name + "`"); }
        }
    }

    private static void run(DatabaseConfig config, Path directory) throws Exception {
        prepare(config, directory);
        Snapshot completed;
        List<Promotion> accepted;
        String activeShiftId, inventoryId;
        try (StoreService service = open(config, directory); Connection db = config.connect()) {
            Session manager = login(service, "admin"), cashier = login(service, "banhang");
            activeShiftId = service.activeShift(cashier).id();
            inventoryId = service.inventoryCycles(manager).get(0).id();
            check(service.products(manager).size() == 501 && service.customers(manager).stream().anyMatch(c -> c.points() > 0),
                    "fixture retains a custom product, member points and paid history");
            check(service.receipts(manager).size() == 1 && !service.draft(cashier).lines().isEmpty()
                    && service.activeShift(cashier).invoiceIds().size() == 1 && service.inventoryCycle(manager, inventoryId).lines().stream().anyMatch(InventoryCountLine::counted),
                    "fixture contains stock receipt, pending draft, open shift and recorded monthly count");
            Snapshot before = snapshot(db);
            List<Promotion> original = service.promotions(manager);
            List<Promotion> candidates = SamplePromotions.create(service.products(manager), LocalDate.now());
            for (String role : List.of("banhang", "kho", "ketoan")) {
                Session denied = login(service, role);
                reject(() -> service.addSamplePromotions(denied), "non-manager import is denied");
            }
            check(snapshot(db).equals(before), "unauthorized import does not change any table or revision");
            String failId = candidates.get(12).id();
            execute(db, "CREATE TRIGGER fail_sample_promotion BEFORE INSERT ON khuyen_mai FOR EACH ROW BEGIN "
                    + "IF NEW.ma_khuyen_mai='" + failId + "' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='sample promotion rollback fixture'; END IF; END");
            try { reject(() -> service.addSamplePromotions(manager), "an error after earlier batch rows rejects the complete import"); }
            finally { execute(db, "DROP TRIGGER fail_sample_promotion"); }
            check(snapshot(db).equals(before), "SQL failure rolls back every table, imported offer, revision and sequence");
            check(service.promotions(manager).equals(original), "SQL failure publishes no partial in-memory offers");
            check(service.addSamplePromotions(manager) == 98, "retry imports exactly the ninety-eight eligible programs");
            completed = snapshot(db);
            accepted = service.promotions(manager);
            check(completed.revision == before.revision + 1 && completed.sequence == before.sequence,
                    "the full batch uses one transaction and does not consume generated IDs");
            check(unrelated(before, completed), "all non-promotion tables remain byte-for-byte equivalent as SQL values");
            check(completed.tables.get("khuyen_mai").containsAll(before.tables.get("khuyen_mai")),
                    "all original promotion rows retain every column");
            check(!accepted.stream().anyMatch(p -> p.id().equals(candidates.get(0).id()))
                    && accepted.stream().anyMatch(p -> p.id().equals(candidates.get(2).id()))
                    && accepted.stream().anyMatch(p -> p.id().equals(candidates.get(3).id())),
                    "inclusive-date overlap is skipped while disabled/expired different-code offers permit import");
            check(service.activeShift(cashier).id().equals(activeShiftId) && service.summaryShift(cashier, activeShiftId).expectedCash() == 150000,
                    "open shift invoice membership and drawer expectation remain unchanged");
            check(service.addSamplePromotions(manager) == 0 && snapshot(db).equals(completed),
                    "repeating import does not write, advance revision or duplicate offers");
        }
        try (StoreService service = open(config, directory); Connection db = config.connect()) {
            Session manager = login(service, "admin"), cashier = login(service, "banhang");
            check(snapshot(db).equals(completed), "restart loads every original and newly imported SQL value unchanged");
            check(new HashSet<>(service.promotions(manager)).equals(new HashSet<>(accepted)), "all imported offers survive restart");
            check(service.activeShift(cashier).id().equals(activeShiftId) && service.inventoryCycle(manager, inventoryId).lines().stream().anyMatch(InventoryCountLine::counted),
                    "shift progress and manual monthly counts survive restart");
            check(service.addSamplePromotions(manager) == 0 && snapshot(db).equals(completed), "import remains idempotent after restart");
        }
    }

    private static void prepare(DatabaseConfig config, Path directory) throws Exception {
        try (StoreService service = open(config, directory)) {
            Session manager = login(service, "admin"), cashier = login(service, "banhang"), warehouse = login(service, "kho");
            service.saveProduct(manager, new Product("ZZ_KEEP", "Hàng riêng được giữ", "Sữa & đồ uống", "Thùng", 50000, 30, true), true);
            service.openShift(cashier, 100000);
            service.addToDraft(cashier, "ZZ_KEEP", 1);
            service.checkoutInShift(cashier, "KH001", PaymentMethod.CASH, 100000, true);
            service.receiveGoods(warehouse, "NCC001", List.of(new ReceiptLine("ZZ_KEEP", "Hàng riêng được giữ", 2, 40000)));
            InventoryCycle cycle = service.startInventoryCycle(warehouse);
            service.recordInventoryCount(warehouse, cycle.id(), "ZZ_KEEP", 31, 31, "Đã đếm thực tế");
            service.addToDraft(cashier, "ZZ_KEEP", 2);
            List<Promotion> catalog = SamplePromotions.create(service.products(manager), LocalDate.now());
            service.savePromotion(manager, offer("KEEP_BOUNDARY", catalog.get(0).productId(), LocalDate.now().minusDays(10), LocalDate.now(), true), true);
            service.savePromotion(manager, offer(catalog.get(1).id(), catalog.get(1).productId(), LocalDate.now(), LocalDate.now().plusDays(30), false), true);
            service.savePromotion(manager, offer("KEEP_DISABLED", catalog.get(2).productId(), LocalDate.now(), LocalDate.now().plusDays(30), false), true);
            service.savePromotion(manager, offer("KEEP_EXPIRED", catalog.get(3).productId(), LocalDate.now().minusDays(30), LocalDate.now().minusDays(1), true), true);
        }
    }

    private static Promotion offer(String id, String productId, LocalDate start, LocalDate end, boolean active) {
        return new Promotion(id, "Ưu đãi người dùng cần giữ " + id, productId, PromotionType.PERCENT_OFF, 2, 0, 13, start, end, active);
    }

    private static Snapshot snapshot(Connection db) throws SQLException {
        List<String> names = new ArrayList<>();
        try (Statement st = db.createStatement(); ResultSet rows = st.executeQuery("SHOW TABLES")) {
            while (rows.next()) if (!rows.getString(1).equals("app_metadata")) names.add(rows.getString(1));
        }
        Map<String, Set<List<String>>> tables = new LinkedHashMap<>();
        for (String name : names) {
            if (!name.matches("[a-z_]+")) throw new IllegalStateException("Unexpected test table.");
            Set<List<String>> records = new HashSet<>();
            try (Statement st = db.createStatement(); ResultSet rows = st.executeQuery("SELECT * FROM `" + name + "`")) {
                while (rows.next()) {
                    List<String> row = new ArrayList<>();
                    for (int i = 1; i <= rows.getMetaData().getColumnCount(); i++) row.add(rows.getString(i));
                    records.add(Collections.unmodifiableList(row));
                }
            }
            tables.put(name, Set.copyOf(records));
        }
        try (Statement st = db.createStatement(); ResultSet row = st.executeQuery("SELECT revision,sequence_value,schema_version,initialized FROM app_metadata WHERE id=1")) {
            if (!row.next()) throw new SQLException("Missing metadata.");
            return new Snapshot(Map.copyOf(tables), row.getLong(1), row.getLong(2), row.getInt(3), row.getBoolean(4));
        }
    }
    private static boolean unrelated(Snapshot before, Snapshot after) {
        return before.version == after.version && before.initialized == after.initialized && before.sequence == after.sequence
                && before.tables.keySet().equals(after.tables.keySet()) && before.tables.keySet().stream().filter(name -> !name.equals("khuyen_mai"))
                .allMatch(name -> before.tables.get(name).equals(after.tables.get(name)));
    }
    private static StoreService open(DatabaseConfig config, Path path) throws Exception { return TestAccounts.open(new MySqlDataStore(config, path)); }
    private static Session login(StoreService service, String name) { return service.login(name, TestAccounts.password()); }
    private static void execute(Connection db, String sql) throws SQLException { try (Statement st = db.createStatement()) { st.executeUpdate(sql); } }
    private static void owned(DatabaseConfig config, String name) {
        if (!name.startsWith(PREFIX) || !name.matches("[a-z0-9_]{1,64}") || !config.database().equals(name))
            throw new IllegalStateException("Refusing to access database outside this sample-promotion test.");
    }
    private static void check(boolean condition, String description) { if (!condition) throw new AssertionError(description); checks++; }
    private static void reject(Runnable action, String description) {
        try { action.run(); } catch (IllegalArgumentException | IllegalStateException expected) { checks++; return; }
        throw new AssertionError("Expected rejection: " + description);
    }
    private record Snapshot(Map<String, Set<List<String>>> tables, long revision, long sequence, int version, boolean initialized) { }
}
