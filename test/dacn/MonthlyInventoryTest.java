package dacn;

import dacn.data.DataStore;
import dacn.data.DataStore.State;
import dacn.data.StateStore;
import dacn.model.Models.*;
import dacn.service.StoreService;
import dacn.service.StoreService.InventoryCountInput;
import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Complete monthly counts use explicit actuals and publish stock changes only after one successful save. */
public final class MonthlyInventoryTest {
    private static int checks;
    private MonthlyInventoryTest() { }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("build"));
        Path directory = Files.createTempDirectory(Path.of("build"), "monthly-inventory-");
        MemoryStore bootstrap = new MemoryStore(directory, null);
        try (StoreService seed = TestAccounts.open(bootstrap)) { }
        State initial = bootstrap.persisted.copy();
        initial.products.clear(); initial.invoices.clear(); initial.drafts.clear();
        initial.promotions.clear(); initial.receipts.clear(); initial.checks.clear(); initial.inventoryCycles.clear();
        initial.products.put("INV_A", new Product("INV_A", "Hàng A", "Nhóm A", "Hộp", 1_000, 10, true));
        initial.products.put("INV_B", new Product("INV_B", "Hàng B", "Nhóm B", "Gói", 2_500, 4, true));
        initial.products.put("INV_ZERO", new Product("INV_ZERO", "Hàng ngừng bán hết kho", "Nhóm A", "Cái", 500, 0, false));
        summariesAndCompletion(initial, directory);
        staleCountsAndNewProducts(initial, directory);
        permissionsAndBounds(initial, directory);
        rollbackAndRetry(initial, directory);
        monthRules(initial, directory);
        filePersistence(initial, directory.resolve("file"));
        System.out.println("PASS: " + checks + " monthly inventory checks (explicit counts, shortage/overage, "
                + "new products, stale stock, roles, monthly due rules, atomic completion, history and persistence).");
    }

    private static void summariesAndCompletion(State initial, Path directory) throws Exception {
        try (Fixture f = new Fixture(initial, directory)) {
            check(f.service.monthlyInventoryDue(f.warehouse), "monthly inventory is due before a completion this month");
            InventoryCycle cycle = f.service.startInventoryCycle(f.warehouse);
            String id = cycle.id();
            check(cycle.period().equals(YearMonth.now().toString()) && !cycle.completed() && cycle.startedAt() != null,
                    "new cycle records the current month and remains open");
            check(cycle.lines().size() == 3 && cycle.lines().stream().noneMatch(InventoryCountLine::counted),
                    "all current products start explicitly uncounted");
            check(line(cycle, "INV_ZERO").expected() == 0 && line(cycle, "INV_ZERO").actual() == null,
                    "inactive zero-stock products are included and not silently counted");
            check(f.service.startInventoryCycle(f.warehouse).id().equals(id)
                    && f.service.inventoryCycles(f.manager).size() == 1, "starting again resumes the existing open cycle");
            InventorySummary empty = f.service.summaryInventoryCycle(f.manager, id);
            check(empty.totalProducts() == 3 && empty.countedProducts() == 0 && empty.changedProducts() == 0,
                    "uncounted summary tracks progress without inventing discrepancies");
            f.service.recordInventoryCount(f.warehouse, id, "INV_A", 10, 8, "Thiếu hai hộp");
            InventoryCycle two = f.service.recordInventoryCount(f.warehouse, id, "INV_B", 4, 7, "Dư ba gói");
            InventoryCountLine counted = line(two, "INV_A");
            check(counted.counted() && counted.actual() == 8 && counted.expected() == 10 && counted.difference() == -2
                    && counted.valueDifference() == -2_000 && counted.countedAt() != null
                    && !counted.countedBy().isBlank() && counted.note().equals("Thiếu hai hộp"),
                    "count line retains expected stock, actual, discrepancy, staff, timestamp and note");
            InventorySummary partial = f.service.summaryInventoryCycle(f.warehouse, id);
            check(partial.totalProducts() == 3 && partial.countedProducts() == 2 && partial.changedProducts() == 2,
                    "summary counts touched products and discrepancy products separately");
            check(partial.shortageUnits() == 2 && partial.overageUnits() == 3
                    && partial.shortageValue() == 2_000 && partial.overageValue() == 7_500,
                    "shortage and overage units and values never cancel each other");
            check(stock(f, "INV_A") == 10 && stock(f, "INV_B") == 4 && f.service.stockChecks(f.warehouse).isEmpty(),
                    "saving actual counts does not adjust stock or create stock checks before completion");
            fails(() -> f.service.finishInventoryCycle(f.warehouse, id, true), "uncounted zero-stock product prevents completion");
            InventoryCycle all = f.service.recordInventoryCount(f.warehouse, id, "INV_ZERO", 0, 0, "Đã đếm không còn hàng");
            check(line(all, "INV_ZERO").counted() && line(all, "INV_ZERO").actual() == 0,
                    "explicit actual zero is distinct from an uncounted null actual");
            fails(() -> f.service.finishInventoryCycle(f.warehouse, id, false), "discrepancies require adjustment confirmation");
            check(!f.service.inventoryCycle(f.manager, id).completed() && stock(f, "INV_A") == 10,
                    "refusing adjustments keeps the cycle open and stock unchanged");
            InventoryCycle completed = f.service.finishInventoryCycle(f.warehouse, id, true);
            check(completed.completed() && completed.completedAt() != null && !completed.completedBy().isBlank(),
                    "completion stores its actor and timestamp");
            check(stock(f, "INV_A") == 8 && stock(f, "INV_B") == 7 && stock(f, "INV_ZERO") == 0,
                    "completion applies all counted actuals together");
            check(f.service.stockChecks(f.warehouse).size() == 2, "only the two changed products receive stock-check history");
            InventorySummary result = f.service.summaryInventoryCycle(f.manager, id);
            check(result.countedProducts() == 3 && result.shortageUnits() == 2 && result.overageUnits() == 3,
                    "completed summaries use frozen baselines after stock is adjusted");
            check(f.service.inventoryCycle(f.manager, id).equals(completed), "completed cycle snapshots are stable on read");
            check(!f.service.monthlyInventoryDue(f.warehouse), "completion satisfies this month's reminder");
            fails(() -> f.service.startInventoryCycle(f.warehouse), "a second cycle cannot start after this month is complete");
            check(!f.service.canStartInventoryCycle(f.warehouse) && f.service.canStartInventoryCycle(f.manager),
                    "after monthly completion only management can open a new cycle");
            InventoryCycle extra = f.service.startInventoryCycle(f.manager);
            check(!extra.id().equals(id) && extra.period().equals(completed.period())
                            && extra.lines().stream().noneMatch(InventoryCountLine::counted)
                            && f.service.inventoryCycle(f.manager, id).equals(completed),
                    "management can start a fresh cycle in the same month while preserving the closed report");
            check(f.service.startInventoryCycle(f.manager).id().equals(extra.id()) && f.service.canStartInventoryCycle(f.warehouse)
                            && f.service.startInventoryCycle(f.warehouse).id().equals(extra.id())
                            && f.service.inventoryCycles(f.manager).size() == 2,
                    "management and warehouse staff resume the same extra cycle");
            fails(() -> f.service.recordInventoryCount(f.warehouse, id, "INV_A", 8, 8, ""), "completed count cannot be edited");
            fails(() -> f.service.finishInventoryCycle(f.warehouse, id, true), "completed cycle cannot adjust inventory twice");
        }
    }

    private static void staleCountsAndNewProducts(State initial, Path directory) throws Exception {
        try (Fixture f = new Fixture(initial, directory)) {
            String id = f.service.startInventoryCycle(f.warehouse).id();
            changeStock(f, "INV_A", 9);
            fails(() -> f.service.recordInventoryCount(f.warehouse, id, "INV_A", 10, 8, "Số cũ"),
                    "stock changed since the displayed expected quantity must be refreshed before counting");
            check(line(f.service.inventoryCycle(f.warehouse, id), "INV_A").expected() == 9,
                    "uncounted lines expose current stock after refresh");
            f.service.recordInventoryCount(f.warehouse, id, "INV_A", 9, 8, "Đã đếm lại");
            f.service.recordInventoryCount(f.warehouse, id, "INV_B", 4, 4, "");
            f.service.recordInventoryCount(f.warehouse, id, "INV_ZERO", 0, 0, "");
            changeStock(f, "INV_A", 7);
            check(line(f.service.inventoryCycle(f.warehouse, id), "INV_A").expected() == 9,
                    "counted expected quantity stays frozen when real stock changes");
            fails(() -> f.service.finishInventoryCycle(f.warehouse, id, true), "stale counted baseline prevents final stock overwrite");
            f.service.recordInventoryCount(f.warehouse, id, "INV_A", 7, 6, "Đếm lại theo tồn mới");
            check(line(f.service.inventoryCycle(f.warehouse, id), "INV_A").expected() == 7,
                    "recount accepts the newly displayed current baseline");
            f.service.saveProduct(f.manager, new Product("INV_NEW", "Hàng mới sau khi mở đợt", "Nhóm mới", "Cái", 3_000, 2, true), true);
            InventoryCycle expanded = f.service.inventoryCycle(f.warehouse, id);
            check(expanded.lines().size() == 4 && !line(expanded, "INV_NEW").counted()
                    && line(expanded, "INV_NEW").expected() == 2, "new SKUs are added to the open count as uncounted current stock");
            fails(() -> f.service.finishInventoryCycle(f.warehouse, id, true), "new products must also be counted before closing");
            f.service.recordInventoryCount(f.warehouse, id, "INV_NEW", 2, 2, "");
            InventoryCycle completed = f.service.finishInventoryCycle(f.warehouse, id, true);
            check(completed.lines().size() == 4 && stock(f, "INV_A") == 6 && stock(f, "INV_NEW") == 2,
                    "fresh recount and newly counted product can complete safely");
            InventorySummary summary = f.service.summaryInventoryCycle(f.manager, id);
            check(summary.changedProducts() == 1 && summary.shortageUnits() == 1 && summary.shortageValue() == 1_000,
                    "final discrepancy reflects the latest recount baseline");
        }
    }

    private static void permissionsAndBounds(State initial, Path directory) throws Exception {
        try (Fixture f = new Fixture(initial, directory)) {
            for (Session denied : List.of(f.cashier, f.accountant, new Session("forged"))) {
                fails(() -> f.service.startInventoryCycle(denied), "management and warehouse roles can start a count");
            }
            fails(() -> f.service.startInventoryCycle(null), "missing session cannot start a count");
            fails(() -> f.service.inventoryCycles(f.cashier), "cashier cannot read warehouse count history");
            fails(() -> f.service.inventoryCycles(f.accountant), "accountant cannot read warehouse count history");
            String id = f.service.startInventoryCycle(f.warehouse).id();
            for (Session denied : List.of(f.manager, f.cashier, f.accountant)) {
                fails(() -> f.service.recordInventoryCount(denied, id, "INV_A", 10, 10, ""), "counting requires warehouse write permission");
                fails(() -> f.service.finishInventoryCycle(denied, id, true), "closing requires warehouse write permission");
            }
            fails(() -> f.service.recordInventoryCount(f.warehouse, id, "INV_A", 10, -1, ""), "negative actual stock");
            fails(() -> f.service.recordInventoryCount(f.warehouse, id, "INV_A", 10, StoreService.MAX_STOCK + 1, ""), "actual above stock limit");
            fails(() -> f.service.recordInventoryCount(f.warehouse, id, "INV_A", 11, 10, ""), "forged displayed baseline");
            fails(() -> f.service.recordInventoryCount(f.warehouse, id, "MISSING", 0, 0, ""), "unknown SKU cannot be counted");
            fails(() -> f.service.recordInventoryCount(f.warehouse, "MISSING", "INV_A", 10, 10, ""), "unknown cycle cannot be counted");
            check(f.service.summaryInventoryCycle(f.manager, id).countedProducts() == 0, "invalid and unauthorized counts leave progress unchanged");
            for (InventoryCountLine line : f.service.inventoryCycle(f.warehouse, id).lines())
                f.service.recordInventoryCount(f.warehouse, id, line.productId(), line.expected(), line.expected(), "");
            check(f.service.finishInventoryCycle(f.warehouse, id, false).completed()
                    && f.service.stockChecks(f.warehouse).isEmpty(), "matching actuals complete without discrepancy confirmation or extra stock history");
        }
    }

    private static void rollbackAndRetry(State initial, Path directory) throws Exception {
        try (Fixture f = new Fixture(initial, directory)) {
            String id = f.service.startInventoryCycle(f.warehouse).id();
            State beforeCount = f.store.persisted.copy();
            Map<String, InventoryCountInput> counts = Map.of("INV_A", new InventoryCountInput(10, 8, "Thiếu"),
                    "INV_B", new InventoryCountInput(4, 7, "Dư"), "INV_ZERO", new InventoryCountInput(0, 0, null));
            int beforeWrites = f.store.saveAttempts;
            fails(() -> f.service.recordInventoryCounts(f.warehouse, id,
                    Map.of("INV_A", counts.get("INV_A"), "INV_B", new InventoryCountInput(5, 7, ""))),
                    "a changed baseline rejects the entire batch");
            check(f.store.saveAttempts == beforeWrites && sameState(f.store.persisted, beforeCount),
                    "a rejected batch performs no write");
            f.store.failNextSave = true;
            fails(() -> f.service.recordInventoryCounts(f.warehouse, id, counts), "failed batch write does not publish actuals");
            check(sameState(f.store.persisted, beforeCount)
                    && f.service.inventoryCycle(f.warehouse, id).lines().stream().noneMatch(InventoryCountLine::counted),
                    "failed batch retains exact committed snapshot");
            f.service.recordInventoryCounts(f.warehouse, id, counts);
            check(f.store.saveAttempts == beforeWrites + 2 && stock(f, "INV_B") == 4 && f.store.persisted.checks.isEmpty(),
                    "successful batch commits all counts once and defers stock adjustment");
            State beforeFinish = f.store.persisted.copy();
            InventoryCycle open = f.service.inventoryCycle(f.warehouse, id);
            int writes = f.store.saveAttempts;
            f.store.failNextSave = true;
            fails(() -> f.service.finishInventoryCycle(f.warehouse, id, true), "failed final save rejects stock adjustment and closure");
            check(f.store.saveAttempts == writes + 1 && sameState(f.store.persisted, beforeFinish)
                    && f.service.inventoryCycle(f.warehouse, id).equals(open), "failed completion retains cycle, stock, history and sequence exactly");
            InventoryCycle completed = f.service.finishInventoryCycle(f.warehouse, id, true);
            check(completed.completed() && stock(f, "INV_A") == 8 && stock(f, "INV_B") == 7,
                    "retry closes the cycle with correct actual stock");
            check(f.service.stockChecks(f.warehouse).size() == 2 && f.store.persisted.sequence == beforeFinish.sequence + 2,
                    "retry writes exactly two discrepancy records and consumes IDs once");
            check(f.store.persisted.customers.equals(beforeFinish.customers) && f.store.persisted.invoices.equals(beforeFinish.invoices)
                    && f.store.persisted.drafts.equals(beforeFinish.drafts) && f.store.persisted.promotions.equals(beforeFinish.promotions),
                    "monthly completion preserves loyalty, paid invoices, drafts and promotions");
            State committed = f.store.persisted.copy();
            fails(() -> f.service.finishInventoryCycle(f.warehouse, id, true), "retry after success cannot apply stock twice");
            check(sameState(f.store.persisted, committed), "duplicate finish leaves all persisted data untouched");
        }
    }

    private static void monthRules(State initial, Path directory) throws Exception {
        State oldOpen = initial.copy();
        LocalDateTime lastMonth = LocalDateTime.now().minusMonths(1);
        List<InventoryCountLine> lines = oldOpen.products.values().stream().map(p -> new InventoryCountLine(
                p.id(), p.name(), p.category(), p.unit(), p.price(), p.stock(), null, "", null, "")).toList();
        oldOpen.inventoryCycles.put("OLD_OPEN", new InventoryCycle("OLD_OPEN", YearMonth.now().minusMonths(1).toString(),
                lastMonth, null, "Kho cũ", "", lines));
        try (Fixture f = new Fixture(oldOpen, directory)) {
            check(f.service.monthlyInventoryDue(f.warehouse), "an open old-month cycle does not satisfy this month's count");
            InventoryCycle resumed = f.service.startInventoryCycle(f.warehouse);
            check(resumed.id().equals("OLD_OPEN") && f.service.inventoryCycles(f.warehouse).size() == 1,
                    "the old open cycle is resumed rather than creating a parallel cycle");
            for (InventoryCountLine line : resumed.lines())
                f.service.recordInventoryCount(f.warehouse, resumed.id(), line.productId(), line.expected(), line.expected(), "");
            f.service.finishInventoryCycle(f.warehouse, resumed.id(), false);
            check(!f.service.monthlyInventoryDue(f.warehouse), "completion now counts for this month despite the old period label");
        }
        State oldDone = initial.copy();
        List<InventoryCountLine> counted = lines.stream().map(l -> new InventoryCountLine(l.productId(), l.productName(), l.category(), l.unit(),
                l.price(), l.expected(), l.expected(), "Kho cũ", lastMonth, "")).toList();
        State oldCountedOpen = initial.copy();
        oldCountedOpen.inventoryCycles.put("OLD_COUNTED", new InventoryCycle("OLD_COUNTED", YearMonth.now().minusMonths(1).toString(),
                lastMonth.minusDays(1), null, "Kho cũ", "", counted));
        try (Fixture f = new Fixture(oldCountedOpen, directory)) {
            InventoryCycle resumed = f.service.startInventoryCycle(f.warehouse);
            fails(() -> f.service.finishInventoryCycle(f.warehouse, resumed.id(), false),
                    "old-month manual counts cannot satisfy the current month merely by closing the old cycle now");
            check(f.service.monthlyInventoryDue(f.warehouse) && !f.service.inventoryCycle(f.warehouse, resumed.id()).completed(),
                    "rejecting stale-month counts preserves the reminder and open cycle");
            for (InventoryCountLine line : resumed.lines())
                f.service.recordInventoryCount(f.warehouse, resumed.id(), line.productId(), line.expected(), line.expected(), "Đã đếm lại tháng này");
            check(f.service.finishInventoryCycle(f.warehouse, resumed.id(), false).completed()
                    && !f.service.monthlyInventoryDue(f.warehouse), "fresh manual recounts allow the resumed old cycle to satisfy this month");
        }
        oldDone.inventoryCycles.put("OLD_DONE", new InventoryCycle("OLD_DONE", YearMonth.now().minusMonths(1).toString(),
                lastMonth.minusDays(1), lastMonth, "Kho cũ", "Kho cũ", counted));
        try (Fixture f = new Fixture(oldDone, directory)) {
            check(f.service.monthlyInventoryDue(f.warehouse), "last month's completed count does not satisfy this month's reminder");
            InventoryCycle current = f.service.startInventoryCycle(f.warehouse);
            check(!current.id().equals("OLD_DONE") && current.period().equals(YearMonth.now().toString())
                    && f.service.inventoryCycles(f.manager).get(0).id().equals(current.id()), "current cycle is new and history is newest first");
        }
    }

    private static void filePersistence(State initial, Path directory) throws Exception {
        try (DataStore store = new DataStore(directory)) { store.save(initial); }
        String id;
        InventoryCycle completed;
        try (StoreService service = TestAccounts.open(directory)) {
            Session warehouse = login(service, "kho");
            id = service.startInventoryCycle(warehouse).id();
            service.recordInventoryCount(warehouse, id, "INV_A", 10, 10, "Đã đếm A");
            service.recordInventoryCount(warehouse, id, "INV_B", 4, 4, "Đã đếm B");
        }
        try (StoreService service = TestAccounts.open(directory)) {
            Session warehouse = login(service, "kho");
            InventoryCycle restored = service.inventoryCycle(warehouse, id);
            check(service.summaryInventoryCycle(warehouse, id).countedProducts() == 2
                    && line(restored, "INV_A").note().equals("Đã đếm A") && !line(restored, "INV_ZERO").counted(),
                    "partial manual actuals and uncounted zero products survive restart");
            fails(() -> service.finishInventoryCycle(warehouse, id, false), "reopening does not auto-count remaining zero stock");
            service.recordInventoryCount(warehouse, id, "INV_ZERO", 0, 0, "Đã đếm không còn");
            completed = service.finishInventoryCycle(warehouse, id, false);
        }
        try (StoreService service = TestAccounts.open(directory)) {
            Session warehouse = login(service, "kho"); Session manager = login(service, "admin");
            check(service.inventoryCycle(manager, id).equals(completed) && !service.monthlyInventoryDue(warehouse),
                    "completed monthly snapshot and reminder state survive restart");
            Product original = service.products(manager).stream().filter(p -> p.id().equals("INV_A")).findFirst().orElseThrow();
            service.saveProduct(manager, new Product(original.id(), "Tên mới sau kiểm kê", original.category(), original.unit(),
                    9_000, original.stock(), original.active()), false);
            check(service.inventoryCycle(manager, id).equals(completed), "later catalogue edits cannot rewrite historical counted names or prices");
        }
    }

    private static InventoryCountLine line(InventoryCycle cycle, String id) { return cycle.lines().stream().filter(l -> l.productId().equals(id)).findFirst().orElseThrow(); }
    private static int stock(Fixture f, String id) { return f.service.inventory(f.warehouse).stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow().stock(); }
    private static void changeStock(Fixture f, String id, int value) {
        Product p = f.service.products(f.manager).stream().filter(product -> product.id().equals(id)).findFirst().orElseThrow();
        f.service.saveProduct(f.manager, p.withStock(value), false);
    }
    private static Session login(StoreService service, String name) { return service.login(name, TestAccounts.password()); }
    private static boolean sameState(State a, State b) {
        return a.sequence == b.sequence && a.products.equals(b.products) && a.customers.equals(b.customers)
                && a.users.equals(b.users) && a.suppliers.equals(b.suppliers) && a.invoices.equals(b.invoices)
                && a.drafts.equals(b.drafts) && a.receipts.equals(b.receipts) && a.checks.equals(b.checks)
                && a.promotions.equals(b.promotions) && a.inventoryCycles.equals(b.inventoryCycles);
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); checks++; }
    private static void fails(Runnable operation, String message) {
        try { operation.run(); } catch (IllegalArgumentException | IllegalStateException expected) { checks++; return; }
        throw new AssertionError("Expected rejection: " + message);
    }
    private static final class Fixture implements AutoCloseable {
        private final MemoryStore store;
        private final StoreService service;
        private final Session manager, warehouse, cashier, accountant;
        private Fixture(State initial, Path directory) throws IOException {
            store = new MemoryStore(directory, initial); service = TestAccounts.open(store);
            manager = login(service, "admin"); warehouse = login(service, "kho");
            cashier = login(service, "banhang"); accountant = login(service, "ketoan");
        }
        @Override public void close() throws IOException { service.close(); }
    }
    private static final class MemoryStore implements StateStore {
        private final Path directory;
        private State persisted;
        private boolean failNextSave;
        private int saveAttempts;
        private MemoryStore(Path directory, State initial) { this.directory = directory; persisted = initial == null ? null : initial.copy(); }
        @Override public State load() { return persisted == null ? null : persisted.copy(); }
        @Override public void save(State state) throws IOException {
            saveAttempts++;
            if (failNextSave) { failNextSave = false; throw new IOException("Simulated monthly inventory save failure"); }
            persisted = state.copy();
        }
        @Override public Path directory() { return directory; }
        @Override public String description() { return "Isolated monthly inventory fixture"; }
        @Override public void close() { }
    }
}
