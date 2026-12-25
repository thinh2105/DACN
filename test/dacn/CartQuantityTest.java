package dacn;

import dacn.data.DataStore;
import dacn.data.DataStore.State;
import dacn.data.StateStore;
import dacn.model.Models.*;
import dacn.service.StoreService;
import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;

/** Absolute paid-quantity edits are transactional and never reserve stock or spend points. */
public final class CartQuantityTest {
    private static final LocalDate FIRST = LocalDate.of(2000, 1, 1);
    private static final LocalDate LAST = LocalDate.of(2100, 1, 1);
    private static int checks;

    private CartQuantityTest() { }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("build"));
        Path directory = Files.createTempDirectory(Path.of("build"), "cart-quantity-test-");
        MemoryStore bootstrap = new MemoryStore(directory, null);
        try (StoreService seeded = TestAccounts.open(bootstrap)) { }
        State seed = bootstrap.persisted.copy();
        seed.invoices.clear();
        seed.drafts.clear();
        seed.promotions.clear();
        seed.customers.put("KH001", seed.customers.get("KH001").withPoints(100));
        editingAndPromotions(seed, directory);
        groupedDiscountEdits(seed, directory);
        validationAndPermissions(seed, directory);
        failedWrites(seed, directory);
        totalLimit(seed, directory);
        persistence(directory.resolve("file-store"));
        System.out.println("PASS: " + checks + " cart quantity checks (absolute edits, promotion repricing, "
                + "captured prices, no-op writes, permissions, physical stock, rollback, numeric limits, persistence).");
    }

    private static void editingAndPromotions(State seed, Path directory) throws Exception {
        try (Fixture f = new Fixture(seed, directory)) {
            f.product("CQ_GIFT", 10_000, 20);
            f.product("CQ_OTHER", 1_500, 100);
            f.service.savePromotion(f.manager, gift("KM_CQ", "CQ_GIFT"), true);
            f.service.addToDraft(f.cashier, "CQ_GIFT", 2);
            f.service.addToDraft(f.cashier, "CQ_OTHER", 2);
            State before = f.store.persisted.copy();
            SaleLine other = line(f, "CQ_OTHER");
            int writes = f.store.saveAttempts;
            f.service.setDraftQuantity(f.cashier, "CQ_GIFT", 4);
            checkLine(line(f, "CQ_GIFT"), 4, 2, 6, 10_000, 40_000, "absolute quantity four grants two gifts");
            check(f.store.saveAttempts == writes + 1 && line(f, "CQ_OTHER").equals(other),
                    "quantity update uses one commit and preserves other lines");
            checkUnrelated(before, f.store.persisted, "cart edit leaves stock, points, invoices and sequence unchanged");
            Draft accepted = f.service.draft(f.cashier);
            fails(() -> f.service.setDraftQuantity(f.cashier, "CQ_GIFT", 14),
                    "quantity edit validates all paid and gifted physical units");
            check(f.service.draft(f.cashier).equals(accepted), "gift stock failure keeps exact accepted cart");
            f.service.setDraftQuantity(f.cashier, "CQ_GIFT", 1);
            checkLine(line(f, "CQ_GIFT"), 1, 0, 1, 10_000, 10_000, "decreasing below threshold removes gift");
            Product product = product(f, "CQ_GIFT");
            f.service.saveProduct(f.manager, new Product(product.id(), product.name(), product.category(), product.unit(),
                    20_000, product.stock(), true), false);
            f.service.setDraftQuantity(f.cashier, "CQ_GIFT", 3);
            checkLine(line(f, "CQ_GIFT"), 3, 1, 4, 10_000, 30_000,
                    "quantity changes preserve captured unit price after catalog price edit");
            f.service.savePromotion(f.manager, new Promotion("KM_CQ", "Mua hai giảm năm nghìn", "CQ_GIFT",
                    PromotionType.AMOUNT_OFF, 2, 0, 5_000, LocalDate.now().minusDays(1), LocalDate.now().plusDays(1), true), false);
            check(line(f, "CQ_GIFT").total() == 25_000, "draft read reflects current promotion before quantity edit");
            writes = f.store.saveAttempts;
            f.service.setDraftQuantity(f.cashier, "CQ_GIFT", 3);
            SaleLine persisted = f.store.persisted.drafts.get("NV002").lines().stream()
                    .filter(l -> l.productId().equals("CQ_GIFT")).findFirst().orElseThrow();
            check(f.store.saveAttempts == writes + 1 && persisted.giftQuantity() == 0
                    && persisted.promotionDiscount() == 5_000 && persisted.total() == 25_000,
                    "unchanged paid quantity still persists a newly repriced promotion snapshot");
            State stable = f.store.persisted.copy();
            writes = f.store.saveAttempts;
            f.service.setDraftQuantity(f.cashier, "CQ_GIFT", 3);
            check(f.store.saveAttempts == writes && sameState(f.store.persisted, stable),
                    "exact unchanged quantity and priced snapshot perform zero writes");
            f.service.setDraftQuantity(f.cashier, "CQ_GIFT", 0);
            check(f.service.draft(f.cashier).lines().equals(List.of(other)), "zero removes only selected product");
            f.service.setDraftQuantity(f.cashier, "CQ_OTHER", 0);
            check(f.service.draft(f.cashier).lines().isEmpty() && !f.store.persisted.drafts.containsKey("NV002"),
                    "removing last line deletes empty persisted draft");
            check(f.store.persisted.customers.equals(before.customers) && f.store.persisted.invoices.equals(before.invoices),
                    "all draft edits leave customer balances and paid invoices untouched");
        }
    }

    private static void validationAndPermissions(State seed, Path directory) throws Exception {
        try (Fixture f = new Fixture(seed, directory)) {
            f.product("CQ_VALID", 1_000, 5);
            f.service.addToDraft(f.cashier, "CQ_VALID", 2);
            State before = f.store.persisted.copy();
            int writes = f.store.saveAttempts;
            for (Session denied : List.of(f.manager, f.warehouse, f.accountant, new Session("forged-token"))) {
                fails(() -> f.service.setDraftQuantity(denied, "CQ_VALID", 3), "quantity editing requires valid cashier role");
            }
            fails(() -> f.service.setDraftQuantity(null, "CQ_VALID", 3), "missing session cannot edit cart");
            fails(() -> f.service.setDraftQuantity(f.cashier, "CQ_VALID", -1), "negative paid quantity");
            fails(() -> f.service.setDraftQuantity(f.cashier, "CQ_VALID", StoreService.MAX_STOCK + 1), "quantity above limit");
            fails(() -> f.service.setDraftQuantity(f.cashier, "CQ_VALID", 6), "quantity exceeds current stock");
            fails(() -> f.service.setDraftQuantity(f.cashier, "SP003", 1), "existing product absent from cart cannot be edited");
            fails(() -> f.service.setDraftQuantity(f.cashier, "SP003", 0), "zero does not silently ignore missing cart line");
            fails(() -> f.service.setDraftQuantity(f.cashier, "MISSING", 0), "missing product cannot be removed as cart line");
            check(f.store.saveAttempts == writes && sameState(f.store.persisted, before),
                    "all rejected edits preserve exact state and never call persistence");
        }
        State inactive = seed.copy();
        Product disabled = new Product("CQ_DISABLED", "Hàng đã ngừng bán", "Test", "Cái", 100, 10, false);
        inactive.products.put(disabled.id(), disabled);
        inactive.drafts.put("NV002", new Draft("NV002", "KH001",
                List.of(new SaleLine(disabled.id(), disabled.name(), disabled.unit(), disabled.price(), 1))));
        try (Fixture f = new Fixture(inactive, directory)) {
            fails(() -> f.service.setDraftQuantity(f.cashier, disabled.id(), 2), "inactive product cannot receive positive cart quantity");
            check(f.service.draft(f.cashier).customerId().equals("KH001"), "rejected edit retains draft customer selection");
            f.service.setDraftQuantity(f.cashier, disabled.id(), 0);
            check(f.service.draft(f.cashier).lines().isEmpty(), "zero can remove stale inactive product safely");
        }
    }

    private static void groupedDiscountEdits(State seed, Path directory) throws Exception {
        try (Fixture f = new Fixture(seed, directory)) {
            f.product("CQ_AMOUNT", 50_000, 100);
            f.service.savePromotion(f.manager, new Promotion("KM_CQ_AMOUNT", "Mua ba giảm 25.000đ", "CQ_AMOUNT",
                    PromotionType.AMOUNT_OFF, 3, 0, 25_000, LocalDate.now().minusDays(1), LocalDate.now().plusDays(1), true), true);
            f.service.addToDraft(f.cashier, "CQ_AMOUNT", 1);
            f.service.setDraftQuantity(f.cashier, "CQ_AMOUNT", 7);
            SaleLine seven = line(f, "CQ_AMOUNT");
            check(seven.quantity() == 7 && seven.promotionDiscount() == 50_000 && seven.total() == 300_000,
                    "absolute edit applies two fixed-discount groups and leaves the seventh unit at full price");
            f.service.setDraftQuantity(f.cashier, "CQ_AMOUNT", 2);
            check(line(f, "CQ_AMOUNT").promotionDiscount() == 0 && line(f, "CQ_AMOUNT").total() == 100_000,
                    "reducing below a complete amount-discount group removes the reduction");
            f.service.setDraftQuantity(f.cashier, "CQ_AMOUNT", 6);
            check(line(f, "CQ_AMOUNT").promotionDiscount() == 50_000 && line(f, "CQ_AMOUNT").total() == 250_000,
                    "absolute edit restores two full fixed-discount groups");
            f.service.savePromotion(f.manager, new Promotion("KM_CQ_AMOUNT", "Mua ba giảm 25%", "CQ_AMOUNT",
                    PromotionType.PERCENT_OFF, 3, 0, 25, LocalDate.now().minusDays(1), LocalDate.now().plusDays(1), true), false);
            f.service.setDraftQuantity(f.cashier, "CQ_AMOUNT", 7);
            check(line(f, "CQ_AMOUNT").promotionDiscount() == 75_000 && line(f, "CQ_AMOUNT").total() == 275_000,
                    "absolute edit also reprices percentage groups with an undiscounted remainder");
            check(product(f, "CQ_AMOUNT").stock() == 100 && f.service.customers(f.manager).get(0).points() == 100,
                    "discount repricing leaves inventory and member balance untouched");
        }
    }

    private static void failedWrites(State seed, Path directory) throws Exception {
        try (Fixture f = new Fixture(seed, directory)) {
            f.product("CQ_TX", 10_000, 20);
            f.service.savePromotion(f.manager, gift("KM_CQ_TX", "CQ_TX"), true);
            f.service.addToDraft(f.cashier, "CQ_TX", 2);
            Draft before = f.service.draft(f.cashier);
            State committed = f.store.persisted.copy();
            int writes = f.store.saveAttempts;
            f.store.failNextSave = true;
            fails(() -> f.service.setDraftQuantity(f.cashier, "CQ_TX", 4), "failed state-store write rejects quantity increase");
            check(f.store.saveAttempts == writes + 1 && sameState(f.store.persisted, committed)
                    && f.service.draft(f.cashier).equals(before), "failed increase retains exact gift cart and committed snapshot");
            f.service.setDraftQuantity(f.cashier, "CQ_TX", 4);
            checkLine(line(f, "CQ_TX"), 4, 2, 6, 10_000, 40_000, "quantity retry applies absolute value once");
            State after = f.store.persisted.copy();
            Draft draftAfter = f.service.draft(f.cashier);
            f.store.failNextSave = true;
            fails(() -> f.service.setDraftQuantity(f.cashier, "CQ_TX", 0), "failed state-store write rejects last-line deletion");
            check(sameState(f.store.persisted, after) && f.service.draft(f.cashier).equals(draftAfter),
                    "failed removal keeps complete original draft");
            f.service.setDraftQuantity(f.cashier, "CQ_TX", 0);
            check(f.service.draft(f.cashier).lines().isEmpty() && !f.store.persisted.drafts.containsKey("NV002"),
                    "removal retry commits once and clears persisted draft");
            checkUnrelated(committed, f.store.persisted, "failed and retried edits never consume stock, points or invoice IDs");
        }
    }

    private static void totalLimit(State seed, Path directory) throws Exception {
        State bounded = seed.copy();
        List<SaleLine> lines = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            String id = "CQ_MAX" + i;
            Product product = new Product(id, "Hàng giới hạn " + i, "Test", "Cái", StoreService.MAX_PRICE,
                    StoreService.MAX_STOCK, true);
            bounded.products.put(id, product);
            lines.add(new SaleLine(id, product.name(), product.unit(), product.price(),
                    i == 8 ? StoreService.MAX_STOCK - 1 : StoreService.MAX_STOCK));
        }
        bounded.products.put("CQ_ONE", new Product("CQ_ONE", "Một đồng", "Test", "Cái", 1, 1, true));
        lines.add(new SaleLine("CQ_ONE", "Một đồng", "Cái", 1, 1));
        bounded.drafts.put("NV002", new Draft("NV002", "KH001", lines));
        try (Fixture f = new Fixture(bounded, directory)) {
            Draft before = f.service.draft(f.cashier);
            int writes = f.store.saveAttempts;
            fails(() -> f.service.setDraftQuantity(f.cashier, "CQ_MAX8", StoreService.MAX_STOCK),
                    "quantity update rechecks total including every other cart line");
            check(f.store.saveAttempts == writes && f.service.draft(f.cashier).equals(before),
                    "one-dong total overflow preserves complete cart");
            f.service.setDraftQuantity(f.cashier, "CQ_ONE", 0);
            f.service.setDraftQuantity(f.cashier, "CQ_MAX8", StoreService.MAX_STOCK);
            check(f.service.draft(f.cashier).total() == StoreService.MAX_TOTAL,
                    "exact maximum total is accepted after removing extra one-dong line");
            check(f.service.draft(f.cashier).customerId().equals("KH001"), "successful edits preserve draft customer ID");
        }
    }

    private static void persistence(Path directory) throws Exception {
        int originalInvoiceCount;
        try (StoreService service = TestAccounts.open(directory)) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            originalInvoiceCount = service.invoices(manager, FIRST, LAST).size();
            service.saveProduct(manager, new Product("CQ_FILE", "Hàng lưu giỏ", "Test", "Cái", 1_000, 50, true), true);
            service.savePromotion(manager, gift("KM_CQ_FILE", "CQ_FILE"), true);
            service.addToDraft(cashier, "CQ_FILE", 2);
            service.setDraftQuantity(cashier, "CQ_FILE", 5);
        }
        try (StoreService service = TestAccounts.open(directory)) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            SaleLine restored = service.draft(cashier).lines().get(0);
            checkLine(restored, 5, 2, 7, 1_000, 5_000, "changed quantity and gift pricing survive file restart");
            Product current = service.products(manager).stream().filter(p -> p.id().equals("CQ_FILE")).findFirst().orElseThrow();
            service.saveProduct(manager, new Product(current.id(), current.name(), current.category(), current.unit(),
                    2_000, current.stock(), true), false);
            service.setDraftQuantity(cashier, "CQ_FILE", 3);
            check(service.draft(cashier).lines().get(0).price() == 1_000 && service.draft(cashier).total() == 3_000,
                    "post-restart quantity edit preserves original captured price");
            service.setDraftQuantity(cashier, "CQ_FILE", 0);
        }
        try (DataStore store = new DataStore(directory)) {
            State persisted = store.load();
            check(!persisted.drafts.containsKey("NV002"), "last-line removal survives file restart");
            check(persisted.products.get("CQ_FILE").stock() == 50 && persisted.invoices.size() == originalInvoiceCount,
                    "quantity edits and restarts never create sales or deduct physical stock");
        }
    }

    private static Promotion gift(String id, String product) {
        return new Promotion(id, "Mua hai tặng một", product, PromotionType.BUY_X_GET_Y, 2, 1, 0,
                LocalDate.now().minusDays(1), LocalDate.now().plusDays(1), true);
    }

    private static SaleLine line(Fixture f, String id) {
        return f.service.draft(f.cashier).lines().stream().filter(l -> l.productId().equals(id)).findFirst().orElseThrow();
    }

    private static Product product(Fixture f, String id) {
        return f.service.products(f.manager).stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    private static void checkLine(SaleLine line, int paid, int gifts, int delivered, long price, long total, String label) {
        check(line.quantity() == paid && line.giftQuantity() == gifts && line.deliveredQuantity() == delivered
                && line.price() == price && line.total() == total, label);
    }

    private static void checkUnrelated(State before, State after, String label) {
        check(before.sequence == after.sequence && before.products.equals(after.products)
                && before.customers.equals(after.customers) && before.invoices.equals(after.invoices)
                && before.promotions.equals(after.promotions) && before.users.equals(after.users)
                && before.suppliers.equals(after.suppliers) && before.receipts.equals(after.receipts)
                && before.checks.equals(after.checks), label);
    }

    private static boolean sameState(State before, State after) {
        return before.sequence == after.sequence && before.products.equals(after.products)
                && before.customers.equals(after.customers) && before.drafts.equals(after.drafts)
                && before.invoices.equals(after.invoices) && before.promotions.equals(after.promotions)
                && before.users.equals(after.users) && before.suppliers.equals(after.suppliers)
                && before.receipts.equals(after.receipts) && before.checks.equals(after.checks);
    }

    private static Session login(StoreService service, String username) {
        return service.login(username, TestAccounts.password());
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        checks++;
    }

    private static void fails(Runnable action, String label) {
        try { action.run(); }
        catch (IllegalArgumentException | IllegalStateException expected) { checks++; return; }
        throw new AssertionError("Expected rejection: " + label);
    }

    private static final class Fixture implements AutoCloseable {
        private final MemoryStore store;
        private final StoreService service;
        private final Session manager;
        private final Session cashier;
        private final Session warehouse;
        private final Session accountant;

        private Fixture(State state, Path directory) throws IOException {
            store = new MemoryStore(directory, state);
            service = TestAccounts.open(store);
            manager = login(service, "admin"); cashier = login(service, "banhang");
            warehouse = login(service, "kho"); accountant = login(service, "ketoan");
        }
        private void product(String id, long price, int stock) {
            service.saveProduct(manager, new Product(id, "Hàng thử " + id, "Test", "Cái", price, stock, true), true);
        }
        @Override public void close() throws IOException { service.close(); }
    }

    private static final class MemoryStore implements StateStore {
        private final Path directory;
        private State persisted;
        private int saveAttempts;
        private boolean failNextSave;
        private MemoryStore(Path directory, State initial) {
            this.directory = directory;
            persisted = initial == null ? null : initial.copy();
        }
        @Override public State load() { return persisted == null ? null : persisted.copy(); }
        @Override public void save(State state) throws IOException {
            saveAttempts++;
            if (failNextSave) { failNextSave = false; throw new IOException("Simulated quantity transaction failure"); }
            persisted = state.copy();
        }
        @Override public Path directory() { return directory; }
        @Override public String description() { return "Isolated cart quantity fixture"; }
        @Override public void close() { }
    }
}
