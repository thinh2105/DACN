package dacn;

import dacn.data.DataStore;
import dacn.data.DataStore.State;
import dacn.data.StateStore;
import dacn.model.Models.*;
import dacn.service.StoreService;
import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Cash drawer reconciliation uses paid invoices and freezes actual system stock at close. */
public final class ShiftServiceTest {
    private static int checks;
    private ShiftServiceTest() { }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("build"));
        Path directory = Files.createTempDirectory(Path.of("build"), "shift-service-");
        MemoryStore bootstrap = new MemoryStore(directory, null);
        try (StoreService ignored = TestAccounts.open(bootstrap)) { }
        State initial = bootstrap.persisted.copy();
        initial.products.clear(); initial.invoices.clear(); initial.drafts.clear(); initial.promotions.clear();
        initial.receipts.clear(); initial.checks.clear(); initial.inventoryCycles.clear(); initial.salesShifts.clear();
        initial.products.put("SHIFT_A", new Product("SHIFT_A", "Sữa thử ca", "Nhóm A", "Hộp", 10_000, 20, true));
        initial.products.put("SHIFT_B", new Product("SHIFT_B", "Bánh thử ca", "Nhóm B", "Gói", 2_500, 10, true));
        initial.products.put("SHIFT_ZERO", new Product("SHIFT_ZERO", "Hàng ngừng bán", "Nhóm A", "Cái", 500, 0, false));
        initial.customers.put("KH001", new Customer("KH001", "Thành viên thử ca", "0000090002", "Hà Nội", 20));
        initial.invoices.put("OLD_PAID", new Invoice("OLD_PAID", LocalDateTime.now().minusHours(2), "NV002", "Thu ngân cũ",
                "", "Khách lẻ", List.of(new SaleLine("SHIFT_A", "Tên lịch sử", "Hộp", 10_000, 1)), PaymentMethod.CASH, 20_000));
        totalsAndSnapshots(initial, directory);
        legacyCardHistory(initial, directory);
        permissionsAndDrawerOwnership(initial, directory);
        validationAndLegacyCheckout(initial, directory);
        atomicFailures(initial, directory);
        persistence(initial, directory.resolve("file"));
        System.out.println("PASS: " + checks + " shift service checks (net cash, gifts, employee ownership, stock snapshots, "
                + "reconciliation, boundaries, rollback, legacy checkout and restart).");
    }

    private static void totalsAndSnapshots(State initial, Path directory) throws Exception {
        try (Fixture f = new Fixture(initial, directory)) {
            check(f.service.activeShift(f.cashier) == null && f.service.salesShifts(f.cashier).isEmpty(), "historical invoices do not create implicit shifts");
            SalesShift shift = f.service.openShift(f.cashier, 100_000);
            String id = shift.id();
            check(!shift.closed() && shift.closedAt() == null && shift.actualCash() == null && shift.openedAt() != null,
                    "opening a shift leaves actual closing cash explicitly unentered");
            check(shift.employeeId().equals("NV002") && shift.openingCash() == 100_000 && shift.lines().size() == 3,
                    "shift records cashier, opening float and all product stock including inactive zero stock");
            check(row(shift, "SHIFT_A").openingStock() == 20 && row(shift, "SHIFT_ZERO").remainingStock() == 0,
                    "initial stock baseline includes zero-stock products");
            fails(() -> f.service.openShift(f.cashier, 200_000), "a second open must not silently change the float");
            check(f.service.salesShifts(f.cashier).size() == 1 && f.service.activeShift(f.cashier).openingCash() == 100_000,
                    "duplicate opening keeps the original register session");
            ShiftSummary empty = f.service.summaryShift(f.manager, id);
            check(empty.invoiceCount() == 0 && empty.totalRevenue() == 0 && empty.expectedCash() == 100_000
                    && empty.actualCash() == null && empty.cashDifference() == null, "empty shift excludes pre-opening invoices and starts with the float");
            f.service.savePromotion(f.manager, new Promotion("SHIFT_KM", "Mua hai tặng một", "SHIFT_A", PromotionType.BUY_X_GET_Y,
                    2, 1, 0, LocalDate.now().minusDays(1), LocalDate.now().plusDays(1), true), true);
            f.service.addToDraft(f.cashier, "SHIFT_A", 2);
            CheckoutQuote withGiftAndPoints = f.service.quoteTransferInShift(f.cashier, "KH001", 10);
            check(withGiftAndPoints.total() == 19_000 && withGiftAndPoints.lines().getFirst().giftQuantity() == 1,
                    "QR transfer uses the amount after gifts and points");
            Invoice cash = f.service.checkoutInShift(f.cashier, "KH001", PaymentMethod.CASH, 50_000, true, 10);
            check(cash.total() == 19_000 && cash.change() == 31_000 && cash.lines().get(0).giftQuantity() == 1,
                    "cash fixture combines returned change, a gift and redeemed points");
            check(f.service.summaryShift(f.cashier, id).cashSales() == 19_000
                    && f.service.summaryShift(f.cashier, id).expectedCash() == 119_000,
                    "drawer receives net cash sales, never the amount tendered before change");
            f.service.addToDraft(f.cashier, "SHIFT_B", 2);
            CheckoutQuote displayed = f.service.quoteTransferInShift(f.cashier, "", 0);
            f.service.setDraftQuantity(f.cashier, "SHIFT_B", 3);
            State beforeTransfer = f.store.persisted.copy();
            fails(() -> f.service.checkoutConfirmedTransfer(f.cashier, "", displayed),
                    "a changed order cannot be finalized with the previous QR amount");
            check(f.store.persisted.invoices.equals(beforeTransfer.invoices)
                    && f.store.persisted.products.equals(beforeTransfer.products),
                    "a stale transfer leaves invoices and stock unchanged");
            f.service.setDraftQuantity(f.cashier, "SHIFT_B", 2);
            Invoice transfer = f.service.checkoutConfirmedTransfer(f.cashier, "", displayed);
            check(transfer.received() == displayed.total() && transfer.paymentMethod() == PaymentMethod.TRANSFER,
                    "confirmed transfer records the amount shown in its quote");
            f.service.addToDraft(f.cashier, "SHIFT_A", 1);
            State beforeCard = f.store.persisted.copy();
            fails(() -> f.service.checkoutInShift(f.cashier, "", PaymentMethod.CARD, 0, true),
                    "card cannot be used for a new invoice");
            check(f.store.persisted.invoices.equals(beforeCard.invoices)
                    && f.store.persisted.products.equals(beforeCard.products)
                    && f.store.persisted.drafts.equals(beforeCard.drafts), "rejecting a card payment preserves the cart, stock and invoices");
            Invoice secondTransfer = f.service.checkoutInShift(f.cashier, "", PaymentMethod.TRANSFER, 0, true);
            ShiftSummary summary = f.service.summaryShift(f.accountant, id);
            check(summary.invoiceCount() == 3 && summary.cashSales() == 19_000 && summary.transferSales() == 15_000
                    && summary.cardSales() == 0 && summary.totalRevenue() == 34_000,
                    "cash and transfer contribute net revenue with separate totals");
            check(summary.expectedCash() == 119_000 && summary.soldQuantity() == 5 && summary.giftQuantity() == 1
                    && summary.deliveredQuantity() == 6, "gift units and paid units remain distinct and noncash never inflates the drawer");
            SalesShift live = f.service.salesShift(f.cashier, id);
            check(new HashSet<>(live.invoiceIds()).equals(Set.of(cash.id(), transfer.id(), secondTransfer.id()))
                    && !live.invoiceIds().contains("OLD_PAID"), "each new paid invoice belongs to the shift once and legacy invoices stay unassigned");
            check(row(live, "SHIFT_A").soldQuantity() == 3 && row(live, "SHIFT_A").giftQuantity() == 1
                    && row(live, "SHIFT_A").deliveredQuantity() == 4 && row(live, "SHIFT_A").revenue() == 29_000,
                    "per-product sales include gifts separately and allocate net revenue after points");
            check(live.lines().stream().mapToLong(ShiftLine::revenue).sum() == summary.totalRevenue(),
                    "product net revenue adds exactly to invoice net revenue");
            Product a = product(f, "SHIFT_A");
            f.service.saveProduct(f.manager, a.withStock(a.stock() + 4), false);
            f.service.saveProduct(f.manager, product(f, "SHIFT_B").withStock(7), false);
            f.service.saveProduct(f.manager, new Product("SHIFT_NEW", "Hàng mới trong ca", "Nhóm B", "Chai", 3_000, 3, true), true);
            SalesShift current = f.service.salesShift(f.cashier, id);
            check(row(current, "SHIFT_A").remainingStock() == 20 && row(current, "SHIFT_B").remainingStock() == 7
                    && row(current, "SHIFT_NEW").remainingStock() == 3, "remaining stock reflects imports/adjustments/new SKUs rather than opening minus sales");
            f.service.addToDraft(f.cashier, "SHIFT_B", 1);
            fails(() -> f.service.closeShift(f.cashier, id, 119_000, "", false), "a pending unpaid draft blocks closing");
            f.service.discardDraft(f.cashier);
            fails(() -> f.service.closeShift(f.cashier, id, 118_500, "Thiếu quỹ", false), "cash shortage requires explicit confirmation");
            fails(() -> f.service.closeShift(f.cashier, id, 118_500, "", true), "cash shortage requires a reconciliation reason");
            State before = f.store.persisted.copy();
            SalesShift closed = f.service.closeShift(f.cashier, id, 118_500, "Thiếu 500 đồng, đã bàn giao quản lý", true);
            ShiftSummary closedSummary = f.service.summaryShift(f.manager, id);
            check(closed.closed() && closed.closedAt() != null && closed.actualCash() == 118_500
                    && closedSummary.cashDifference() == -500 && closedSummary.expectedCash() == 119_000,
                    "closed shift retains expected cash, manually counted cash and signed shortage");
            check(f.service.activeShift(f.cashier) == null && f.store.persisted.products.equals(before.products)
                    && f.store.persisted.invoices.equals(before.invoices) && f.store.persisted.checks.equals(before.checks),
                    "closing reconciles the drawer without rewriting stock or paid invoices");
            fails(() -> f.service.closeShift(f.cashier, id, 118_500, "Lặp lại", true), "closed shift cannot be closed twice");
            Product renamed = product(f, "SHIFT_A");
            f.service.saveProduct(f.manager, new Product(renamed.id(), "Tên mới sau chốt", "Nhóm mới", renamed.unit(), 40_000, 1, true), false);
            f.service.openShift(f.cashier, 200_000);
            f.service.addToDraft(f.cashier, "SHIFT_B", 1);
            f.service.checkoutInShift(f.cashier, "", PaymentMethod.CASH, 10_000, true);
            check(f.service.salesShift(f.manager, id).equals(closed) && f.service.summaryShift(f.manager, id).equals(closedSummary),
                    "later product edits and another shift cannot rewrite historical stock, names or totals");
        }
    }

    private static void legacyCardHistory(State initial, Path directory) throws Exception {
        State history = initial.copy();
        LocalDateTime opened = LocalDate.now().minusDays(2).atTime(9, 0);
        SaleLine sale = new SaleLine("SHIFT_A", "Sữa thử ca", "Hộp", 10_000, 1);
        history.invoices.put("OLD_CARD", new Invoice("OLD_CARD", opened.plusMinutes(1), "NV002", "Thu ngân cũ",
                "", "Khách lẻ", List.of(sale), PaymentMethod.CARD, 10_000));
        history.salesShifts.put("OLD_SHIFT", new SalesShift("OLD_SHIFT", "NV002", "Thu ngân cũ", opened,
                opened.plusMinutes(2), 20_000, 20_000L, "", List.of("OLD_CARD"), List.of()));
        try (Fixture f = new Fixture(history, directory)) {
            ShiftSummary old = f.service.summaryShift(f.manager, "OLD_SHIFT");
            check(old.invoiceCount() == 1 && old.cardSales() == 10_000 && old.totalRevenue() == 10_000
                    && old.expectedCash() == 20_000, "historical card invoices still contribute to revenue without increasing drawer cash");
            check(f.service.invoices(f.manager, opened.toLocalDate(), opened.toLocalDate()).stream()
                    .anyMatch(invoice -> invoice.id().equals("OLD_CARD") && invoice.paymentMethod() == PaymentMethod.CARD),
                    "historical invoice still exposes the recorded card method");
        }
    }

    private static void permissionsAndDrawerOwnership(State initial, Path directory) throws Exception {
        try (Fixture f = new Fixture(initial, directory)) {
            f.service.saveEmployee(f.manager, null, "Thu ngân ca hai", "shift2", TestAccounts.password(), Role.CASHIER, true);
            Session other = login(f.service, "shift2");
            SalesShift shift = f.service.openShift(f.cashier, 0);
            Staff owner = f.service.currentUser(f.cashier);
            fails(() -> f.service.saveEmployee(f.manager, owner.id(), owner.name(), owner.username(), new char[0], Role.CASHIER, false),
                    "active register ownership prevents disabling the cashier before handover");
            fails(() -> f.service.saveEmployee(f.manager, owner.id(), owner.name(), owner.username(), new char[0], Role.WAREHOUSE, true),
                    "active register ownership prevents reassigning the cashier role before handover");
            for (Session viewer : List.of(f.manager, f.accountant)) {
                check(f.service.salesShifts(viewer).size() == 1 && f.service.salesShift(viewer, shift.id()).employeeId().equals("NV002"),
                        "reporting roles may read cashier shifts");
                ShiftOverview overview = f.service.shiftOverview(viewer, null, null);
                check(overview.rows().size() == 1 && overview.drawer().shift().id().equals(shift.id()),
                        "reporting roles can see the active register regardless of its cashier");
                fails(() -> f.service.openShift(viewer, 0), "reporting roles cannot open a cashier shift");
                fails(() -> f.service.closeShift(viewer, shift.id(), 0, "", false), "reporting roles cannot close a cashier's shift");
            }
            fails(() -> f.service.salesShifts(f.warehouse), "warehouse has no cashier-shift reporting permission");
            fails(() -> f.service.shiftOverview(f.warehouse, null, null), "warehouse cannot view all register summaries");
            fails(() -> f.service.shiftOverview(f.cashier, null, null), "cashier cannot view all register summaries");
            check(f.service.salesShifts(other).isEmpty() && f.service.activeShift(other) == null, "another cashier does not inherit register ownership");
            fails(() -> f.service.salesShift(other, shift.id()), "cashier cannot inspect another employee's shift");
            fails(() -> f.service.summaryShift(other, shift.id()), "cashier cannot inspect another employee's shift summary");
            fails(() -> f.service.closeShift(other, shift.id(), 0, "", false), "cashier cannot close another employee's shift");
            fails(() -> f.service.openShift(other, 0), "one physical register allows only one open cashier shift");
            f.service.addToDraft(other, "SHIFT_B", 1);
            fails(() -> f.service.checkout(other, "", PaymentMethod.CASH, 5_000, true), "legacy checkout cannot put another cashier's money into an owned register");
            fails(() -> f.service.checkoutInShift(other, "", PaymentMethod.CASH, 5_000, true), "tracked checkout requires the cashier's own open shift");
            check(f.service.draft(other).lines().size() == 1 && f.service.summaryShift(f.cashier, shift.id()).invoiceCount() == 0,
                    "rejected foreign checkout keeps its draft and does not credit the register");
            f.service.closeShift(f.cashier, shift.id(), 0, "", false);
            SalesShift next = f.service.openShift(other, 50_000);
            check(next.employeeId().equals(f.service.currentUser(other).id()) && f.service.salesShifts(other).size() == 1,
                    "next cashier can start after the prior register shift closes");
            fails(() -> f.service.salesShift(new Session("forged"), next.id()), "shift access validates session tokens");
        }
    }

    private static void validationAndLegacyCheckout(State initial, Path directory) throws Exception {
        try (Fixture f = new Fixture(initial, directory)) {
            f.service.addToDraft(f.cashier, "SHIFT_B", 1);
            fails(() -> f.service.checkoutInShift(f.cashier, "", PaymentMethod.CASH, 5_000, true), "new tracked checkout does not create a silent zero-float shift");
            Invoice legacy = f.service.checkout(f.cashier, "", PaymentMethod.CASH, 5_000, true);
            check(legacy.total() == 2_500 && f.service.salesShifts(f.cashier).isEmpty(), "legacy checkout is still explicit unassigned history when no register is open");
            fails(() -> f.service.openShift(f.cashier, -1), "negative opening float is rejected");
            fails(() -> f.service.openShift(f.cashier, StoreService.MAX_TOTAL + 1), "oversized opening float is rejected");
            SalesShift shift = f.service.openShift(f.cashier, StoreService.MAX_TOTAL);
            f.service.addToDraft(f.cashier, "SHIFT_A", 1);
            State before = f.store.persisted.copy();
            fails(() -> f.service.checkoutInShift(f.cashier, "", PaymentMethod.CASH, 10_000, true), "cash sales cannot overflow the supported drawer limit");
            check(sameState(before, f.store.persisted), "overflow rejection leaves stock, invoices, points, draft and shift untouched");
            fails(() -> f.service.checkoutInShift(f.cashier, "", PaymentMethod.TRANSFER, 0, false), "declined payment never contributes to the shift");
            check(f.service.summaryShift(f.cashier, shift.id()).invoiceCount() == 0, "failed payment leaves the shift empty");
            f.service.discardDraft(f.cashier);
            fails(() -> f.service.closeShift(f.cashier, shift.id(), -1, "", true), "negative counted cash is rejected");
            fails(() -> f.service.closeShift(f.cashier, shift.id(), StoreService.MAX_TOTAL + 1, "", true), "oversized counted cash is rejected");
            fails(() -> f.service.closeShift(f.cashier, "MISSING", 0, "", false), "unknown shift cannot close");
            f.service.closeShift(f.cashier, shift.id(), StoreService.MAX_TOTAL, "", false);
            check(f.service.summaryShift(f.cashier, shift.id()).cashDifference() == 0, "exact maximum cash can reconcile without a discrepancy reason");
        }
    }

    private static void atomicFailures(State initial, Path directory) throws Exception {
        try (Fixture f = new Fixture(initial, directory)) {
            State original = f.store.persisted.copy();
            f.store.failNextSave = true;
            fails(() -> f.service.openShift(f.cashier, 100_000), "failed opening save rejects a phantom active shift");
            check(sameState(original, f.store.persisted) && f.service.activeShift(f.cashier) == null, "failed opening preserves the ID sequence and register availability");
            SalesShift shift = f.service.openShift(f.cashier, 100_000);
            f.service.addToDraft(f.cashier, "SHIFT_A", 1);
            State beforePay = f.store.persisted.copy();
            f.store.failNextSave = true;
            fails(() -> f.service.checkoutInShift(f.cashier, "KH001", PaymentMethod.CASH, 20_000, true, 10), "failed checkout save rejects invoice and shift assignment together");
            check(sameState(beforePay, f.store.persisted) && f.service.summaryShift(f.cashier, shift.id()).invoiceCount() == 0
                    && f.service.draft(f.cashier).lines().size() == 1, "failed checkout retains stock, points, shift, draft and invoice sequence");
            Invoice retry = f.service.checkoutInShift(f.cashier, "KH001", PaymentMethod.CASH, 20_000, true, 10);
            check(retry.id().equals("HD" + String.format("%06d", beforePay.sequence + 1))
                    && f.service.summaryShift(f.cashier, shift.id()).invoiceCount() == 1,
                    "retry commits exactly one invoice and does not consume the failed invoice ID");
            State beforeClose = f.store.persisted.copy();
            long expected = f.service.summaryShift(f.cashier, shift.id()).expectedCash();
            f.store.failNextSave = true;
            fails(() -> f.service.closeShift(f.cashier, shift.id(), expected, "", false), "failed closing save cannot publish a closed shift");
            check(sameState(beforeClose, f.store.persisted) && !f.service.salesShift(f.cashier, shift.id()).closed()
                    && f.service.activeShift(f.cashier) != null, "failed closing leaves the register open and persisted state unchanged");
            SalesShift closed = f.service.closeShift(f.cashier, shift.id(), expected, "", false);
            check(closed.closed() && f.service.summaryShift(f.cashier, shift.id()).invoiceCount() == 1
                    && f.store.persisted.invoices.equals(beforeClose.invoices), "closing retry freezes one consistent invoice set without duplicates");
        }
    }

    private static void persistence(State initial, Path directory) throws Exception {
        Files.createDirectories(directory);
        try (DataStore store = new DataStore(directory)) { store.save(initial); }
        String id;
        try (StoreService service = TestAccounts.open(directory)) {
            Session cashier = login(service, "banhang");
            id = service.openShift(cashier, 50_000).id();
            service.addToDraft(cashier, "SHIFT_B", 2);
            service.checkoutInShift(cashier, "", PaymentMethod.CASH, 10_000, true);
        }
        SalesShift closed;
        ShiftSummary summary;
        try (StoreService service = TestAccounts.open(directory)) {
            Session cashier = login(service, "banhang");
            check(service.activeShift(cashier).id().equals(id) && service.summaryShift(cashier, id).expectedCash() == 55_000,
                    "active shift, float and invoice assignment survive a restart");
            check(service.salesShift(cashier, id).invoiceIds().size() == 1 && row(service.salesShift(cashier, id), "SHIFT_B").remainingStock() == 8,
                    "restart restores live unit totals and stock from committed invoices");
            closed = service.closeShift(cashier, id, 55_200, "Thừa 200 đồng khi kiểm quỹ", true);
            summary = service.summaryShift(cashier, id);
        }
        try (StoreService service = TestAccounts.open(directory)) {
            Session manager = login(service, "admin"); Session cashier = login(service, "banhang");
            check(service.salesShift(manager, id).equals(closed) && service.summaryShift(manager, id).equals(summary)
                    && summary.cashDifference() == 200 && service.activeShift(cashier) == null, "closed overage and immutable stock snapshot survive a restart");
            check(service.salesShifts(manager).size() == 1 && service.invoices(manager, LocalDate.now().minusDays(1), LocalDate.now().plusDays(1)).size() == 2,
                    "restart preserves both unassigned legacy and assigned new invoices");
        }
    }

    private static ShiftLine row(SalesShift shift, String id) { return shift.lines().stream().filter(line -> line.productId().equals(id)).findFirst().orElseThrow(); }
    private static Product product(Fixture f, String id) { return f.service.products(f.manager).stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow(); }
    private static Session login(StoreService service, String name) { return service.login(name, TestAccounts.password()); }
    private static boolean sameState(State a, State b) {
        return a.sequence == b.sequence && a.products.equals(b.products) && a.customers.equals(b.customers)
                && a.suppliers.equals(b.suppliers) && a.users.equals(b.users) && a.invoices.equals(b.invoices)
                && a.drafts.equals(b.drafts) && a.receipts.equals(b.receipts) && a.checks.equals(b.checks)
                && a.promotions.equals(b.promotions) && a.inventoryCycles.equals(b.inventoryCycles) && a.salesShifts.equals(b.salesShifts);
    }
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); checks++; }
    private static void fails(Runnable operation, String label) {
        try { operation.run(); } catch (IllegalArgumentException | IllegalStateException expected) { checks++; return; }
        throw new AssertionError("Expected rejection: " + label);
    }
    private static final class Fixture implements AutoCloseable {
        final MemoryStore store;
        final StoreService service;
        final Session manager, cashier, warehouse, accountant;
        Fixture(State initial, Path directory) throws IOException {
            store = new MemoryStore(directory, initial); service = TestAccounts.open(store);
            manager = login(service, "admin"); cashier = login(service, "banhang");
            warehouse = login(service, "kho"); accountant = login(service, "ketoan");
        }
        @Override public void close() throws IOException { service.close(); }
    }
    private static final class MemoryStore implements StateStore {
        final Path directory;
        State persisted;
        boolean failNextSave;
        MemoryStore(Path directory, State initial) { this.directory = directory; persisted = initial == null ? null : initial.copy(); }
        @Override public State load() { return persisted == null ? null : persisted.copy(); }
        @Override public void save(State next) throws IOException {
            if (failNextSave) { failNextSave = false; throw new IOException("Simulated shift save failure"); }
            persisted = next.copy();
        }
        @Override public Path directory() { return directory; }
        @Override public String description() { return "Isolated shift fixture"; }
        @Override public void close() { }
    }
}
