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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Exercises promotion screens on the EDT without opening modal dialogs. */
public final class PromotionUiTest {
    private static int checks;
    private static final LocalDate TODAY = LocalDate.now();

    private PromotionUiTest() { }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("build"));
        Path directory = Files.createTempDirectory(Path.of("build"), "promotion-ui-test-");
        try (StoreService seeded = TestAccounts.open(directory)) { }
        State initial;
        try (DataStore store = new DataStore(directory)) { initial = store.load(); }
        initial.promotions.clear();
        initial.invoices.clear();
        initial.drafts.clear();
        initial.customers.put("KH001", initial.customers.get("KH001").withPoints(1_000));
        StateStore memory = new StateStore() {
            @Override public State load() { return initial.copy(); }
            @Override public void save(State state) { }
            @Override public Path directory() { return directory; }
            @Override public String description() { return "Isolated promotion UI fixture"; }
            @Override public void close() { }
        };
        try (StoreService service = TestAccounts.open(memory)) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            Session warehouse = login(service, "kho");
            Session accountant = login(service, "ketoan");
            prepare(service, manager);
            service.addToDraft(cashier, "PM_UI_GIFT", 2);
            SwingUtilities.invokeAndWait(() -> {
                Ui.setup();
                roleNavigation(service, manager, cashier, warehouse, accountant);
                promotionTable(service, manager);
                salePreview(service, manager, cashier);
                receiptLayout();
            });
        }
        System.out.println("PASS: " + checks + " promotion UI checks (manager navigation, filters, dates, "
                + "gift details, loyalty stacking, live refresh, previews).");
    }

    private static void receiptLayout() {
        SaleLine oreo = new SaleLine("SP004", "Bánh Oreo 133g", "Gói", 22_000, 2, 1, 22_000, "Mua 2 tặng 1");
        Invoice invoice = new Invoice("HD000122", LocalDateTime.of(2026, 11, 30, 23, 42), "NV002",
                "Thu ngân mẫu", "", "Khách lẻ", List.of(oreo), PaymentMethod.CASH, 50_000);
        JPanel view = InvoiceDialog.receiptView(invoice);
        preview(view, "hoa-don-oreo.png", 580, 510);
        List<JLabel> receiptLabels = findAll(view, JLabel.class);
        List<String> labels = receiptLabels.stream().map(JLabel::getText).toList();
        check(labels.contains("SP004 · Mua 2 Gói × 22.000 đ") && labels.contains("Tặng 1 Gói · 0 đ · Giao 3 Gói")
                && named(view, JLabel.class, "receiptTotal").getText().equals(Ui.money(44_000))
                && labels.contains(Ui.money(6_000)) && !labels.contains("Giảm trực tiếp"),
                "receipt view separates free gifts, paid units, cash change and total");
        JLabel products = receiptLabels.stream().filter(label -> label.getText().equals("Sản phẩm")).findFirst().orElseThrow();
        JLabel item = receiptLabels.stream().filter(label -> label.getText().equals(oreo.productName())).findFirst().orElseThrow();
        check(SwingUtilities.convertPoint(products, 0, 0, view).x == SwingUtilities.convertPoint(item, 0, 0, view).x,
                "receipt item names align with the product column heading");
        Invoice longInvoice = new Invoice("HD000123", invoice.createdAt(), invoice.employeeId(),
                invoice.employeeName(), "", invoice.customerName(), Collections.nCopies(35, oreo),
                PaymentMethod.CARD, 1_540_000);
        JPanel longView = InvoiceDialog.receiptView(longInvoice);
        longView.setSize(500, 390);
        layout(longView);
        JScrollPane scroll = findAll(longView, JScrollPane.class).getFirst();
        JLabel total = named(longView, JLabel.class, "receiptTotal");
        Rectangle totalBounds = SwingUtilities.convertRectangle(total, new Rectangle(total.getSize()), longView);
        check(scroll.getVerticalScrollBar().isVisible() && total.getWidth() > 0
                && new Rectangle(longView.getSize()).contains(totalBounds) && totalBounds.y >= scroll.getHeight(),
                "long receipt scrolls the detail and keeps the total outside the scroll pane");
    }

    private static void prepare(StoreService service, Session manager) {
        for (String id : List.of("PM_UI_GIFT", "PM_UI_FUTURE", "PM_UI_PAST", "PM_UI_DISABLED")) {
            service.saveProduct(manager, new Product(id, "Hàng thử " + id, "Kiểm thử", "Cái", 8_000, 50, true), true);
        }
        service.savePromotion(manager, new Promotion("KM_UI_GIFT", "Mua hai tặng một", "PM_UI_GIFT",
                PromotionType.BUY_X_GET_Y, 2, 1, 0, TODAY.minusDays(1), TODAY.plusDays(5), true), true);
        service.savePromotion(manager, new Promotion("KM_UI_FUTURE", "Đợt giảm tiền sắp tới", "PM_UI_FUTURE",
                PromotionType.AMOUNT_OFF, 3, 0, 25_000, TODAY.plusDays(10), TODAY.plusDays(20), true), true);
        service.savePromotion(manager, new Promotion("KM_UI_PAST", "Đợt phần trăm đã kết thúc", "PM_UI_PAST",
                PromotionType.PERCENT_OFF, 3, 0, 10, TODAY.minusDays(10), TODAY.minusDays(5), true), true);
        service.savePromotion(manager, new Promotion("KM_UI_DISABLED", "Chương trình đã tắt", "PM_UI_DISABLED",
                PromotionType.AMOUNT_OFF, 1, 0, 500, TODAY.minusDays(3), TODAY.plusDays(10), false), true);
    }

    private static void roleNavigation(StoreService service, Session manager, Session... otherRoles) {
        AppPanel managerApp = new AppPanel(service, manager, () -> { });
        check(buttons(managerApp, "Khuyến mãi").size() == 1, "manager sees promotion navigation");
        managerApp.navigate("Khuyến mãi");
        check(findAll(managerApp, PromotionsPanel.class).size() == 1, "manager navigation opens promotion management");
        for (Session denied : otherRoles) {
            AppPanel app = new AppPanel(service, denied, () -> { });
            check(buttons(app, "Khuyến mãi").isEmpty(), "other roles do not see promotion management menu");
            fails(() -> app.navigate("Khuyến mãi"), "direct promotion navigation enforces role");
            fails(() -> new PromotionsPanel(service, denied), "direct panel construction enforces role");
        }
    }

    private static void promotionTable(StoreService service, Session manager) {
        AppPanel app = new AppPanel(service, manager, () -> { });
        app.navigate("Khuyến mãi");
        PromotionsPanel panel = findAll(app, PromotionsPanel.class).get(0);
        JTable table = named(panel, JTable.class, "promotionsTable");
        JTextField search = named(panel, JTextField.class, "promotionSearch");
        JComboBox<?> status = named(panel, JComboBox.class, "promotionStatus");
        check(table.getRowCount() == 4 && table.getColumnCount() == 7, "promotion table displays all configured offers");
        check(table.getValueAt(row(table, "KM_UI_GIFT"), 3).toString().contains("Mua 2 tặng 1"),
                "gift rule is readable in management table");
        check(table.getValueAt(row(table, "KM_UI_FUTURE"), 3).toString().contains("25.000"),
                "fixed reduction rule shows formatted amount");
        check(table.getValueAt(row(table, "KM_UI_PAST"), 3).toString().contains("10%"),
                "percentage reduction rule shows percentage");
        check(table.getValueAt(0, 4) instanceof LocalDate && table.getValueAt(0, 5) instanceof LocalDate,
                "promotion dates remain typed for chronological sorting");
        table.getRowSorter().toggleSortOrder(4);
        check(table.getValueAt(0, 0).equals("KM_UI_PAST"), "promotion dates sort ascending chronologically");
        table.getRowSorter().toggleSortOrder(4);
        check(table.getValueAt(0, 0).equals("KM_UI_FUTURE"), "promotion dates sort descending chronologically");
        Component date = table.prepareRenderer(table.getCellRenderer(0, 4), 0, 4);
        check(date instanceof JLabel label && label.getText().matches("\\d{2}/\\d{2}/\\d{4}"),
                "promotion dates display in Vietnamese date format");
        for (String state : List.of("Đang áp dụng", "Sắp bắt đầu", "Đã kết thúc", "Đã tắt")) {
            status.setSelectedItem(state);
            check(table.getRowCount() == 1 && table.getValueAt(0, 6).equals(state), "status filter: " + state);
        }
        status.setSelectedIndex(0);
        search.setText("PM_UI_GIFT");
        check(table.getRowCount() == 1 && table.getValueAt(0, 0).equals("KM_UI_GIFT"),
                "promotion search matches product code");
        search.setText("Đợt phần trăm");
        check(table.getRowCount() == 1 && table.getValueAt(0, 0).equals("KM_UI_PAST"),
                "promotion search matches Vietnamese program name");
        search.setText("");
        check(buttons(panel, "+ Thêm khuyến mãi").size() == 1
                && buttons(panel, "Sửa khuyến mãi").size() == 1
                && buttons(panel, "Bật / tắt khuyến mãi").size() == 1,
                "management screen exposes add, edit and toggle controls");
        service.setPromotionActive(manager, "KM_UI_DISABLED", true);
        buttons(panel, "Làm mới").get(0).doClick();
        check(table.getValueAt(row(table, "KM_UI_DISABLED"), 6).equals("Đang áp dụng"),
                "refresh reloads manager configuration changes");
        service.setPromotionActive(manager, "KM_UI_DISABLED", false);
        buttons(panel, "Làm mới").get(0).doClick();
        preview(app, "promotions-manager.png", 1_390, 850);
    }

    private static void salePreview(StoreService service, Session manager, Session cashier) {
        AppPanel app = new AppPanel(service, cashier, () -> { });
        app.navigate("Bán hàng");
        SalesPanel sales = findAll(app, SalesPanel.class).get(0);
        JTable cart = findAll(sales, JTable.class).stream()
                .filter(t -> t.getColumnCount() == 4 && t.getColumnName(0).equals("Sản phẩm")
                        && t.getColumnName(1).equals("SL")).findFirst().orElseThrow();
        JLabel summary = named(sales, JLabel.class, "promotionPreview");
        JLabel total = named(sales, JLabel.class, "checkoutTotal");
        check(cart.getRowCount() == 1 && cart.getValueAt(0, 1).equals(2),
                "cart keeps paid quantity numeric and distinct from gifted units");
        check(summary.getText().contains("Tặng 1 SP (trị giá " + Ui.money(8_000) + ")"),
                "sale summary shows gift quantity and gift value");
        check(total.getText().equals(Ui.money(16_000)), "gift offer charges only two paid units");
        Component rendered = cart.prepareRenderer(cart.getCellRenderer(0, 0), 0, 0);
        check(rendered instanceof JComponent cell && cell.getToolTipText().contains("Mua 2")
                && cell.getToolTipText().contains("Tặng 1") && cell.getToolTipText().contains("Giao 3")
                && cell.getToolTipText().contains("Mua hai tặng một"),
                "cart tooltip explains paid, gift, delivered quantities and promotion name");
        check(findAll(rendered, JLabel.class).stream().anyMatch(l -> l.isVisible() && l.getText().contains("Tặng 1")),
                "gift information is visible in the cart row");
        rendered.setSize(cart.getCellRect(0, 0, false).getSize());
        layout(rendered);
        check(findAll(rendered, JLabel.class).stream().filter(Component::isVisible)
                .allMatch(l -> l.getHeight() >= l.getPreferredSize().height && l.getY() + l.getHeight() <= rendered.getHeight()),
                "both lines of gift cart renderer fit inside row height");

        JComboBox<?> customers = findAll(sales, JComboBox.class).stream()
                .filter(c -> c.getItemCount() > 1 && c.getItemAt(1) instanceof Customer).findFirst().orElseThrow();
        for (int i = 0; i < customers.getItemCount(); i++) {
            if (customers.getItemAt(i) instanceof Customer member && member.id().equals("KH001")) customers.setSelectedIndex(i);
        }
        JTextField points = named(sales, JTextField.class, "pointsToUse");
        points.setText("50");
        check(total.getText().equals(Ui.money(11_000)), "member point input stacks after gift promotion");
        check(named(sales, JLabel.class, "loyaltyPreview").getText().equals("Tiền hàng: " + Ui.money(16_000)
                + " · Giảm điểm: " + Ui.money(5_000)), "sale preview separates paid goods and the points discount");
        check(named(sales, JLabel.class, "loyaltyEarned").getText().contains("+1"),
                "earned point preview follows net after promotion and redemption");
        buttons(sales, "Dùng tối đa").get(0).doClick();
        check(points.getText().equals("160") && total.getText().equals(Ui.money(0)),
                "maximum redemption is capped by promotional net rather than gross with gifts");
        check(named(sales, JLabel.class, "loyaltyEarned").getText().contains("+0"),
                "full redemption preview awards zero new points");
        points.setText("50");
        preview(app, "promotion-sale-gift.png", 1_390, 850);

        app.navigate("Khách hàng");
        service.setPromotionActive(manager, "KM_UI_GIFT", false);
        app.navigate("Bán hàng");
        check(findAll(app, SalesPanel.class).get(0) == sales && points.getText().equals("50"),
                "returning to sales retains current form and redemption input");
        check(summary.getText().equals("Chưa có ưu đãi trong giỏ"),
                "returning to sales refreshes gift state after manager disables offer");
        app.navigate("Khách hàng");
        service.savePromotion(manager, new Promotion("KM_UI_GIFT", "Mua hai giảm bốn nghìn", "PM_UI_GIFT",
                PromotionType.AMOUNT_OFF, 2, 0, 4_000, TODAY.minusDays(1), TODAY.plusDays(5), true), false);
        app.navigate("Bán hàng");
        check(total.getText().equals(Ui.money(7_000)) && summary.getText().contains(Ui.money(4_000)),
                "open sale refreshes current fixed reduction and net after manager edits promotion");
        Component changed = cart.prepareRenderer(cart.getCellRenderer(0, 0), 0, 0);
        check(findAll(changed, JLabel.class).stream().anyMatch(l -> l.isVisible() && l.getText().contains("Ưu đãi")),
                "fixed discount details replace stale gift text in cart renderer");
    }

    private static int row(JTable table, String id) {
        for (int row = 0; row < table.getRowCount(); row++) if (table.getValueAt(row, 0).equals(id)) return row;
        throw new AssertionError("Missing promotion row: " + id);
    }

    private static void preview(Component component, String filename, int width, int height) {
        component.setSize(width, height);
        layout(component);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Ui.BG);
        graphics.fillRect(0, 0, width, height);
        component.printAll(graphics);
        graphics.dispose();
        try {
            Path directory = Path.of("build", "previews");
            Files.createDirectories(directory);
            ImageIO.write(image, "png", directory.resolve(filename).toFile());
        } catch (IOException ex) { throw new AssertionError("Cannot write preview", ex); }
    }

    private static void layout(Component component) {
        if (component instanceof Container container) {
            container.doLayout();
            for (Component child : container.getComponents()) layout(child);
        }
    }

    private static <T extends Component> T named(Component parent, Class<T> type, String name) {
        return findAll(parent, type).stream().filter(c -> name.equals(c.getName())).findFirst().orElseThrow();
    }

    private static List<JButton> buttons(Component parent, String text) {
        return findAll(parent, JButton.class).stream().filter(b -> text.equals(b.getText())).toList();
    }

    private static <T> List<T> findAll(Component parent, Class<T> type) {
        List<T> found = new ArrayList<>();
        if (type.isInstance(parent)) found.add(type.cast(parent));
        if (parent instanceof Container container) for (Component child : container.getComponents()) found.addAll(findAll(child, type));
        return found;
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
        catch (IllegalArgumentException expected) { checks++; return; }
        throw new AssertionError("Expected rejection: " + label);
    }
}
