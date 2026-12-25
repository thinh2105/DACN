package dacn.ui;

import dacn.TestAccounts;

import dacn.data.DataStore;
import dacn.data.DataStore.State;
import dacn.data.StateStore;
import dacn.model.Models.*;
import dacn.service.StoreService;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Exercises named shift controls on the EDT without opening file/confirmation dialogs. */
public final class ShiftUiTest {
    private static int checks;
    private ShiftUiTest() { }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("build"));
        Path directory = Files.createTempDirectory(Path.of("build"), "shift-ui-");
        try (StoreService ignored = TestAccounts.open(directory)) { }
        State initial;
        try (DataStore file = new DataStore(directory)) { initial = file.load(); }
        State full = initial.copy();
        initial.products.clear(); initial.invoices.clear(); initial.drafts.clear(); initial.promotions.clear();
        initial.receipts.clear(); initial.checks.clear(); initial.inventoryCycles.clear(); initial.salesShifts.clear();
        initial.products.put("SHIFT_A", new Product("SHIFT_A", "Sữa thử ca", "Nhóm A", "Hộp", 10_000, 20, true));
        initial.products.put("SHIFT_B", new Product("SHIFT_B", "Bánh thử ca", "Nhóm B", "Gói", 2_500, 10, true));
        initial.products.put("SHIFT_ZERO", new Product("SHIFT_ZERO", "Hàng ngừng bán", "Nhóm A", "Cái", 500, 0, false));
        initial.customers.put("KH001", new Customer("KH001", "Thành viên thử ca", "0000090002", "", 20));
        State[] persisted = {initial.copy()};
        try (StoreService service = TestAccounts.open(memory(directory, persisted))) {
            Session cashier = login(service, "banhang"), manager = login(service, "admin"), accountant = login(service, "ketoan");
            SwingUtilities.invokeAndWait(() -> {
                Ui.setup();
                exercise(service, cashier, manager, accountant, persisted);
                csvContract();
                density(full, directory);
            });
        }
        System.out.println("PASS: " + checks + " shift UI checks (opening float, net cash, manual closing cash, "
                + "dirty guards, sold/remaining stock, read-only history, CSV and compact layout).");
    }

    private static void exercise(StoreService service, Session cashier, Session manager, Session accountant, State[] persisted) {
        AppPanel app = new AppPanel(service, cashier, () -> { });
        app.navigate("Ca bán hàng"); app.setSize(1200, 720); layout(app);
        ShiftPanel panel = named(app, ShiftPanel.class, "shiftPanel");
        JTextField opening = named(panel, JTextField.class, "shiftOpeningCash");
        JTextField actual = named(panel, JTextField.class, "shiftActualCash");
        JTextField note = named(panel, JTextField.class, "shiftCloseNote");
        JTextField search = named(panel, JTextField.class, "shiftProductSearch");
        JComboBox<?> filter = named(panel, JComboBox.class, "shiftProductFilter");
        JComboBox<?> selector = named(panel, JComboBox.class, "shiftSelector");
        JButton open = named(panel, JButton.class, "shiftOpen"), close = named(panel, JButton.class, "shiftClose");
        JButton export = named(panel, JButton.class, "shiftExport"), reset = named(panel, JButton.class, "shiftReset");
        JButton reload = named(panel, JButton.class, "shiftRefresh");
        JTable table = named(panel, JTable.class, "shiftProductsTable");
        JLabel message = named(panel, JLabel.class, "shiftMessage");
        JTabbedPane tabs = named(panel, JTabbedPane.class, "shiftTabs");
        check(open.isEnabled() && opening.isEnabled() && !close.isEnabled() && !actual.isEnabled()
                && actual.getText().isEmpty() && service.activeShift(cashier) == null, "visiting the shift screen does not silently open or count a drawer");
        opening.setText("abc"); open.doClick();
        check(service.activeShift(cashier) == null && !message.getText().isBlank(), "invalid opening cash stays inline and does not start a shift");
        opening.setText("-1"); open.doClick();
        check(service.activeShift(cashier) == null, "negative opening cash cannot start a shift");
        opening.setText("100000"); open.doClick(); layout(app);
        SalesShift opened = service.activeShift(cashier);
        check(opened != null && opened.openingCash() == 100_000 && persisted[0].salesShifts.containsKey(opened.id()),
                "inline opening field persists the float and cashier identity");
        check(!open.isEnabled() && !opening.isEnabled() && actual.isEnabled() && actual.getText().isEmpty(),
                "an open shift prevents another opening and leaves actual cash blank for manual counting");
        check(label(panel, "shiftExpectedCash").equals(Ui.money(100_000)) && label(panel, "shiftInvoiceCount").equals("0"),
                "empty shift displays its float without inventing sales");
        service.savePromotion(manager, new Promotion("SHIFT_KM", "Mua hai tặng một", "SHIFT_A", PromotionType.BUY_X_GET_Y,
                2, 1, 0, LocalDate.now().minusDays(1), LocalDate.now().plusDays(1), true), true);
        service.addToDraft(cashier, "SHIFT_A", 2);
        service.checkoutInShift(cashier, "KH001", PaymentMethod.CASH, 50_000, true, 10);
        service.addToDraft(cashier, "SHIFT_B", 2);
        service.checkoutInShift(cashier, "", PaymentMethod.TRANSFER, 0, true);
        service.addToDraft(cashier, "SHIFT_A", 1);
        service.checkoutInShift(cashier, "", PaymentMethod.TRANSFER, 0, true);
        panel.refresh(); layout(app);
        check(label(panel, "shiftInvoiceCount").equals("3") && label(panel, "shiftSoldUnits").equals("5")
                && label(panel, "shiftRevenue").equals(Ui.money(34_000)), "metrics show only paid invoices and paid units after points and promotions");
        check(label(panel, "shiftExpectedCash").equals(Ui.money(119_000)), "expected drawer excludes returned change and transfer payments");
        check(actual.getText().isEmpty() && label(panel, "shiftCashDifference").equals("Chưa đếm"),
                "refreshing sales does not fill expected cash into the actual field");
        service.addToDraft(cashier, "SHIFT_B", 1); actual.setText("119000"); close.doClick();
        check(!service.salesShift(cashier, opened.id()).closed() && message.getText().contains("hóa đơn")
                && service.draft(cashier).lines().size() == 1, "unpaid draft is reported before any close confirmation and stays available to finish");
        service.discardDraft(cashier); reset.doClick();
        actual.setText("118500"); close.doClick();
        check(!service.salesShift(cashier, opened.id()).closed() && message.getText().contains("ghi chú")
                && actual.getText().equals("118500"), "missing discrepancy reason fails inline before a closing confirmation");
        note.setText("Thiếu 500 đồng, sẽ bàn giao quản lý");
        check(label(panel, "shiftCashDifference").equals(Ui.money(-500)), "manual closing cash previews a signed shortage");
        check(!selector.isEnabled() && !search.isEnabled() && !filter.isEnabled() && !export.isEnabled() && !reload.isEnabled(),
                "pending closing cash locks history, filters, exports and reload to the same shift");
        int rowsBefore = table.getRowCount(); search.setText("SHIFT_B"); filter.setSelectedIndex(3); panel.refresh();
        check(table.getRowCount() == rowsBefore && actual.getText().equals("118500") && note.getText().contains("500"),
                "programmatic filters and refresh cannot hide or replace pending closing cash");
        search.setText(""); filter.setSelectedIndex(0);
        export.doClick();
        check(!service.salesShift(cashier, opened.id()).closed(), "disabled export cannot accidentally submit a closing count");
        actual.setText("abc"); actual.postActionEvent();
        check(!service.salesShift(cashier, opened.id()).closed() && actual.getText().equals("abc")
                && !export.isEnabled() && !message.getText().isBlank(), "invalid closing cash keeps the shift open and retains the entry with an inline error");
        actual.setText(Long.toString(StoreService.MAX_TOTAL + 1)); actual.postActionEvent();
        check(!service.salesShift(cashier, opened.id()).closed() && !message.getText().isBlank(), "out-of-range closing cash fails before opening a confirmation dialog");
        reset.doClick(); layout(app);
        check(actual.getText().isEmpty() && note.getText().isEmpty() && export.isEnabled() && reload.isEnabled()
                && selector.isEnabled() && search.isEnabled() && filter.isEnabled(), "reset clears only the pending cash and restores navigation/export controls");
        tabs.setSelectedIndex(1); layout(app);
        check(table.getRowCount() == 3 && cell(table, "SHIFT_A", 4).equals(3L) && cell(table, "SHIFT_A", 5).equals(1L)
                && cell(table, "SHIFT_A", 6).equals(16), "product detail separates paid/gift units and shows actual remaining system stock");
        check(cell(table, "SHIFT_ZERO", 6).equals(0), "stock detail includes inactive empty products");
        search.setText("sua");
        check(table.getRowCount() == 1 && cell(table, "SHIFT_A", 6).equals(16)
                && label(panel, "shiftSoldUnits").equals("5"), "unaccented product search does not narrow global shift totals");
        search.setText(""); filter.setSelectedIndex(1);
        check(table.getRowCount() == 2, "sold/gift filter includes only products delivered in this shift");
        filter.setSelectedIndex(3);
        check(table.getRowCount() == 1 && table.getValueAt(0, 0).equals("SHIFT_ZERO"), "zero-stock filter works independently of sold quantity");
        filter.setSelectedIndex(0);
        service.saveProduct(manager, new Product("SHIFT_NEW", "Hàng mới trong ca", "Nhóm B", "Chai", 3_000, 4, true), true);
        panel.refresh(); layout(app);
        check(table.getRowCount() == 4 && cell(table, "SHIFT_NEW", 3).equals(0) && cell(table, "SHIFT_NEW", 6).equals(4),
                "new products join the live ending-stock detail without inventing opening stock or sales");
        visible(table, app, "shift stock table");
        check(((JViewport) table.getParent()).getHeight() >= 2 * table.getRowHeight(), "compact shift stock viewport holds at least two rows");
        render(app, "shift-products.png");
        tabs.setSelectedIndex(0); layout(app);
        for (Component control : List.of(actual, note, close, export, selector)) visible(control, app, control.getName());
        render(app, "shift-cash.png");
        SalesShift closed = service.closeShift(cashier, opened.id(), 118_500, "Thiếu 500 đồng", true);
        panel.refresh(); layout(app);
        check(!actual.isEnabled() && !note.isEnabled() && !close.isEnabled() && export.isEnabled()
                && actual.getText().equals("118500") && label(panel, "shiftCashDifference").equals(Ui.money(-500)),
                "closed shift retains manually counted cash and becomes immutable history");
        check(open.isEnabled() && opening.isEnabled(), "cashier may open a new shift only after the prior shift closes");
        Product original = service.products(manager).stream().filter(p -> p.id().equals("SHIFT_A")).findFirst().orElseThrow();
        service.saveProduct(manager, new Product(original.id(), "Tên mới sau chốt", original.category(), original.unit(), 30_000, 1, true), false);
        for (Session viewer : List.of(manager, accountant)) {
            AppPanel viewerApp = new AppPanel(service, viewer, () -> { }); viewerApp.navigate("Ca bán hàng");
            viewerApp.setSize(1200, 720); layout(viewerApp);
            ShiftPanel history = named(viewerApp, ShiftPanel.class, "shiftPanel");
            check(!named(history, JButton.class, "shiftOpen").isEnabled() && !named(history, JButton.class, "shiftClose").isEnabled()
                    && !named(history, JTextField.class, "shiftActualCash").isEnabled() && named(history, JButton.class, "shiftExport").isEnabled(),
                    "manager/accountant may review and export without opening or closing cashier drawers");
            JTabbedPane historyTabs = named(history, JTabbedPane.class, "shiftTabs");
            check(historyTabs.getTitleAt(historyTabs.getSelectedIndex()).equals("Tổng hợp ca")
                    && label(history, "shiftOverviewDrawer").equals(Ui.money(118_500)),
                    "reporting starts at the overview and uses the latest completed cash count");
            historyTabs.setSelectedIndex(historyTabs.indexOfTab("Hàng bán / tồn cuối")); layout(viewerApp);
            JTable historicalProducts = named(history, JTable.class, "shiftProductsTable");
            check(cell(historicalProducts, "SHIFT_A", 6).equals(16)
                    && cell(historicalProducts, "SHIFT_A", 1).equals("Sữa thử ca"), "reporting view uses frozen ending stock and historical product names");
        }
        String report = ShiftPanel.csv(closed, service.summaryShift(manager, closed.id()));
        check(report.startsWith("\uFEFF") && report.contains("119000;118500;-500") && report.contains("SHIFT_ZERO")
                && report.contains("SHIFT_NEW"), "CSV contains drawer reconciliation and every product, including unsold/new/empty stock");
        check(report.contains(";3;1;4;16;29000"), "CSV preserves sold, gift, delivered, remaining stock and net product revenue separately");
        AppPanel warehouseApp = new AppPanel(service, login(service, "kho"), () -> { });
        check(all(warehouseApp, JButton.class).stream().noneMatch(button -> button.getText().equals("Ca bán hàng")),
                "warehouse navigation does not expose cashier drawer reports");
        overview(service, cashier, accountant, closed);
    }

    private static void overview(StoreService service, Session cashier, Session accountant, SalesShift previous) {
        SalesShift current = service.openShift(cashier, 118_500);
        service.addToDraft(cashier, "SHIFT_B", 1);
        service.checkoutInShift(cashier, "", PaymentMethod.CASH, 5_000, true);
        AppPanel app = new AppPanel(service, accountant, () -> { }); app.navigate("Ca bán hàng");
        app.setSize(1200, 720); layout(app);
        ShiftOverviewPanel overview = named(app, ShiftOverviewPanel.class, "shiftOverview");
        JTable table = named(overview, JTable.class, "shiftOverviewTable");
        check(table.getRowCount() == 2 && table.getValueAt(0, 0).equals(current.id())
                && label(overview, "shiftOverviewRevenue").equals(Ui.money(36_500))
                && label(overview, "shiftOverviewCash").equals(Ui.money(21_500))
                && label(overview, "shiftOverviewTransfer").equals(Ui.money(15_000)),
                "overview totals all shift revenue and separates cash and bank transfer");
        check(label(overview, "shiftOverviewDrawer").equals(Ui.money(121_000)) && table.getValueAt(0, 8) == null,
                "current drawer adds only this shift's cash to its float, with an unknown physical count");
        JTextField from = named(overview, JTextField.class, "shiftOverviewFrom");
        JTextField to = named(overview, JTextField.class, "shiftOverviewTo");
        LocalDate date = current.openedAt().toLocalDate();
        from.setText(date.minusDays(30).toString()); to.setText(date.minusDays(20).toString());
        named(overview, JButton.class, "shiftOverviewApply").doClick();
        check(table.getRowCount() == 0 && label(overview, "shiftOverviewRevenue").equals(Ui.money(0))
                && label(overview, "shiftOverviewDrawer").equals(Ui.money(121_000)),
                "date filter changes the totals without changing the current register snapshot");
        named(overview, JButton.class, "shiftOverviewAll").doClick();
        for (int row = 0; row < table.getRowCount(); row++) if (previous.id().equals(table.getValueAt(row, 0))) {
            table.setRowSelectionInterval(row, row);
            break;
        }
        layout(app);
        render(app, "shift-overview.png");
        named(overview, JButton.class, "shiftOverviewDetail").doClick();
        JTabbedPane tabs = named(app, JTabbedPane.class, "shiftTabs");
        check(tabs.getTitleAt(tabs.getSelectedIndex()).equals("Tiền trong ca")
                && named(app, JTextField.class, "shiftActualCash").getText().equals("118500"),
                "selecting an overview row opens that exact historical shift");
        service.closeShift(cashier, current.id(), 0, "Đã đếm quầy", true);
        tabs.setSelectedIndex(tabs.indexOfTab("Tổng hợp ca"));
        check(label(overview, "shiftOverviewDrawer").equals(Ui.money(0)),
                "after closing, the overview shows an actual zero as the latest cash count");
    }

    private static void csvContract() {
        LocalDateTime time = LocalDateTime.of(2026, 1, 2, 3, 4);
        SalesShift open = new SalesShift("CA_CSV", "NV002", "=USER()", time, null, 0, null, "@note;\"x\"\nnext",
                List.of(), List.of(new ShiftLine("=A1", "+Sữa;\"thử\"", "-Nhóm", "Hộp", 0, 0, 0, 0, 0)));
        ShiftSummary summary = new ShiftSummary(0, 0, 0, 0, 0, 0, 0, 0, null, null);
        String csv = ShiftPanel.csv(open, summary);
        check(csv.contains("\"'=USER()\"") && csv.contains("\"'=A1\"") && csv.contains("\"'+Sữa;\"\"thử\"\"\""),
                "CSV neutralizes formula text and escapes semicolons/quotes");
        check(csv.contains("0;0;0;0;0;0;0;0;0;;;"), "open shift CSV leaves actual cash and difference blank rather than inventing zero counts");
        check(csv.contains("\"'@note;\"\"x\"\"\nnext\""), "CSV safely quotes multiline notes without altering their content");
    }

    private static void density(State initial, Path directory) {
        State[] persisted = {initial.copy()}; persisted[0].salesShifts.clear();
        try (StoreService service = TestAccounts.open(memory(directory, persisted))) {
            Session cashier = login(service, "banhang"); service.openShift(cashier, 0);
            AppPanel app = new AppPanel(service, cashier, () -> { }); app.navigate("Ca bán hàng"); app.setSize(1200, 720); layout(app);
            ShiftPanel panel = named(app, ShiftPanel.class, "shiftPanel");
            JTabbedPane tabs = named(panel, JTabbedPane.class, "shiftTabs"); tabs.setSelectedIndex(1); layout(app);
            JTable table = named(panel, JTable.class, "shiftProductsTable");
            check(table.getRowCount() == 500 && ((JViewport) table.getParent()).getHeight() >= 2 * table.getRowHeight(),
                    "full 500-product ending-stock catalogue keeps a usable compact table");
            check(label(panel, "shiftInvoiceCount").equals("0") && label(panel, "shiftRevenue").equals(Ui.money(0)),
                    "sample paid invoices are not retroactively assigned to the new shift");
            render(app, "shift-products-500.png");
            JTextField actual = named(panel, JTextField.class, "shiftActualCash"); actual.setText("0");
            check(actual.getText().equals("0") && label(panel, "shiftCashDifference").equals(Ui.money(0)),
                    "explicit actual zero previews a balanced empty drawer instead of remaining uncounted");
        } catch (IOException ex) { throw new AssertionError(ex); }
    }

    private static StateStore memory(Path directory, State[] persisted) {
        return new StateStore() {
            @Override public State load() { return persisted[0].copy(); }
            @Override public void save(State next) { persisted[0] = next.copy(); }
            @Override public Path directory() { return directory; }
            @Override public String description() { return "Isolated shift UI fixture"; }
            @Override public void close() { }
        };
    }
    private static Session login(StoreService service, String name) { return service.login(name, TestAccounts.password()); }
    private static String label(Component root, String name) { return named(root, JLabel.class, name).getText(); }
    private static Object cell(JTable table, String id, int column) {
        for (int row = 0; row < table.getRowCount(); row++) if (id.equals(table.getValueAt(row, 0))) return table.getValueAt(row, column);
        throw new AssertionError("Missing product " + id);
    }
    private static <T extends Component> T named(Component parent, Class<T> type, String name) {
        return all(parent, type).stream().filter(child -> name.equals(child.getName())).findFirst().orElseThrow();
    }
    private static <T> List<T> all(Component parent, Class<T> type) {
        List<T> result = new ArrayList<>(); if (type.isInstance(parent)) result.add(type.cast(parent));
        if (parent instanceof Container container) for (Component child : container.getComponents()) result.addAll(all(child, type)); return result;
    }
    private static void layout(Container parent) { parent.doLayout(); for (Component child : parent.getComponents()) if (child instanceof Container nested) layout(nested); }
    private static void visible(Component child, Container root, String label) {
        Rectangle bounds = SwingUtilities.convertRectangle(child, new Rectangle(child.getSize()), root);
        check(bounds.width > 0 && bounds.height > 0 && new Rectangle(root.getSize()).contains(bounds), label + " fits the compact screen");
    }
    private static void render(JComponent root, String filename) {
        BufferedImage image = new BufferedImage(root.getWidth(), root.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics(); graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        root.printAll(graphics); graphics.dispose();
        try { Files.createDirectories(Path.of("build", "previews")); ImageIO.write(image, "png", Path.of("build", "previews", filename).toFile()); }
        catch (IOException ex) { throw new AssertionError(ex); }
    }
    private static void check(boolean condition, String label) { if (!condition) throw new AssertionError(label); checks++; }
}
