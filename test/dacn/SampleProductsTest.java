package dacn;

import dacn.data.DataStore;
import dacn.data.DataStore.State;
import dacn.data.SampleProducts;
import dacn.data.StateStore;
import dacn.model.Models.*;
import dacn.service.StoreService;
import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;

/** Checks additive catalog updates against isolated snapshots, never the real database. */
public final class SampleProductsTest {
    private static final LocalDate FIRST = LocalDate.of(2000, 1, 1);
    private static final LocalDate LAST = LocalDate.of(2100, 1, 1);
    private static int checks;

    private SampleProductsTest() { }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("build"));
        Path directory = Files.createTempDirectory(Path.of("build"), "sample-products-test-");
        catalogContract();
        State seeded = freshStore(directory.resolve("fresh"));
        State legacy = legacyFixture(seeded);
        transactionalImport(directory.resolve("transaction-store"), legacy);
        fileImport(directory.resolve("legacy-file-store"), legacy);
        System.out.println("PASS: " + checks + " sample-product checks (catalog, fresh seed, preservation, "
                + "idempotency, permissions, atomic rollback, retry, file persistence).");
    }

    private static void catalogContract() {
        List<Product> catalog = SampleProducts.additional();
        check(catalog.size() == 484, "catalog adds 484 products");
        Set<String> ids = new HashSet<>();
        boolean valid = true;
        for (Product product : catalog) {
            valid &= product != null && product.id() != null && ids.add(product.id())
                    && validText(product.name()) && validText(product.category()) && validText(product.unit())
                    && product.price() >= 0 && product.price() <= StoreService.MAX_PRICE
                    && product.stock() >= 0 && product.stock() <= StoreService.MAX_STOCK && product.active();
        }
        check(valid, "sample entries have unique IDs, valid fields, bounded prices and stock");
        Set<String> expected = new HashSet<>();
        for (int i = 17; i <= 500; i++) expected.add(String.format("SP%03d", i));
        check(ids.equals(expected), "additional IDs cover SP017 through SP500 exactly");
        check(catalog.stream().map(Product::name).distinct().count() == catalog.size(), "catalog product names remain distinct");
        check(catalog.stream().anyMatch(p -> p.name().matches(".*[À-ỹĐđ].*")),
                "catalog retains Vietnamese diacritics");
        try {
            catalog.add(catalog.get(0));
            throw new AssertionError("catalog must be immutable");
        } catch (UnsupportedOperationException expectedImmutable) {
            checks++;
        }
        check(SampleProducts.additional().size() == 484, "repeated catalog access is stable");
    }

    private static boolean validText(String text) {
        return text != null && !text.isBlank() && text.length() <= 200
                && text.codePoints().noneMatch(Character::isISOControl);
    }

    private static State freshStore(Path directory) throws Exception {
        try (StoreService service = TestAccounts.open(directory)) {
            Session manager = login(service, "admin");
            List<Product> products = service.products(manager);
            check(products.size() == 500, "new file store starts with 500 products");
            check(product(products, "SP003").stock() == 96, "original SP003 stock remains 96");
            check(product(products, "SP003").name().equals("Nước suối Lavie 500ml"),
                    "original product details remain intact");
            check(products.stream().map(Product::id).distinct().count() == 500,
                    "fresh seed does not duplicate any product code");
            check(products.contains(SampleProducts.additional().get(0))
                    && products.contains(SampleProducts.additional().get(483)),
                    "new seed includes additional catalog endpoints");
            check(service.addSampleProducts(manager) == 0, "fresh seed needs no second import");
        }
        try (DataStore store = new DataStore(directory)) {
            State saved = store.load();
            check(saved != null && saved.products.size() == 500, "complete fresh catalog persists to disk");
            return saved.copy();
        }
    }

    private static State legacyFixture(State seeded) {
        State legacy = seeded.copy();
        for (Product product : SampleProducts.additional()) legacy.products.remove(product.id());
        legacy.products.put("SP017", new Product("SP017", "Tên do người dùng sửa", "Nhóm riêng", "Thùng",
                123_456, 17, false));
        Customer member = legacy.customers.get("KH001");
        legacy.customers.put(member.id(), member.withPoints(47));
        Product water = legacy.products.get("SP003");
        legacy.drafts.put("NV002", new Draft("NV002", member.id(),
                List.of(new SaleLine(water.id(), water.name(), water.unit(), water.price(), 2))));
        legacy.promotions.put("KM_KEEP", new Promotion("KM_KEEP", "Chương trình cần giữ", water.id(),
                PromotionType.AMOUNT_OFF, 3, 0, 500, LocalDate.now(), LocalDate.now().plusDays(30), false));
        legacy.sequence = 987_654_321;
        check(legacy.products.size() == 17 && !legacy.invoices.isEmpty()
                && !legacy.drafts.isEmpty() && legacy.customers.get("KH001").points() == 47,
                "legacy fixture includes edited catalog item, invoice history, member points and pending draft");
        return legacy;
    }

    private static void transactionalImport(Path directory, State legacy) throws Exception {
        ControlledStore store = new ControlledStore(directory, legacy);
        try (StoreService service = TestAccounts.open(store)) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            Session warehouse = login(service, "kho");
            Session accountant = login(service, "ketoan");
            Snapshot before = snapshot(service, manager, cashier);
            check(before.products().size() == 17 && store.saveAttempts == 0,
                    "loading existing data does not implicitly import the catalog");
            for (Session forbidden : List.of(cashier, warehouse, accountant, new Session("forged-token"))) {
                fails(() -> service.addSampleProducts(forbidden), "sample import requires manager permission");
            }
            fails(() -> service.addSampleProducts(null), "sample import rejects missing session");
            check(store.saveAttempts == 0 && snapshot(service, manager, cashier).equals(before)
                    && sameState(store.persisted, legacy), "unauthorized imports perform no mutation or write");

            store.failNextSave = true;
            try {
                service.addSampleProducts(manager);
                throw new AssertionError("failed state-store write must reject sample import");
            } catch (IllegalStateException expected) {
                check(expected.getCause() instanceof IOException, "storage failure is surfaced as transaction failure");
            }
            check(store.saveAttempts == 1, "failed import attempts only one store transaction");
            check(snapshot(service, manager, cashier).equals(before),
                    "failed import publishes none of its additional products in service state");
            check(sameState(store.persisted, legacy), "failed import retains exact committed snapshot");

            int added = service.addSampleProducts(manager);
            check(added == 483, "retry adds only 483 missing sample IDs");
            check(store.saveAttempts == 2, "successful import writes the complete batch once");
            check(service.products(manager).size() == 500, "successful legacy import reaches 500 products");
            checkExistingPreserved(legacy, store.persisted);
            checkMissingAdded(legacy, store.persisted);
            check(snapshot(service, manager, cashier).customers().equals(before.customers())
                    && snapshot(service, manager, cashier).invoices().equals(before.invoices())
                    && service.draft(cashier).equals(before.draft()),
                    "live member points, invoice history and exact pending draft survive import");

            State after = store.persisted.copy();
            Snapshot observedAfter = snapshot(service, manager, cashier);
            check(service.addSampleProducts(manager) == 0, "repeated sample import returns zero");
            check(service.addSampleProducts(manager) == 0, "repeated sample import remains idempotent");
            check(store.saveAttempts == 2 && sameState(store.persisted, after)
                    && snapshot(service, manager, cashier).equals(observedAfter),
                    "fully populated catalog skips saving and preserves all state");
        }
    }

    private static void fileImport(Path directory, State legacy) throws Exception {
        try (DataStore store = new DataStore(directory)) { store.save(legacy); }
        State imported;
        try (StoreService service = TestAccounts.open(directory)) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            Snapshot before = snapshot(service, manager, cashier);
            check(before.products().size() == 17, "opening old file store preserves its original catalog");
            check(service.addSampleProducts(manager) == 483, "explicit file-store import adds missing products");
            check(service.products(manager).size() == 500, "file-store import includes all 500 product IDs");
            byte[] bytes = Files.readAllBytes(directory.resolve("minimart.dat"));
            check(service.addSampleProducts(manager) == 0
                    && Arrays.equals(Files.readAllBytes(directory.resolve("minimart.dat")), bytes),
                    "idempotent file import leaves persisted snapshot bytes unchanged");
        }
        try (DataStore store = new DataStore(directory)) {
            imported = store.load();
            checkExistingPreserved(legacy, imported);
            checkMissingAdded(legacy, imported);
        }
        try (StoreService service = TestAccounts.open(directory)) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            check(service.products(manager).size() == 500, "imported catalog survives real file-store restart");
            check(product(service.products(manager), "SP017").equals(legacy.products.get("SP017")),
                    "edited inactive catalog entry survives import and restart exactly");
            check(service.customers(manager).stream().anyMatch(c -> c.id().equals("KH001") && c.points() == 47)
                    && service.draft(cashier).equals(legacy.drafts.get("NV002")),
                    "member points and pending draft survive restart unchanged");
            check(service.invoices(manager, FIRST, LAST).size() == legacy.invoices.size(),
                    "sample import creates no artificial sales history");
            check(service.addSampleProducts(manager) == 0, "import remains idempotent after restart");
        }
        try (DataStore store = new DataStore(directory)) {
            check(sameState(store.load(), imported), "restart and repeated import leave every persisted map unchanged");
        }
    }

    private static void checkExistingPreserved(State before, State after) {
        check(before.products.entrySet().stream().allMatch(e -> e.getValue().equals(after.products.get(e.getKey()))),
                "all existing product names, prices, stock and active flags are preserved exactly");
        check(after.products.get("SP017").equals(before.products.get("SP017")),
                "sample ID collision preserves manually edited inactive product");
        check(before.sequence == after.sequence && before.customers.equals(after.customers)
                && before.users.equals(after.users) && before.suppliers.equals(after.suppliers)
                && before.invoices.equals(after.invoices) && before.drafts.equals(after.drafts)
                && before.receipts.equals(after.receipts) && before.checks.equals(after.checks)
                && before.promotions.equals(after.promotions),
                "import preserves sequence, points, accounts, contacts, sales, drafts and stock history");
    }

    private static void checkMissingAdded(State before, State after) {
        Set<String> expected = new HashSet<>(before.products.keySet());
        boolean matches = true;
        for (Product sample : SampleProducts.additional()) {
            expected.add(sample.id());
            if (!before.products.containsKey(sample.id())) matches &= sample.equals(after.products.get(sample.id()));
        }
        check(matches && after.products.keySet().equals(expected),
                "import adds only the missing catalog entries with complete sample data");
    }

    private static Snapshot snapshot(StoreService service, Session manager, Session cashier) {
        return new Snapshot(service.products(manager), service.customers(manager), service.draft(cashier),
                service.invoices(manager, FIRST, LAST), service.promotions(manager));
    }

    private record Snapshot(List<Product> products, List<Customer> customers, Draft draft, List<Invoice> invoices,
                            List<Promotion> promotions) { }

    private static Session login(StoreService service, String name) {
        return service.login(name, TestAccounts.password());
    }

    private static Product product(List<Product> products, String id) {
        return products.stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    private static boolean sameState(State left, State right) {
        return left != null && right != null && left.sequence == right.sequence
                && left.products.equals(right.products) && left.customers.equals(right.customers)
                && left.users.equals(right.users) && left.suppliers.equals(right.suppliers)
                && left.invoices.equals(right.invoices) && left.drafts.equals(right.drafts)
                && left.receipts.equals(right.receipts) && left.checks.equals(right.checks)
                && left.promotions.equals(right.promotions);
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

    private static final class ControlledStore implements StateStore {
        private final Path directory;
        private State persisted;
        private int saveAttempts;
        private boolean failNextSave;

        private ControlledStore(Path directory, State initial) {
            this.directory = directory;
            persisted = initial.copy();
        }

        @Override public State load() { return persisted.copy(); }
        @Override public void save(State state) throws IOException {
            saveAttempts++;
            if (failNextSave) {
                failNextSave = false;
                throw new IOException("Simulated sample import transaction failure");
            }
            persisted = state.copy();
        }
        @Override public Path directory() { return directory; }
        @Override public String description() { return "Isolated sample import transaction store"; }
        @Override public void close() { }
    }
}
