package dacn;

import dacn.data.DatabaseConfig;
import dacn.data.MySqlDataStore;
import dacn.model.Models.*;
import dacn.service.StoreService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.LocalDate;
import java.util.UUID;

/** Quantity edits use a uniquely owned database; the configured application database is never opened. */
public final class CartQuantityMySqlTest {
    private static final String PREFIX = "minimart_quantity_test_";
    private static final String ITEM = "QTY_SQL";
    private static int checks;
    private CartQuantityMySqlTest() { }

    public static void main(String[] args) throws Exception {
        DatabaseConfig original = DatabaseConfig.load(Path.of(args.length == 0 ? "config/database.properties" : args[0]));
        String name = PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        DatabaseConfig config = original.forDatabase(name);
        requireOwned(config, name);
        Path directory = Files.createTempDirectory(Path.of("build"), "quantity-mysql-");
        try {
            run(config, directory);
            System.out.println("PASS: " + checks + " quantity MySQL checks (gift snapshots, frozen price, edit rollback, retry, no-op, restart, removal and checkout).");
        } finally {
            requireOwned(config, name);
            try (Connection db = config.connect(); Statement statement = db.createStatement()) {
                statement.executeUpdate("DROP DATABASE `" + name + "`");
            }
        }
    }

    private static void run(DatabaseConfig config, Path directory) throws Exception {
        String memberId;
        long invoiceCount;
        long stableSequence;
        long completedRevision;
        SaleLine edited;
        try (StoreService service = open(config, directory); Connection db = config.connect()) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            service.saveProduct(manager, new Product(ITEM, "Hàng sửa số lượng", "Kiểm thử", "Hộp", 10000, 20, true), true);
            service.saveProduct(manager, new Product("QTY_EARN", "Hàng lấy điểm thử", "Kiểm thử", "Hộp", 50000, 5, true), true);
            service.savePromotion(manager, new Promotion("KM_QTY_SQL", "Mua hai tặng một", ITEM,
                    PromotionType.BUY_X_GET_Y, 2, 1, 0, LocalDate.now(), LocalDate.now().plusDays(30), true), true);
            Customer member = service.registerCustomer(cashier, "Khách thử sửa giỏ", "0000090001", "Huế");
            memberId = member.id();
            service.addToDraft(cashier, "QTY_EARN", 1);
            service.checkout(cashier, memberId, PaymentMethod.CASH, 50000, true);
            service.addToDraft(cashier, ITEM, 2);
            checkLine(db, 2, 1, 10000, 10000);
            invoiceCount = number(db, "SELECT COUNT(*) FROM hoa_don");
            stableSequence = number(db, "SELECT sequence_value FROM app_metadata WHERE id=1");
            long initialRevision = number(db, "SELECT revision FROM app_metadata WHERE id=1");
            service.setDraftQuantity(cashier, ITEM, 4);
            checkLine(db, 4, 2, 10000, 20000);
            SaleLine four = service.draft(cashier).lines().get(0);
            check(four.quantity() == 4 && four.giftQuantity() == 2 && four.deliveredQuantity() == 6
                    && four.grossTotal() == 60000 && four.total() == 40000, "absolute edit recalculates paid quantity and free units");
            check(unchangedBusiness(db, memberId, invoiceCount, stableSequence), "editing quantity does not consume stock, points, invoice or ID");
            check(number(db, "SELECT revision FROM app_metadata WHERE id=1") == initialRevision + 1,
                    "one quantity edit commits one revision");

            // Existing draft prices stay captured even when the manager changes the catalogue price.
            service.saveProduct(manager, new Product(ITEM, "Hàng sửa số lượng", "Kiểm thử", "Hộp", 12000, 20, true), false);
            service.setDraftQuantity(cashier, ITEM, 3);
            checkLine(db, 3, 1, 10000, 10000);
            SaleLine beforeFailure = service.draft(cashier).lines().get(0);
            long beforeRevision = number(db, "SELECT revision FROM app_metadata WHERE id=1");
            check(beforeFailure.price() == 10000 && beforeFailure.total() == 30000, "quantity edit retains captured unit price");
            execute(db, "CREATE TRIGGER quantity_edit_fail BEFORE UPDATE ON app_metadata FOR EACH ROW "
                    + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Quantity rollback fixture'");
            try { reject(() -> service.setDraftQuantity(cashier, ITEM, 6), "late SQL failure rejects quantity edit"); }
            finally { execute(db, "DROP TRIGGER quantity_edit_fail"); }
            checkLine(db, 3, 1, 10000, 10000);
            check(service.draft(cashier).lines().get(0).equals(beforeFailure)
                    && number(db, "SELECT revision FROM app_metadata WHERE id=1") == beforeRevision,
                    "late failure restores SQL draft lines and leaves service snapshot unpublished");
            check(unchangedBusiness(db, memberId, invoiceCount, stableSequence), "failed edit preserves all stock and loyalty bookkeeping");
            service.setDraftQuantity(cashier, ITEM, 6);
            checkLine(db, 6, 3, 10000, 30000);
            completedRevision = number(db, "SELECT revision FROM app_metadata WHERE id=1");
            check(completedRevision == beforeRevision + 1 && unchangedBusiness(db, memberId, invoiceCount, stableSequence),
                    "retry commits one quantity edit without consuming inventory or points");
            edited = service.draft(cashier).lines().get(0);
            service.setDraftQuantity(cashier, ITEM, 6);
            check(number(db, "SELECT revision FROM app_metadata WHERE id=1") == completedRevision,
                    "unchanged quantity and promotion snapshots do not write another transaction");
        }

        try (StoreService service = open(config, directory); Connection db = config.connect()) {
            Session cashier = login(service, "banhang");
            check(service.draft(cashier).lines().equals(java.util.List.of(edited))
                    && number(db, "SELECT revision FROM app_metadata WHERE id=1") == completedRevision,
                    "edited quantity, captured price and promotion snapshots survive restart");
            check(unchangedBusiness(db, memberId, invoiceCount, stableSequence), "reopening after editing leaves inventory and loyalty untouched");
            service.setDraftQuantity(cashier, ITEM, 0);
            check(service.draft(cashier).lines().isEmpty() && number(db, "SELECT COUNT(*) FROM hoa_don_tam") == 0
                    && number(db, "SELECT COUNT(*) FROM chi_tiet_hoa_don_tam") == 0,
                    "zero quantity removes the final draft header and detail rows");
            check(unchangedBusiness(db, memberId, invoiceCount, stableSequence)
                    && number(db, "SELECT revision FROM app_metadata WHERE id=1") == completedRevision + 1,
                    "removal changes only draft state and one transaction revision");
        }

        try (StoreService service = open(config, directory); Connection db = config.connect()) {
            Session cashier = login(service, "banhang");
            check(service.draft(cashier).lines().isEmpty(), "removed draft stays empty after restart");
            service.addToDraft(cashier, ITEM, 2);
            service.setDraftQuantity(cashier, ITEM, 4);
            Invoice paid = service.checkout(cashier, memberId, PaymentMethod.CASH, 50000, true, 2);
            SaleLine line = paid.lines().get(0);
            check(line.quantity() == 4 && line.giftQuantity() == 2 && line.price() == 12000
                    && paid.subtotal() == 72000 && paid.promotionDiscount() == 24000
                    && paid.discount() == 200 && paid.total() == 47800 && paid.change() == 2200,
                    "checkout uses the edited paid quantity, free items and net loyalty payment");
            check(number(db, "SELECT so_luong FROM san_pham WHERE ma_san_pham='QTY_SQL'") == 14
                    && number(db, "SELECT diem_thuong FROM khach_hang WHERE ma_khach_hang=?", memberId) == 7
                    && paid.pointsUsed() == 2 && paid.pointsEarned() == 4 && paid.pointsBalanceAfter() == 7,
                    "only successful checkout deducts six physical items and redeems/awards points");
            check(number(db, "SELECT COUNT(*) FROM hoa_don") == invoiceCount + 1
                    && number(db, "SELECT sequence_value FROM app_metadata WHERE id=1") == stableSequence + 1
                    && number(db, "SELECT COUNT(*) FROM hoa_don_tam") == 0,
                    "edited checkout creates one paid invoice and clears the draft");
        }
    }

    private static boolean unchangedBusiness(Connection db, String memberId, long invoices, long sequence) throws SQLException {
        return number(db, "SELECT so_luong FROM san_pham WHERE ma_san_pham='QTY_SQL'") == 20
                && number(db, "SELECT diem_thuong FROM khach_hang WHERE ma_khach_hang=?", memberId) == 5
                && number(db, "SELECT COUNT(*) FROM hoa_don") == invoices
                && number(db, "SELECT sequence_value FROM app_metadata WHERE id=1") == sequence;
    }
    private static void checkLine(Connection db, int quantity, int gifts, long price, long discount) throws SQLException {
        try (Statement statement = db.createStatement(); ResultSet rows = statement.executeQuery(
                "SELECT so_luong,so_luong_tang,don_gia,giam_khuyen_mai,ten_khuyen_mai FROM chi_tiet_hoa_don_tam WHERE ma_san_pham='QTY_SQL'")) {
            check(rows.next() && rows.getInt(1) == quantity && rows.getInt(2) == gifts && rows.getLong(3) == price
                    && rows.getLong(4) == discount && rows.getString(5).equals("Mua hai tặng một") && !rows.next(),
                    "SQL has exactly one quantity line with its gift, price and discount snapshot");
        }
    }
    private static StoreService open(DatabaseConfig config, Path directory) throws IOException {
        return TestAccounts.open(new MySqlDataStore(config, directory));
    }
    private static Session login(StoreService service, String user) { return service.login(user, TestAccounts.password()); }
    private static void requireOwned(DatabaseConfig config, String name) {
        if (!name.startsWith(PREFIX) || !name.matches("[a-z0-9_]{1,64}") || !config.database().equals(name)) {
            throw new IllegalStateException("Refusing to access a database outside this quantity test.");
        }
    }
    private static long number(Connection db, String sql, String... parameters) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) statement.setString(i + 1, parameters[i]);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) throw new SQLException("Expected scalar quantity test result.");
                return rows.getLong(1);
            }
        }
    }
    private static void execute(Connection db, String sql) throws SQLException {
        try (Statement statement = db.createStatement()) { statement.executeUpdate(sql); }
    }
    private static void check(boolean condition, String label) { if (!condition) throw new AssertionError(label); checks++; }
    private static void reject(Operation operation, String label) throws Exception {
        try { operation.run(); }
        catch (IllegalArgumentException | IllegalStateException | IOException expected) { checks++; return; }
        throw new AssertionError("Expected rejection: " + label);
    }
    @FunctionalInterface private interface Operation { void run() throws Exception; }
}
