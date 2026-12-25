package dacn;

import dacn.data.DataStore.State;
import dacn.data.StateStore;
import dacn.model.Models.*;
import dacn.service.StoreService;
import dacn.ui.InvoiceDialog;
import dacn.ui.Ui;
import java.io.*;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import javax.tools.ToolProvider;

/** Business regressions for loyalty points; all fixtures use isolated test storage. */
public final class LoyaltyServiceTest {
    private static final LocalDate FIRST = LocalDate.of(2000, 1, 1);
    private static final LocalDate LAST = LocalDate.of(2100, 1, 1);
    private static final long MAX_TOTAL = 9_000_000_000_000_000L;
    private static int checks;

    private LoyaltyServiceTest() { }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("build"));
        Path directory = Files.createTempDirectory(Path.of("build"), "loyalty-test-");
        modelCompatibility(directory);
        fileTransactions(directory.resolve("file-store"));
        failedTransactions(directory.resolve("failed-store"));
        arithmeticBoundaries(directory.resolve("boundary-store"));
        System.out.println("PASS: " + checks + " loyalty checks (quotes, earn/redeem, RBAC, payment rollback, "
                + "customer isolation, reports, receipts, restart, legacy serialization, numeric limits).");
    }

    private static void modelCompatibility(Path directory) throws Exception {
        check(Loyalty.EARN_EVERY == 10_000 && Loyalty.POINT_VALUE == 100, "public loyalty rules");
        Customer legacyCustomer = new Customer("KH_OLD", "Khách cũ", "0000090003", "Hà Nội");
        check(legacyCustomer.points() == 0, "four-argument customers start with zero points");
        fails(() -> new Customer("KH_BAD", "Khách", "0000090004", "", -1), "negative model balance");
        SaleLine line = new SaleLine("SP_OLD", "Hàng cũ", "Cái", 12_345, 2);
        Invoice legacyInvoice = new Invoice("HD_OLD", LocalDateTime.of(2025, 1, 2, 3, 4),
                "NV002", "Thu ngân", legacyCustomer.id(), legacyCustomer.name(),
                List.of(line), PaymentMethod.CASH, 30_000);
        check(legacyInvoice.subtotal() == 24_690 && legacyInvoice.total() == 24_690
                && legacyInvoice.change() == 5_310, "old invoice constructor keeps money amounts");
        check(legacyInvoice.discount() == 0 && legacyInvoice.pointsUsed() == 0
                && legacyInvoice.pointsEarned() == 0 && legacyInvoice.pointsBalanceAfter() == 0,
                "old invoice constructor has zero loyalty adjustments");

        // Produce actual old-format serialized records in an isolated class loader. This detects
        // compatibility failures that writing and reading only the current records cannot expose.
        Path source = directory.resolve("old-source/dacn/model/Models.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, """
                package dacn.model;
                import java.io.Serializable;
                import java.time.LocalDateTime;
                import java.util.List;
                public final class Models {
                    public enum PaymentMethod { CASH, TRANSFER, CARD }
                    public record Customer(String id, String name, String phone, String address)
                            implements Serializable { }
                    public record SaleLine(String productId, String productName, String unit,
                            long price, int quantity) implements Serializable { }
                    public record Invoice(String id, LocalDateTime createdAt, String employeeId,
                            String employeeName, String customerId, String customerName,
                            List<SaleLine> lines, PaymentMethod paymentMethod, long received)
                            implements Serializable { }
                }
                """, StandardCharsets.UTF_8);
        Path classes = directory.resolve("old-classes");
        Files.createDirectories(classes);
        var compiler = ToolProvider.getSystemJavaCompiler();
        check(compiler != null, "legacy fixture runs with JDK compiler");
        check(compiler.run(null, null, null, "-encoding", "UTF-8", "--release", "21",
                "-d", classes.toString(), source.toString()) == 0, "compile genuine old record fixture");
        byte[] serialized;
        try (URLClassLoader loader = new URLClassLoader(new java.net.URL[] { classes.toUri().toURL() },
                ClassLoader.getPlatformClassLoader())) {
            Class<?> oldCustomer = loader.loadClass("dacn.model.Models$Customer");
            Class<?> oldLine = loader.loadClass("dacn.model.Models$SaleLine");
            Class<?> oldPayment = loader.loadClass("dacn.model.Models$PaymentMethod");
            Class<?> oldInvoice = loader.loadClass("dacn.model.Models$Invoice");
            Object customer = oldCustomer.getConstructor(String.class, String.class, String.class, String.class)
                    .newInstance("KH_SERIAL", "Khách lưu cũ", "0000090005", "Huế");
            Object item = oldLine.getConstructor(String.class, String.class, String.class, long.class, int.class)
                    .newInstance("SP_SERIAL", "Hàng lưu cũ", "Hộp", 12_345L, 2);
            Object invoice = oldInvoice.getConstructor(String.class, LocalDateTime.class, String.class,
                    String.class, String.class, String.class, List.class, oldPayment, long.class)
                    .newInstance("HD_SERIAL", LocalDateTime.of(2025, 1, 2, 3, 4), "NV002", "Thu ngân cũ",
                            "KH_SERIAL", "Khách lưu cũ", List.of(item), oldPayment.getEnumConstants()[0], 30_000L);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
                output.writeObject(new Object[] { customer, invoice });
            }
            serialized = bytes.toByteArray();
        }
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(serialized))) {
            Object[] values = (Object[]) input.readObject();
            Customer customer = (Customer) values[0];
            Invoice invoice = (Invoice) values[1];
            check(customer.id().equals("KH_SERIAL") && customer.name().equals("Khách lưu cũ")
                    && customer.points() == 0, "old serialized customer defaults points to zero");
            check(invoice.id().equals("HD_SERIAL") && invoice.lines().get(0).price() == 12_345
                    && invoice.subtotal() == 24_690 && invoice.total() == 24_690 && invoice.change() == 5_310,
                    "old serialized invoice retains historical lines and amounts");
            check(invoice.discount() == 0 && invoice.pointsUsed() == 0 && invoice.pointsEarned() == 0
                    && invoice.pointsBalanceAfter() == 0, "old serialized invoice defaults loyalty fields to zero");
        }
    }

    private static void fileTransactions(Path directory) throws Exception {
        String firstId;
        String secondId;
        Invoice discounted;
        String receipt;
        int invoiceCount;
        try (StoreService service = TestAccounts.open(directory)) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            Session warehouse = login(service, "kho");
            Session accountant = login(service, "ketoan");
            Customer first = service.registerCustomer(cashier, "Thành viên A", "0000090006", "Hà Nội");
            Customer second = service.registerCustomer(cashier, "Thành viên B", "0000090007", "Huế");
            firstId = first.id();
            secondId = second.id();
            check(first.points() == 0 && second.points() == 0, "new members start with zero points");
            addProduct(service, manager, "LP_EARN", 1_200_000, 10);
            addProduct(service, manager, "LP_SALE", 25_099, 30);
            addProduct(service, manager, "LP_SMALL", 9_999, 30);
            addProduct(service, manager, "LP_EXACT", 10_000, 30);
            addProduct(service, manager, "LP_TINY", 100, 30);
            addProduct(service, manager, "LP_R1", 10_001, 30);
            addProduct(service, manager, "LP_R2", 10_000, 30);
            addProduct(service, manager, "LP_FREE", 0, 30);

            checkQuote(service.quoteCheckout(cashier, firstId, 0), 0, 0, 0, 0, 0, 0, 0,
                    "empty member quote");
            checkQuote(service.quoteCheckout(cashier, null, 0), 0, 0, 0, 0, 0, 0, 0,
                    "empty guest quote");
            fails(() -> service.checkout(cashier, first.id(), PaymentMethod.CASH, 0, true, 0),
                    "empty checkout remains invalid");
            for (Session forbidden : List.of(manager, warehouse, accountant, new Session("forged-token"))) {
                fails(() -> service.quoteCheckout(forbidden, first.id(), 0), "quote requires valid cashier role");
            }
            fails(() -> service.quoteCheckout(null, first.id(), 0), "quote rejects missing session");

            service.addToDraft(cashier, "LP_EARN", 1);
            checkQuote(service.quoteCheckout(cashier, firstId, 0), 1_200_000, 0, 1_200_000,
                    0, 120, 0, 120, "earn from net amount");
            fails(() -> service.quoteCheckout(cashier, first.id(), 1), "cannot spend current bill's future points");
            fails(() -> service.quoteCheckout(cashier, first.id(), -1), "negative redemption");
            fails(() -> service.quoteCheckout(cashier, "MISSING", 0), "unknown customer quote");
            Invoice earned = service.checkout(cashier, firstId, PaymentMethod.CASH, 1_200_000, true);
            check(earned.pointsUsed() == 0 && earned.pointsEarned() == 120
                    && earned.pointsBalanceAfter() == 120 && balance(service, manager, firstId) == 120,
                    "old checkout overload earns points without redeeming");
            service.addToDraft(cashier, "LP_EXACT", 1);
            checkQuote(service.quoteCheckout(cashier, secondId, 0), 10_000, 0, 10_000,
                    0, 1, 0, 1, "exact earning threshold");
            service.checkout(cashier, secondId, PaymentMethod.TRANSFER, 0, true, 0);
            check(balance(service, manager, secondId) == 1 && balance(service, manager, firstId) == 120,
                    "earnings belong only to selected customer");

            service.addToDraft(cashier, "LP_SALE", 1);
            Snapshot before = snapshot(service, manager, cashier);
            byte[] fileBefore = Files.readAllBytes(directory.resolve("minimart.dat"));
            CheckoutQuote quote = service.quoteCheckout(cashier, firstId, 10);
            checkQuote(quote, 25_099, 1_000, 24_099, 10, 2, 120, 112, "redeem and then earn on net");
            check(service.quoteCheckout(cashier, firstId, 10).equals(quote), "repeat quotes are stable");
            fails(() -> service.quoteCheckout(cashier, second.id(), 10), "switching customer revalidates balance");
            fails(() -> service.checkout(cashier, second.id(), PaymentMethod.CASH, 25_099, true, 10),
                    "checkout cannot use another customer's points");
            fails(() -> service.quoteCheckout(cashier, "", 10), "guest cannot redeem");
            checkQuote(service.quoteCheckout(cashier, "", 0), 25_099, 0, 25_099, 0, 0, 0, 0,
                    "guest does not earn points");
            fails(() -> service.checkout(cashier, first.id(), PaymentMethod.CASH, 24_098, true, 10),
                    "cash must cover discounted total");
            fails(() -> service.checkout(cashier, first.id(), PaymentMethod.TRANSFER, 0, false, 10),
                    "failed gateway rejects loyalty transaction");
            check(snapshot(service, manager, cashier).equals(before),
                    "quotes and failed payments preserve all customers, stock, invoices and exact draft");
            check(Arrays.equals(Files.readAllBytes(directory.resolve("minimart.dat")), fileBefore),
                    "quotes and validation failures do not write file storage");
            discounted = service.checkout(cashier, firstId, PaymentMethod.CASH, 25_000, true, 10);
            check(discounted.subtotal() == 25_099 && discounted.discount() == 1_000
                    && discounted.total() == 24_099 && discounted.received() == 25_000
                    && discounted.change() == 901, "cash and change use discounted total");
            check(discounted.pointsUsed() == 10 && discounted.pointsEarned() == 2
                    && discounted.pointsBalanceAfter() == 112, "invoice snapshots redemption and final balance");
            check(balance(service, manager, firstId) == 112 && balance(service, manager, secondId) == 1,
                    "successful redemption keeps customer balances separate");
            check(product(service, manager, "LP_SALE").stock() == 29 && service.draft(cashier).lines().isEmpty(),
                    "successful loyalty checkout also updates stock and clears draft");
            receipt = InvoiceDialog.receiptText(discounted);
            for (long amount : new long[] { 25_099, 1_000, 24_099, 25_000, 901 }) {
                check(receipt.contains(Ui.money(amount)), "receipt includes money amount " + amount);
            }
            check(receipt.contains("Điểm đã dùng: 10"), "receipt shows redeemed points");
            check(receipt.contains("Điểm tích thêm: +2"), "receipt shows points earned on net payment");
            check(receipt.contains("Điểm sau mua: 112"), "receipt shows historical balance after checkout");

            Map<String, Long> revenueBefore = revenue(service, manager);
            service.addToDraft(cashier, "LP_R1", 1);
            service.addToDraft(cashier, "LP_R2", 1);
            Invoice rounded = service.checkout(cashier, firstId, PaymentMethod.TRANSFER, 0, true, 1);
            check(rounded.subtotal() == 20_001 && rounded.discount() == 100 && rounded.total() == 19_901,
                    "multi-product redemption keeps odd-cent totals exact");
            check(rounded.received() == rounded.total() && rounded.change() == 0,
                    "electronic payment records net received amount");
            Map<String, Long> revenueAfter = revenue(service, manager);
            long firstRevenue = revenueAfter.getOrDefault("LP_R1", 0L) - revenueBefore.getOrDefault("LP_R1", 0L);
            long secondRevenue = revenueAfter.getOrDefault("LP_R2", 0L) - revenueBefore.getOrDefault("LP_R2", 0L);
            check(firstRevenue + secondRevenue == rounded.total(), "ranking revenue conserves discounted invoice total");
            check(Math.abs(firstRevenue - 10_001.0 * 19_901 / 20_001) < 1
                    && Math.abs(secondRevenue - 10_000.0 * 19_901 / 20_001) < 1,
                    "ranking distributes redemption proportionally with bounded rounding");

            service.addToDraft(cashier, "LP_TINY", 1);
            fails(() -> service.quoteCheckout(cashier, first.id(), 2), "discount cannot exceed subtotal");
            checkQuote(service.quoteCheckout(cashier, firstId, 1), 100, 100, 0, 1, 0, 112, 111,
                    "full redemption has zero net and no new points");
            Invoice freeFromPoints = service.checkout(cashier, firstId, PaymentMethod.CASH, 0, true, 1);
            check(freeFromPoints.total() == 0 && freeFromPoints.pointsEarned() == 0
                    && freeFromPoints.pointsBalanceAfter() == 111, "zero-cash full redemption commits correctly");
            check(revenue(service, manager).get("LP_TINY") == 0,
                    "fully redeemed sales do not inflate reported revenue");
            service.addToDraft(cashier, "LP_FREE", 1);
            Invoice freeProduct = service.checkout(cashier, firstId, PaymentMethod.TRANSFER, 0, true, 0);
            check(freeProduct.subtotal() == 0 && freeProduct.total() == 0 && freeProduct.pointsEarned() == 0
                    && balance(service, manager, firstId) == 111, "zero-priced sale preserves points without division errors");
            check(revenue(service, manager).get("LP_FREE") == 0, "zero-subtotal ranking is defined");
            service.addToDraft(cashier, "LP_EARN", 1);
            Invoice guest = service.checkout(cashier, "", PaymentMethod.TRANSFER, 0, true, 0);
            check(guest.customerId().isEmpty() && guest.pointsUsed() == 0 && guest.pointsEarned() == 0
                    && guest.pointsBalanceAfter() == 0, "large guest checkout does not earn unassigned points");
            check(balance(service, manager, firstId) == 111 && balance(service, manager, secondId) == 1,
                    "guest purchase leaves all member balances untouched");
            check(earned.pointsBalanceAfter() == 120 && discounted.pointsBalanceAfter() == 112
                    && InvoiceDialog.receiptText(discounted).equals(receipt),
                    "historical balances and receipts stay fixed after later redemptions");
            service.addToDraft(cashier, "LP_SMALL", 1);
            checkQuote(service.quoteCheckout(cashier, firstId, 0), 9_999, 0, 9_999, 0, 0, 111, 111,
                    "below-threshold purchase earns zero points");
            invoiceCount = service.invoices(manager, FIRST, LAST).size();
        }
        try (StoreService service = TestAccounts.open(directory)) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            check(balance(service, manager, firstId) == 111 && balance(service, manager, secondId) == 1,
                    "customer balances survive real file-store restart");
            Invoice restored = service.invoices(manager, FIRST, LAST).stream()
                    .filter(i -> i.id().equals(discounted.id())).findFirst().orElseThrow();
            check(restored.equals(discounted) && InvoiceDialog.receiptText(restored).equals(receipt),
                    "invoice loyalty snapshot and receipt survive restart");
            check(service.invoices(manager, FIRST, LAST).size() == invoiceCount,
                    "restart does not create duplicate paid invoices");
            check(service.draft(cashier).total() == 9_999 && service.draft(cashier).lines().size() == 1,
                    "unpaid draft survives restart without changing points");
            service.discardDraft(cashier);
            check(balance(service, manager, firstId) == 111, "discarding draft leaves points untouched");
        }
    }

    private static void failedTransactions(Path directory) throws Exception {
        ControlledStore store = new ControlledStore(directory, null);
        try (StoreService seeded = TestAccounts.open(store)) { /* obtain independent seed data */ }
        State state = store.persisted.copy();
        state.customers.put("KH001", state.customers.get("KH001").withPoints(100));
        state.customers.put("KH002", state.customers.get("KH002").withPoints(3));
        state.invoices.clear();
        state.drafts.clear();
        state.products.put("LP_TX", new Product("LP_TX", "Hàng giao dịch", "Kiểm thử", "Cái", 25_099, 10, true));
        ControlledStore failing = new ControlledStore(directory, state);
        Invoice paid;
        try (StoreService service = TestAccounts.open(failing)) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            service.addToDraft(cashier, "LP_TX", 1);
            Snapshot before = snapshot(service, manager, cashier);
            State persistedBefore = failing.persisted.copy();
            int writesBefore = failing.saveAttempts;
            CheckoutQuote quote = service.quoteCheckout(cashier, "KH001", 10);
            checkQuote(quote, 25_099, 1_000, 24_099, 10, 2, 100, 92, "failure-fixture quote");
            service.quoteCheckout(cashier, "KH001", 10);
            fails(() -> service.checkout(cashier, "KH001", PaymentMethod.CASH, 24_098, true, 10),
                    "insufficient net cash is rejected before persistence");
            fails(() -> service.checkout(cashier, "KH001", PaymentMethod.TRANSFER, 0, false, 10),
                    "unapproved transfer is rejected before persistence");
            check(failing.saveAttempts == writesBefore && sameState(failing.persisted, persistedBefore),
                    "pure quotes and invalid payments never call StateStore.save");
            check(snapshot(service, manager, cashier).equals(before), "pre-save failures preserve exact service state");
            failing.failNextSave = true;
            fails(() -> service.checkout(cashier, "KH001", PaymentMethod.TRANSFER, 0, true, 10),
                    "database-like save failure rejects checkout");
            check(failing.saveAttempts == writesBefore + 1 && sameState(failing.persisted, persistedBefore),
                    "failed state-store write retains committed snapshot and sequence");
            check(snapshot(service, manager, cashier).equals(before),
                    "failed state-store write rolls back all balances, stock, invoice and exact draft");
            check(service.quoteCheckout(cashier, "KH001", 10).equals(quote), "retry quote matches failed attempt");
            paid = service.checkout(cashier, "KH001", PaymentMethod.TRANSFER, 0, true, 10);
            check(paid.id().equals("HD" + String.format("%06d", persistedBefore.sequence + 1)),
                    "failed transaction does not consume invoice sequence");
            check(balance(service, manager, "KH001") == 92 && balance(service, manager, "KH002") == 3,
                    "retry deducts and awards selected customer's points exactly once");
            check(product(service, manager, "LP_TX").stock() == 9 && service.draft(cashier).lines().isEmpty()
                    && service.invoices(manager, FIRST, LAST).size() == 1, "retry commits one complete sale");
            fails(() -> service.checkout(cashier, "KH001", PaymentMethod.TRANSFER, 0, true, 10),
                    "retry after successful checkout cannot award twice");
            check(balance(service, manager, "KH001") == 92 && failing.saveAttempts == writesBefore + 2,
                    "duplicate attempt performs no additional state-store write");
        }
        try (StoreService service = TestAccounts.open(new ControlledStore(directory, failing.persisted))) {
            Session manager = login(service, "admin");
            check(balance(service, manager, "KH001") == 92 && balance(service, manager, "KH002") == 3,
                    "only successful transaction is restored from committed store snapshot");
            check(service.invoices(manager, FIRST, LAST).equals(List.of(paid)),
                    "restored store contains exactly one loyalty invoice");
        }
    }

    private static void arithmeticBoundaries(Path directory) throws Exception {
        ControlledStore store = new ControlledStore(directory, null);
        try (StoreService seeded = TestAccounts.open(store)) { /* obtain independent seed data */ }
        State state = store.persisted.copy();
        state.invoices.clear();
        state.drafts.clear();
        state.customers.put("KH001", state.customers.get("KH001").withPoints(Long.MAX_VALUE));
        state.customers.put("KH002", state.customers.get("KH002").withPoints(MAX_TOTAL / Loyalty.POINT_VALUE));
        state.products.put("LP_OVERFLOW", new Product("LP_OVERFLOW", "Ngưỡng điểm", "Test", "Cái", 10_000, 2, true));
        state.products.put("LP_PLUS_ONE", new Product("LP_PLUS_ONE", "Vượt tổng", "Test", "Cái", 1, 1, true));
        for (int i = 0; i < 9; i++) {
            String id = "LP_MAX" + i;
            state.products.put(id, new Product(id, "Hàng giới hạn " + i, "Test", "Cái",
                    StoreService.MAX_PRICE, StoreService.MAX_STOCK, true));
        }
        ControlledStore bounded = new ControlledStore(directory, state);
        try (StoreService service = TestAccounts.open(bounded)) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            service.addToDraft(cashier, "LP_OVERFLOW", 1);
            Snapshot before = snapshot(service, manager, cashier);
            fails(() -> service.quoteCheckout(cashier, "KH001", 0), "earning cannot overflow customer's long balance");
            fails(() -> service.checkout(cashier, "KH001", PaymentMethod.CASH, 10_000, true, 0),
                    "overflowing balance cannot commit");
            fails(() -> service.quoteCheckout(cashier, "KH001", Long.MAX_VALUE),
                    "point-to-money multiplication overflow is rejected safely");
            check(snapshot(service, manager, cashier).equals(before), "arithmetic failures preserve complete transaction state");
            checkQuote(service.quoteCheckout(cashier, "KH001", 1), 10_000, 100, 9_900,
                    1, 0, Long.MAX_VALUE, Long.MAX_VALUE - 1, "safe redemption from maximum long balance");
            service.discardDraft(cashier);
            for (int i = 0; i < 9; i++) service.addToDraft(cashier, "LP_MAX" + i, StoreService.MAX_STOCK);
            checkQuote(service.quoteCheckout(cashier, "KH002", 0), MAX_TOTAL, 0, MAX_TOTAL,
                    0, MAX_TOTAL / 10_000, MAX_TOTAL / 100, MAX_TOTAL / 100 + MAX_TOTAL / 10_000,
                    "maximum permitted subtotal remains exact");
            checkQuote(service.quoteCheckout(cashier, "KH002", MAX_TOTAL / 100), MAX_TOTAL, MAX_TOTAL, 0,
                    MAX_TOTAL / 100, 0, MAX_TOTAL / 100, 0, "maximum redemption is exact without overflow");
            Draft maximumDraft = service.draft(cashier);
            fails(() -> service.addToDraft(cashier, "LP_PLUS_ONE", 1), "subtotal beyond global limit is rejected");
            fails(() -> service.checkout(cashier, "KH002", PaymentMethod.CASH, MAX_TOTAL + 1, true, 0),
                    "cash beyond global limit is rejected");
            check(service.draft(cashier).equals(maximumDraft), "limit failures preserve maximum-sized draft");
            Invoice maximum = service.checkout(cashier, "KH002", PaymentMethod.TRANSFER, 0, true, 1);
            check(maximum.subtotal() == MAX_TOTAL && maximum.total() == MAX_TOTAL - 100
                    && maximum.pointsEarned() == (MAX_TOTAL - 100) / 10_000,
                    "maximum permitted sale commits exact points and net total");
            check(revenue(service, manager).values().stream().mapToLong(Long::longValue).sum() == MAX_TOTAL - 100,
                    "report allocation handles large line multiplication without overflow");
        }
    }

    private static Session login(StoreService service, String name) {
        return service.login(name, TestAccounts.password());
    }

    private static void addProduct(StoreService service, Session manager, String id, long price, int stock) {
        service.saveProduct(manager, new Product(id, "Hàng thử " + id, "Kiểm thử", "Cái", price, stock, true), true);
    }

    private static Product product(StoreService service, Session manager, String id) {
        return service.products(manager).stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    private static long balance(StoreService service, Session manager, String id) {
        return service.customers(manager).stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow().points();
    }

    private static Map<String, Long> revenue(StoreService service, Session manager) {
        Map<String, Long> revenue = new HashMap<>();
        for (BestSeller seller : service.bestSellers(manager, FIRST, LAST)) revenue.put(seller.productId(), seller.revenue());
        return revenue;
    }

    private static Snapshot snapshot(StoreService service, Session manager, Session cashier) {
        return new Snapshot(service.customers(manager), service.products(manager), service.draft(cashier),
                service.invoices(manager, FIRST, LAST));
    }

    private record Snapshot(List<Customer> customers, List<Product> products, Draft draft, List<Invoice> invoices) { }

    private static boolean sameState(State left, State right) {
        return left.sequence == right.sequence && left.customers.equals(right.customers)
                && left.products.equals(right.products) && left.drafts.equals(right.drafts)
                && left.invoices.equals(right.invoices) && left.users.equals(right.users)
                && left.suppliers.equals(right.suppliers) && left.receipts.equals(right.receipts)
                && left.checks.equals(right.checks);
    }

    private static void checkQuote(CheckoutQuote quote, long subtotal, long discount, long total,
            long used, long earned, long before, long after, String label) {
        check(quote.subtotal() == subtotal && quote.discount() == discount && quote.total() == total
                && quote.pointsUsed() == used && quote.pointsEarned() == earned
                && quote.pointsBefore() == before && quote.pointsAfter() == after && quote.promotionDiscount() == 0, label);
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        checks++;
    }

    private static void fails(Throwing action, String label) {
        try { action.run(); }
        catch (IllegalArgumentException | IllegalStateException expected) { checks++; return; }
        catch (Exception ex) { throw new AssertionError("Unexpected exception: " + label, ex); }
        throw new AssertionError("Expected rejection: " + label);
    }

    @FunctionalInterface private interface Throwing { void run() throws Exception; }

    /** Models a database transaction that fails before publishing its replacement snapshot. */
    private static final class ControlledStore implements StateStore {
        private final Path directory;
        private State persisted;
        private int saveAttempts;
        private boolean failNextSave;

        private ControlledStore(Path directory, State initial) {
            this.directory = directory;
            persisted = initial == null ? null : initial.copy();
        }

        @Override public State load() { return persisted == null ? null : persisted.copy(); }
        @Override public void save(State state) throws IOException {
            saveAttempts++;
            if (failNextSave) {
                failNextSave = false;
                throw new IOException("Simulated database transaction failure");
            }
            persisted = state.copy();
        }
        @Override public Path directory() { return directory; }
        @Override public String description() { return "Isolated loyalty test transaction store"; }
        @Override public void close() { }
    }
}
