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
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Exercises actual member checkout through StoreService and an isolated MySQL database. */
public final class LoyaltyCheckoutMySqlTest {
    private static final String PREFIX = "minimart_loyalty_checkout_";
    private static final String EXPENSIVE = "LOYALTY_30000";
    private static final String CHEAP = "LOYALTY_8000";
    private static final LocalDate FIRST = LocalDate.of(2000, 1, 1);
    private static final LocalDate LAST = LocalDate.of(2100, 1, 1);
    private static int checks;

    private LoyaltyCheckoutMySqlTest() { }

    public static void main(String[] args) throws Exception {
        DatabaseConfig original = DatabaseConfig.load(Path.of(args.length == 0 ? "config/database.properties" : args[0]));
        String name = PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        DatabaseConfig config = original.forDatabase(name);
        requireOwned(config, name);
        Path directory = Files.createTempDirectory(Path.of("build"), "loyalty-checkout-");
        try {
            run(config, directory);
            System.out.println("PASS: " + checks + " real-checkout MySQL loyalty checks (earn, redeem, reports, restart, gateway failure, rollback and retry).");
        } finally {
            requireOwned(config, name);
            try (Connection db = config.connect(); Statement statement = db.createStatement()) {
                statement.executeUpdate("DROP DATABASE `" + name + "`");
            }
        }
    }

    private static void run(DatabaseConfig config, Path directory) throws Exception {
        String memberId;
        String firstId;
        String secondId;
        String retryId;
        long revisionAfterFirstSales;
        try (StoreService service = open(config, directory); Connection db = config.connect()) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            service.saveProduct(manager, new Product(EXPENSIVE, "Hàng tích điểm", "Test", "Hộp", 30000, 10, true), true);
            service.saveProduct(manager, new Product(CHEAP, "Hàng đổi điểm", "Test", "Hộp", 8000, 10, true), true);
            Customer member = service.registerCustomer(cashier, "Thành viên MySQL", "0000090001", "Đà Nẵng");
            memberId = member.id();
            check(member.points() == 0 && points(db, memberId) == 0, "registered member starts with zero points");
            service.addToDraft(cashier, EXPENSIVE, 1);
            Invoice first = service.checkout(cashier, memberId, PaymentMethod.CASH, 40000, true);
            firstId = first.id();
            check(first.total() == 30000 && first.pointsEarned() == 3 && first.pointsBalanceAfter() == 3
                    && first.change() == 10000, "30000 cash checkout earns three points");
            checkSnapshot(db, firstId, 30000, 0, 0, 3, 3, 40000);
            check(points(db, memberId) == 3 && stock(db, EXPENSIVE) == 9, "earned points and stock reach SQL");

            service.addToDraft(cashier, CHEAP, 1);
            CheckoutQuote quote = service.quoteCheckout(cashier, memberId, 2);
            check(quote.subtotal() == 8000 && quote.discount() == 200 && quote.total() == 7800
                    && quote.pointsEarned() == 0 && quote.pointsAfter() == 1, "redemption quote uses net amount for earning");
            Invoice second = service.checkout(cashier, memberId, PaymentMethod.CASH, 10000, true, 2);
            secondId = second.id();
            check(second.discount() == 200 && second.total() == 7800 && second.pointsUsed() == 2
                    && second.pointsEarned() == 0 && second.pointsBalanceAfter() == 1 && second.change() == 2200,
                    "two redeemed points discount payment and cash change");
            checkSnapshot(db, secondId, 7800, 200, 2, 0, 1, 10000);
            check(points(db, memberId) == 1 && stock(db, CHEAP) == 9 && number(db, "SELECT COUNT(*) FROM hoa_don_tam") == 0,
                    "redemption commits balance, stock and draft clearing");
            check(net(db, memberId) == 37800, "SQL invoices store net revenue");
            check(serviceNet(service, manager, memberId) == 37800 && bestRevenue(service, manager) == 37800,
                    "invoice and best-seller reports use net revenue");
            revisionAfterFirstSales = number(db, "SELECT revision FROM app_metadata WHERE id=1");
        }

        try (StoreService service = open(config, directory); Connection db = config.connect()) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            check(member(service, manager, memberId).points() == 1, "remaining balance survives service restart");
            List<Invoice> history = service.invoices(manager, FIRST, LAST);
            Invoice first = invoice(history, firstId), second = invoice(history, secondId);
            check(first.pointsEarned() == 3 && first.pointsBalanceAfter() == 3 && second.total() == 7800
                    && second.pointsUsed() == 2 && second.pointsBalanceAfter() == 1,
                    "historical reward snapshots survive service restart");
            check(number(db, "SELECT revision FROM app_metadata WHERE id=1") == revisionAfterFirstSales,
                    "opening service preserves metadata revision");
            check(net(db, memberId) == serviceNet(service, manager, memberId) && bestRevenue(service, manager) == 37800,
                    "reloaded SQL and reports agree on discounted revenue");

            service.addToDraft(cashier, CHEAP, 1);
            long revision = number(db, "SELECT revision FROM app_metadata WHERE id=1");
            long sequence = number(db, "SELECT sequence_value FROM app_metadata WHERE id=1");
            long invoiceCount = number(db, "SELECT COUNT(*) FROM hoa_don");
            reject(() -> service.checkout(cashier, memberId, PaymentMethod.TRANSFER, 0, false, 1), "declined gateway rejects redemption");
            check(points(db, memberId) == 1 && stock(db, CHEAP) == 9 && number(db, "SELECT COUNT(*) FROM hoa_don") == invoiceCount
                    && number(db, "SELECT revision FROM app_metadata WHERE id=1") == revision
                    && service.draft(cashier).total() == 8000 && member(service, manager, memberId).points() == 1,
                    "declined gateway leaves SQL and in-memory loyalty state unchanged");
            execute(db, "CREATE TRIGGER loyalty_checkout_fail BEFORE INSERT ON hoa_don FOR EACH ROW "
                    + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Loyalty checkout rollback fixture'");
            try { reject(() -> service.checkout(cashier, memberId, PaymentMethod.CASH, 10000, true, 1), "SQL failure rejects redemption"); }
            finally { execute(db, "DROP TRIGGER loyalty_checkout_fail"); }
            check(points(db, memberId) == 1 && stock(db, CHEAP) == 9, "SQL error rolls back points deduction and stock");
            check(number(db, "SELECT COUNT(*) FROM hoa_don") == invoiceCount
                    && number(db, "SELECT COUNT(*) FROM hoa_don_tam") == 1
                    && number(db, "SELECT COUNT(*) FROM chi_tiet_hoa_don_tam") == 1, "SQL error preserves invoice count and pending draft");
            check(number(db, "SELECT revision FROM app_metadata WHERE id=1") == revision
                    && number(db, "SELECT sequence_value FROM app_metadata WHERE id=1") == sequence,
                    "SQL error preserves revision and next invoice ID");
            check(member(service, manager, memberId).points() == 1 && service.draft(cashier).total() == 8000
                    && service.products(manager).stream().filter(p -> p.id().equals(CHEAP)).findFirst().orElseThrow().stock() == 9,
                    "failed checkout publishes no in-memory point or inventory change");
            Invoice retry = service.checkout(cashier, memberId, PaymentMethod.CASH, 10000, true, 1);
            retryId = retry.id();
            check(retry.total() == 7900 && retry.discount() == 100 && retry.change() == 2100
                    && retry.pointsUsed() == 1 && retry.pointsEarned() == 0 && retry.pointsBalanceAfter() == 0,
                    "retry redeems one point with net cash change");
            check(points(db, memberId) == 0 && stock(db, CHEAP) == 8, "successful retry deducts points and stock once");
            check(number(db, "SELECT COUNT(*) FROM hoa_don") == invoiceCount + 1
                    && number(db, "SELECT COUNT(*) FROM hoa_don_tam") == 0, "successful retry creates one invoice and clears draft");
            check(number(db, "SELECT revision FROM app_metadata WHERE id=1") == revision + 1
                    && number(db, "SELECT sequence_value FROM app_metadata WHERE id=1") == sequence + 1,
                    "retry advances revision and ID exactly once");
            checkSnapshot(db, retryId, 7900, 100, 1, 0, 0, 10000);
        }

        try (StoreService service = open(config, directory); Connection db = config.connect()) {
            Session manager = login(service, "admin");
            List<Invoice> history = service.invoices(manager, FIRST, LAST);
            check(member(service, manager, memberId).points() == 0
                    && history.stream().filter(i -> i.customerId().equals(memberId)).count() == 3, "final member balance and three sales survive restart");
            check(invoice(history, firstId).pointsBalanceAfter() == 3 && invoice(history, secondId).pointsBalanceAfter() == 1
                    && invoice(history, retryId).pointsBalanceAfter() == 0 && invoice(history, retryId).discount() == 100,
                    "each invoice retains its own point-balance snapshot");
            check(net(db, memberId) == 45700 && serviceNet(service, manager, memberId) == 45700 && bestRevenue(service, manager) == 45700,
                    "final SQL, invoice and best-seller net revenue match");
        }
    }

    private static StoreService open(DatabaseConfig config, Path directory) throws IOException {
        return TestAccounts.open(new MySqlDataStore(config, directory));
    }
    private static void requireOwned(DatabaseConfig config, String name) {
        if (!name.startsWith(PREFIX) || !name.matches("[a-z0-9_]{1,64}") || !config.database().equals(name)) {
            throw new IllegalStateException("Refusing to access a database outside this checkout test.");
        }
    }
    private static Session login(StoreService service, String username) { return service.login(username, TestAccounts.password()); }
    private static Customer member(StoreService service, Session manager, String id) {
        return service.customers(manager).stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }
    private static Invoice invoice(List<Invoice> invoices, String id) { return invoices.stream().filter(i -> i.id().equals(id)).findFirst().orElseThrow(); }
    private static long serviceNet(StoreService service, Session manager, String memberId) {
        return service.invoices(manager, FIRST, LAST).stream().filter(i -> i.customerId().equals(memberId)).mapToLong(Invoice::total).sum();
    }
    private static long bestRevenue(StoreService service, Session manager) {
        return service.bestSellers(manager, FIRST, LAST).stream()
                .filter(item -> item.productId().equals(EXPENSIVE) || item.productId().equals(CHEAP)).mapToLong(BestSeller::revenue).sum();
    }
    private static long points(Connection db, String id) throws SQLException { return number(db, "SELECT diem_thuong FROM khach_hang WHERE ma_khach_hang=?", id); }
    private static long stock(Connection db, String id) throws SQLException { return number(db, "SELECT so_luong FROM san_pham WHERE ma_san_pham=?", id); }
    private static long net(Connection db, String id) throws SQLException { return number(db, "SELECT SUM(tong_tien) FROM hoa_don WHERE ma_khach_hang=?", id); }
    private static void checkSnapshot(Connection db, String invoiceId, long... expected) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement("SELECT tong_tien,giam_gia,diem_da_dung,diem_tich_luy,diem_sau_giao_dich,tien_khach_dua FROM hoa_don WHERE ma_hoa_don=?")) {
            statement.setString(1, invoiceId);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) throw new AssertionError("Missing checkout invoice.");
                long[] actual = new long[6];
                for (int index = 0; index < actual.length; index++) actual[index] = rows.getLong(index + 1);
                check(Arrays.equals(actual, expected), "invoice net payment and reward snapshot in SQL");
            }
        }
    }
    private static long number(Connection db, String sql, String... parameters) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement(sql)) {
            for (int index = 0; index < parameters.length; index++) statement.setString(index + 1, parameters[index]);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) throw new SQLException("Expected a scalar test result.");
                return rows.getLong(1);
            }
        }
    }
    private static void execute(Connection db, String sql) throws SQLException { try (Statement statement = db.createStatement()) { statement.executeUpdate(sql); } }
    private static void check(boolean condition, String description) { if (!condition) throw new AssertionError(description); checks++; }
    private static void reject(Operation operation, String description) throws Exception {
        try { operation.run(); }
        catch (IllegalArgumentException | IllegalStateException | IOException expected) { checks++; return; }
        throw new AssertionError("Expected rejection: " + description);
    }
    @FunctionalInterface private interface Operation { void run() throws Exception; }
}
