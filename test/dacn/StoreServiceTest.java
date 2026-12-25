package dacn;

import dacn.data.SampleSuppliers;
import dacn.model.Models.*;
import dacn.service.StoreService;
import dacn.ui.InvoiceDialog;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.List;

/** Kiểm thử tích hợp bằng Java thuần; không tải JUnit hoặc thay đổi dữ liệu thật. */
public final class StoreServiceTest {
    private static int checks;
    private static final LocalDate FIRST = LocalDate.of(2000, 1, 1);
    private static final LocalDate LAST = LocalDate.of(2100, 1, 1);
    private StoreServiceTest() { }

    public static void main(String[] args) throws Exception {
        verifyFirstRun();
        Path directory = Files.createTempDirectory(Path.of("build"), "business-test-");
        StoreService service = TestAccounts.open(directory);
        try {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            Session warehouse = login(service, "kho");
            Session accountant = login(service, "ketoan");
            StoreService current = service;
            Session initialManager = manager;
            Session initialCashier = cashier;
            Session initialWarehouse = warehouse;
            Session initialAccountant = accountant;
            fails(() -> current.login("admin", "bad".toCharArray()), "incorrect password");
            fails(() -> current.products(new Session("forged-token")), "forged session");
            fails(() -> current.products(initialAccountant), "accountant product permission");
            fails(() -> current.employees(initialCashier), "cashier employee permission");
            fails(() -> current.inventory(initialCashier), "cashier inventory permission");
            fails(() -> current.draft(initialManager), "manager cashier separation");
            fails(() -> current.registerCustomer(initialManager, "Test", "0000090003", ""), "manager registration permission");
            check(service.products(manager).size() == 500, "sample products");
            check(service.employees(manager).size() == 4, "four roles");
            fails(() -> TestAccounts.open(directory), "exclusive file lock");

            Product first = product(service, manager, "SP001");
            fails(() -> current.saveProduct(initialManager, first, true), "duplicate product code");
            fails(() -> current.saveProduct(initialManager, new Product("XX", "", "Nhóm", "Hộp", 1, 0, true), true), "required product name");
            fails(() -> current.saveProduct(initialManager, new Product("XX", "Test", "Nhóm", "Hộp", -1, 0, true), true), "negative product price");
            fails(() -> current.saveProduct(initialCashier, first, false), "cashier product write permission");
            Customer member = service.registerCustomer(cashier, "Khách kiểm thử", "000 009 0010", "Hà Nội");
            check(member.phone().equals("0000090010"), "phone normalization");
            fails(() -> current.registerCustomer(initialCashier, "Trùng", "000.009.0010", ""), "duplicate phone");
            fails(() -> current.registerCustomer(initialCashier, "Thiếu", "abc", ""), "invalid phone");
            fails(() -> current.saveSupplier(initialWarehouse, new Supplier("NCC001", "Trùng", "0000090003", "HN"), true), "duplicate supplier");
            check(SampleSuppliers.all().size() == 40 && service.suppliers(manager).containsAll(SampleSuppliers.all()),
                    "fresh setup includes the forty sample suppliers");
            fails(() -> current.addSampleSuppliers(initialCashier), "cashier cannot add sample suppliers");
            check(service.addSampleSuppliers(warehouse) == 0, "sample supplier import skips records already present");
            service.saveSupplier(warehouse, new Supplier("NCC_TEST", "NCC kiểm thử", "0000090004", "Hà Nội"), true);
            check(service.suppliers(manager).size() == 4 + SampleSuppliers.all().size(), "supplier creation");
            Staff admin = service.currentUser(manager);
            fails(() -> current.saveEmployee(initialManager, admin.id(), admin.name(), admin.username(), new char[0], Role.MANAGER, false), "self lock");
            fails(() -> current.saveEmployee(initialManager, null, "Trùng", "admin", TestAccounts.password(), Role.CASHIER, true), "duplicate username");
            fails(() -> current.saveEmployee(initialManager, null, "Yếu", "weak", "123".toCharArray(), Role.CASHIER, true), "short password");
            service.saveEmployee(manager, null, "Thu ngân 2", "cashier2", TestAccounts.password(), Role.CASHIER, true);
            check(service.employees(manager).size() == 5, "employee creation");

            int original = first.stock();
            service.addToDraft(cashier, "SP001", 2);
            service.addToDraft(cashier, "SP001", 1);
            check(service.draft(cashier).lines().size() == 1 && service.draft(cashier).lines().get(0).quantity() == 3, "merge draft lines");
            check(product(service, manager, "SP001").stock() == original, "draft does not deduct stock");
            fails(() -> current.setProductActive(initialManager, "SP001", false), "pending draft blocks discontinuation");
            fails(() -> current.addToDraft(initialCashier, "SP001", 1000000), "overselling at draft creation");
            fails(() -> current.addToDraft(initialCashier, "SP014", 1), "out of stock");
            fails(() -> current.addToDraft(initialCashier, "SP001", 0), "zero quantity");
            fails(() -> current.checkout(initialCashier, member.id(), PaymentMethod.CASH, 0, true), "insufficient cash");
            fails(() -> current.checkout(initialCashier, member.id(), PaymentMethod.TRANSFER, 0, false), "gateway failure");
            check(product(service, manager, "SP001").stock() == original, "failed payment preserves stock");
            fails(() -> current.logout(initialCashier, false), "logout requires unsaved draft decision");
            check(service.draft(cashier).total() == 24000, "failed payment preserves draft");

            service.close();
            service = TestAccounts.open(directory);
            manager = login(service, "admin");
            cashier = login(service, "banhang");
            warehouse = login(service, "kho");
            accountant = login(service, "ketoan");
            check(service.draft(cashier).total() == 24000, "draft persists after restart");
            check(service.customers(manager).stream().anyMatch(c -> c.id().equals(member.id())), "member persists after restart");
            Invoice paid = service.checkout(cashier, member.id(), PaymentMethod.CASH, 30000, true);
            check(paid.total() == 24000 && paid.change() == 6000, "cash change calculation");
            check(product(service, manager, "SP001").stock() == original - 3, "paid invoice decrements stock");
            check(service.draft(cashier).lines().isEmpty(), "payment clears draft");
            StoreService reopened = service;
            Session cashierSession = cashier;
            fails(() -> reopened.checkout(cashierSession, "", PaymentMethod.CASH, 30000, true), "duplicate checkout rejected");
            Product sold = product(service, manager, "SP001");
            service.saveProduct(manager, new Product(sold.id(), "Tên mới", sold.category(), sold.unit(), 9000, sold.stock(), true), false);
            check(paid.lines().get(0).price() == 8000 && !paid.lines().get(0).productName().equals("Tên mới"), "invoice snapshots historical product data");
            check(InvoiceDialog.receiptText(paid).contains("24.000") && InvoiceDialog.receiptText(paid).contains(member.name()), "receipt rendering");
            int before = product(service, manager, "SP001").stock();
            Session warehouseSession = warehouse;
            fails(() -> reopened.checkStock(warehouseSession, "SP001", before, before - 1, "Test", false), "stock difference confirmation");
            fails(() -> reopened.checkStock(warehouseSession, "SP001", before + 1, before - 1, "Test", true), "stale stock check");
            service.checkStock(warehouse, "SP001", before, before - 1, "Hư hỏng", true);
            check(product(service, manager, "SP001").stock() == before - 1, "confirmed stock check");
            check(service.stockChecks(manager).size() == 1, "stock audit persisted");
            int beforeImport = product(service, manager, "SP001").stock();
            List<ReceiptLine> lines = List.of(new ReceiptLine("SP001", "", 2, 5000), new ReceiptLine("SP001", "", 3, 5000));
            GoodsReceipt receipt = service.receiveGoods(warehouse, "NCC_TEST", lines);
            check(receipt.total() == 25000, "multi-line receipt total");
            check(product(service, manager, "SP001").stock() == beforeImport + 5, "duplicate receipt lines accumulate");
            fails(() -> reopened.receiveGoods(warehouseSession, "NCC_TEST", List.of(
                    new ReceiptLine("SP001", "", 2, 1), new ReceiptLine("MISSING", "", 1, 1))), "invalid receipt is atomic");
            check(product(service, manager, "SP001").stock() == beforeImport + 5, "invalid import preserves stock");
            service.setProductActive(manager, "SP001", false);
            fails(() -> reopened.addToDraft(cashierSession, "SP001", 1), "inactive products cannot be sold");
            fails(() -> reopened.receiveGoods(warehouseSession, "NCC_TEST", lines), "inactive products cannot be imported");
            service.setProductActive(manager, "SP001", true);

            service.saveProduct(manager, new Product("SP_TEST", "Hàng giới hạn", "Test", "Cái", 100, 3, true), true);
            Session otherCashier = login(service, "cashier2");
            service.addToDraft(cashier, "SP_TEST", 3);
            service.addToDraft(otherCashier, "SP_TEST", 3);
            service.checkout(cashier, "", PaymentMethod.TRANSFER, 0, true);
            fails(() -> reopened.checkout(otherCashier, "", PaymentMethod.CASH, 300, true), "revalidate stock at payment");
            check(service.draft(otherCashier).total() == 300, "failed competing sale keeps draft");
            service.discardDraft(otherCashier);
            service.logout(otherCashier, true);
            fails(() -> reopened.draft(otherCashier), "logged-out token invalid");
            Staff employee = service.employees(manager).stream().filter(u -> u.username().equals("cashier2")).findFirst().orElseThrow();
            service.saveEmployee(manager, employee.id(), employee.name(), employee.username(), new char[0], employee.role(), false);
            fails(() -> reopened.login("cashier2", TestAccounts.password()), "locked account cannot login");

            Session accountingSession = accountant;
            fails(() -> reopened.invoices(accountingSession, LAST, FIRST), "invalid date interval");
            check(service.bestSellers(accountant, FIRST, LAST).stream().anyMatch(b -> b.productId().equals("SP_TEST") && b.quantity() == 3), "best seller aggregation");
            check(service.invoices(accountant, FIRST, LAST).stream().anyMatch(i -> i.id().equals(paid.id())), "accountant sees paid invoices");
            Session managerSession = manager;
            fails(() -> reopened.receiveGoods(managerSession, "NCC_TEST", lines), "manager warehouse role separation");

            // Mô phỏng lỗi ổ đĩa: không thể thay bản sao lưu bởi thư mục không rỗng.
            service.addToDraft(cashier, "SP003", 1);
            int stockBeforeFailure = product(service, manager, "SP003").stock();
            int invoicesBeforeFailure = service.invoices(manager, FIRST, LAST).size();
            Path backup = directory.resolve("minimart.dat.bak");
            Files.delete(backup);
            Files.createDirectory(backup);
            Files.writeString(backup.resolve("block"), "test", StandardCharsets.UTF_8);
            fails(() -> reopened.checkout(cashierSession, "", PaymentMethod.CASH, 6000, true), "disk failure rejects payment");
            check(product(service, manager, "SP003").stock() == stockBeforeFailure, "disk failure rolls back stock");
            check(service.invoices(manager, FIRST, LAST).size() == invoicesBeforeFailure, "disk failure rolls back invoice");
            check(service.draft(cashier).total() == 6000, "disk failure preserves draft");
            Files.delete(backup.resolve("block"));
            Files.delete(backup);
            service.checkout(cashier, "", PaymentMethod.CASH, 6000, true);
            service.close();
            service = TestAccounts.open(directory);
            manager = login(service, "admin");
            check(service.invoices(manager, FIRST, LAST).size() == invoicesBeforeFailure + 1, "retry persists once");
            check(service.receipts(manager).size() == 1 && service.stockChecks(manager).size() == 1, "stock history reload");
            System.out.println("PASS: " + checks + " business checks (authentication, RBAC, checkout, stock, reports, disk rollback, restart).");
        } finally { service.close(); }
    }
    private static void verifyFirstRun() throws Exception {
        Path directory = Files.createTempDirectory(Path.of("build"), "accounts-test-");
        try (var store = new dacn.data.DataStore(directory)) {
            try (var ignored = new StoreService(store, name ->
                    name.equals("kho") ? null : TestAccounts.password())) {
                throw new AssertionError("Cancelled setup must not create accounts");
            } catch (IOException cancelled) {
                check(!Files.exists(directory.resolve("minimart.dat")), "cancelled setup saves no partial state");
            }
        }
        String unique = java.util.UUID.randomUUID().toString();
        try (var service = new StoreService(new dacn.data.DataStore(directory),
                name -> (unique + name).toCharArray())) {
            fails(() -> service.login("admin", (unique + "kho").toCharArray()), "independent credentials");
            service.login("admin", (unique + "admin").toCharArray());
        }
        try (var reopened = new StoreService(new dacn.data.DataStore(directory), name -> {
            throw new AssertionError("Existing users must keep their credentials");
        })) {
            var session = reopened.login("kho", (unique + "kho").toCharArray());
            check(reopened.currentUser(session).role() == Role.WAREHOUSE, "existing credentials reload");
        }
    }

    private static Session login(StoreService service, String username) { return service.login(username, TestAccounts.password()); }
    private static Product product(StoreService service, Session session, String id) {
        return service.products(session).stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        checks++;
    }
    private static void fails(Throwing action, String label) {
        try { action.run(); }
        catch (IllegalArgumentException | IllegalStateException | IOException expected) { checks++; return; }
        catch (Exception ex) { throw new AssertionError("Unexpected exception: " + label, ex); }
        throw new AssertionError("Expected rejection: " + label);
    }
    @FunctionalInterface private interface Throwing { void run() throws Exception; }
}
