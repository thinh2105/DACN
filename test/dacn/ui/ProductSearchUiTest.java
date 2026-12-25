package dacn.ui;

import dacn.TestAccounts;

import dacn.data.DataStore;
import dacn.data.DataStore.State;
import dacn.data.StateStore;
import dacn.model.Models.*;
import dacn.service.StoreService;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Uses visible search controls on both panels, including refresh and keyboard selection. */
public final class ProductSearchUiTest {
    private static int checks;
    private static final String GROUP = "Nhóm thử A";
    private static final String OTHER_GROUP = "Nhóm thử B";
    private ProductSearchUiTest() { }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("build"));
        Path directory = Files.createTempDirectory(Path.of("build"), "product-search-ui-");
        try (StoreService seed = TestAccounts.open(directory)) { }
        State fixture;
        try (DataStore store = new DataStore(directory)) { fixture = store.load(); }
        fixture.invoices.clear(); fixture.drafts.clear(); fixture.promotions.clear();
        fixture.customers.put("KH001", fixture.customers.get("KH001").withPoints(30));
        fixture.products.put("SX001", new Product("SX001", "Sữa tươi Vinamilk Zeta 500ml", GROUP, "Hộp", 10_000, 30, true));
        fixture.products.put("SX002", new Product("SX002", "Sữa Vinamilk Zeta tươi 1L", GROUP, "Hộp", 12_000, 0, true));
        fixture.products.put("SX003", new Product("SX003", "Nước uống Vinamilk Zeta 500ml", OTHER_GROUP, "Chai", 8_000, 5, true));
        fixture.products.put("SX004", new Product("SX004", "Đường Zeta trắng 1kg", GROUP, "Gói", 20_000, 8, true));
        fixture.products.put("SX005", new Product("SX005", "Sữa tươi Vinamilk Zeta đã ngừng 500ml", GROUP, "Hộp", 10_000, 12, false));
        StateStore memory = new StateStore() {
            @Override public State load() { return fixture.copy(); }
            @Override public void save(State state) { }
            @Override public Path directory() { return directory; }
            @Override public String description() { return "Isolated search UI fixture"; }
            @Override public void close() { }
        };
        try (StoreService service = TestAccounts.open(memory)) {
            Session manager = service.login("admin", TestAccounts.password());
            Session cashier = service.login("banhang", TestAccounts.password());
            service.addToDraft(cashier, "SP003", 1);
            SwingUtilities.invokeAndWait(() -> {
                Ui.setup();
                management(service, manager);
                sales(service, manager, cashier);
            });
        }
        System.out.println("PASS: " + checks + " product search UI checks (ranked results, category/stock intersections, "
                + "keyboard entry, refresh, current records, cart/loyalty preservation and compact layout).");
    }

    private static void management(StoreService service, Session manager) {
        AppPanel app = new AppPanel(service, manager, () -> { });
        app.navigate("Sản phẩm"); app.setSize(1200, 720); layout(app);
        ProductPanel panel = all(app, ProductPanel.class).get(0);
        JTextField search = named(panel, JTextField.class, "productSearch");
        JComboBox<?> group = named(panel, JComboBox.class, "productCategoryFilter");
        JComboBox<?> stock = named(panel, JComboBox.class, "productStockFilter");
        JComboBox<?> status = named(panel, JComboBox.class, "productStatusFilter");
        JTable table = named(panel, JTable.class, "productTable");
        check(table.getRowCount() == service.products(manager).size(), "management initially shows the complete current catalogue");
        check(table.getRowCount() >= 500, "management handles the expanded five-hundred-product catalogue");
        search.setText("zeta vinamilk sua");
        check(ids(table).equals(List.of("SX001", "SX002", "SX005")), "management matches unordered words without Vietnamese marks");
        check(selectedId(table).equals("SX001"), "new query highlights its highest ranked result");
        group.setSelectedItem(GROUP); stock.setSelectedItem("Còn hàng"); status.setSelectedItem("Đang bán");
        check(ids(table).equals(List.of("SX001")), "category, active state and positive stock intersect search results");
        stock.setSelectedItem("Hết hàng");
        check(ids(table).equals(List.of("SX002")), "zero stock remains discoverable with the out-of-stock filter");
        status.setSelectedItem("Ngừng kinh doanh");
        check(table.getRowCount() == 0 && table.getSelectedRow() == -1, "contradictory filters leave no stale selected product");
        stock.setSelectedItem("Còn hàng");
        check(ids(table).equals(List.of("SX005")), "inactive products are searchable only when the selected status allows them");
        button(panel, "productSearchClear").doClick();
        check(search.getText().isEmpty() && group.getSelectedItem().equals(GROUP)
                && stock.getSelectedItem().equals("Còn hàng") && status.getSelectedItem().equals("Ngừng kinh doanh"),
                "clear removes only query text and retains independent filters");
        group.setSelectedIndex(0); stock.setSelectedIndex(0); status.setSelectedIndex(0);
        search.setText("SP 003");
        check(selectedId(table).equals("SP003"), "spaced exact SKU gets keyboard priority in management");
        search.postActionEvent();
        check(selectedId(table).equals("SP003"), "management Enter keeps the visible ranked selection without opening an editor");
        key(search, "ESCAPE");
        check(search.getText().isEmpty(), "Escape clears management search");
        service.saveProduct(manager, new Product("SX006", "Sữa Zeta mới 500ml", "Nhóm vừa tạo", "Hộp", 15_000, 14, true), true);
        byText(panel, "Làm mới").doClick();
        search.setText("SX006");
        check(ids(table).equals(List.of("SX006")), "explicit refresh rebuilds the index for a newly created product");
        check(hasItem(group, "Nhóm vừa tạo"), "refresh updates dynamic category choices");
        service.saveProduct(manager, new Product("SX001", "Sữa tươi Vinamilk Zeta 500ml", GROUP, "Hộp", 16_000, 7, true), false);
        byText(panel, "Làm mới").doClick();
        search.setText("SX001");
        check(table.getValueAt(0, 4).equals(new Ui.Money(16_000)) && table.getValueAt(0, 5).equals(7),
                "refreshed search rows expose current price and stock rather than stale cached records");
        search.setText("zeta");
        render(app, "product-search-management.png");
        visible(search, app, "management search"); visible(group, app, "category filter");
        visible(stock, app, "stock filter"); visible(status, app, "status filter");
    }

    private static void sales(StoreService service, Session manager, Session cashier) {
        AppPanel app = new AppPanel(service, cashier, () -> { });
        app.navigate("Bán hàng"); app.setSize(1200, 720); layout(app);
        SalesPanel panel = all(app, SalesPanel.class).get(0);
        JTextField search = named(panel, JTextField.class, "productSearch");
        JComboBox<?> group = named(panel, JComboBox.class, "salesCategoryFilter");
        JComboBox<?> stock = named(panel, JComboBox.class, "salesStockFilter");
        JTable table = named(panel, JTable.class, "salesProducts");
        JTextField points = named(panel, JTextField.class, "pointsToUse");
        JTextField received = named(panel, JTextField.class, "received");
        JComboBox<?> customer = all(panel, JComboBox.class).stream().filter(c -> c.getItemCount() > 1
                && c.getItemAt(1) instanceof Customer).findFirst().orElseThrow();
        JComboBox<?> payment = all(panel, JComboBox.class).stream().filter(c -> c.getItemAt(0) instanceof PaymentMethod)
                .findFirst().orElseThrow();
        selectCustomer(customer, "KH001"); points.setText("5"); received.setText("100000"); payment.setSelectedItem(PaymentMethod.TRANSFER);
        Draft before = service.draft(cashier);
        search.setText("zeta vinamilk sua");
        check(ids(table).equals(List.of("SX001", "SX002")), "sales search excludes stopped products while supporting unordered words");
        search.setText("zeta 500 ml");
        check(ids(table).equals(List.of("SX001", "SX003", "SX006")), "sales search spans names and separated volume units");
        selectId(table, "SX003");
        search.setText("500 zeta");
        check(selectedId(table).equals("SX001"), "changing query chooses its first ranked match instead of a previous matching selection");
        group.setSelectedItem(GROUP); stock.setSelectedItem("Còn hàng");
        search.setText("vinamilk zeta");
        check(ids(table).equals(List.of("SX001")), "sales group/stock filters intersect the query");
        stock.setSelectedItem("Hết hàng");
        check(ids(table).equals(List.of("SX002")), "sales out-of-stock filter shows exactly the zero-stock matching row");
        search.postActionEvent();
        check(service.draft(cashier).equals(before), "Enter on an out-of-stock result never adds a different hidden product");
        stock.setSelectedItem("Còn hàng");
        search.setText("SP003*5"); search.postActionEvent();
        check(service.draft(cashier).equals(before), "explicit quantity shortcut honors category filters rather than bypassing them");
        group.setSelectedIndex(0); stock.setSelectedIndex(0);
        search.setText("zeta 500"); key(search, "DOWN");
        check(selectedId(table).equals("SX003"), "Down moves the ranked highlight to the next visible search result");
        tableKey(table, "ENTER");
        check(line(service, cashier, "SX003").quantity() == 1 && service.draft(cashier).lines().size() == 2,
                "catalogue Enter adds the keyboard-highlighted visible row");
        search.postActionEvent();
        check(line(service, cashier, "SX003").quantity() == 2,
                "search Enter retains a manually chosen visible result when its query and filters remain unchanged");
        check(points.getText().equals("5") && received.getText().equals("100000")
                && payment.getSelectedItem() == PaymentMethod.TRANSFER && customer.getSelectedItem() instanceof Customer member
                && member.id().equals("KH001"), "searching and adding preserve member, points, payment and manually entered cash");
        search.setText("SP003*5"); search.postActionEvent();
        check(line(service, cashier, "SP003").quantity() == 6, "quantity shorthand still works through the ranked search path");
        search.setText("sp 003"); search.postActionEvent();
        check(line(service, cashier, "SP003").quantity() == 7, "Enter accepts the top visible compact-code result");
        group.setSelectedItem(OTHER_GROUP); stock.setSelectedItem("Sắp hết"); search.setText("zeta");
        check(ids(table).equals(List.of("SX003")), "low stock filter matches quantities one through ten");
        button(panel, "productSearchClear").doClick();
        check(search.getText().isEmpty() && group.getSelectedItem().equals(OTHER_GROUP) && stock.getSelectedItem().equals("Sắp hết"),
                "sales clear button preserves category and stock filters");
        search.setText("zeta"); key(search, "ESCAPE");
        check(search.getText().isEmpty(), "Escape clears sales query");
        group.setSelectedIndex(0); stock.setSelectedIndex(0);
        service.saveProduct(manager, new Product("SX007", "Sữa Zeta mới 1L", "Nhóm mới nhất", "Hộp", 18_000, 11, true), true);
        app.navigate("Khách hàng"); app.navigate("Bán hàng"); layout(app);
        search.setText("SX007");
        check(ids(table).equals(List.of("SX007")) && hasItem(group, "Nhóm mới nhất"), "returning to sales refreshes products and category choices");
        search.setText("SX001");
        check(table.getValueAt(0, 2).equals(new Ui.Money(16_000)) && table.getValueAt(0, 3).equals(7),
                "sales index displays refreshed price and stock");
        check(service.customers(cashier).stream().filter(c -> c.id().equals("KH001")).findFirst().orElseThrow().points() == 30,
                "searching never spends reward points");
        search.setText(""); render(app, "product-search-sales.png");
        visible(search, app, "sales search"); visible(group, app, "sales category"); visible(stock, app, "sales stock");
    }

    private static SaleLine line(StoreService service, Session session, String id) {
        return service.draft(session).lines().stream().filter(l -> l.productId().equals(id)).findFirst().orElseThrow();
    }
    private static List<String> ids(JTable table) {
        List<String> ids = new ArrayList<>(); for (int row = 0; row < table.getRowCount(); row++) ids.add(table.getValueAt(row, 0).toString()); return ids;
    }
    private static String selectedId(JTable table) { return table.getSelectedRow() < 0 ? "" : table.getValueAt(table.getSelectedRow(), 0).toString(); }
    private static void selectId(JTable table, String id) {
        for (int row = 0; row < table.getRowCount(); row++) if (table.getValueAt(row, 0).equals(id)) { table.setRowSelectionInterval(row, row); return; }
        throw new AssertionError("Missing visible product " + id);
    }
    private static void selectCustomer(JComboBox<?> combo, String id) {
        for (int i = 1; i < combo.getItemCount(); i++) if (combo.getItemAt(i) instanceof Customer c && c.id().equals(id)) { combo.setSelectedIndex(i); return; }
        throw new AssertionError("Missing customer " + id);
    }
    private static boolean hasItem(JComboBox<?> combo, String text) {
        for (int i = 0; i < combo.getItemCount(); i++) if (text.equals(combo.getItemAt(i))) return true; return false;
    }
    private static void key(JTextField field, String key) {
        Object binding = field.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(key));
        check(binding != null && field.getActionMap().get(binding) != null, key + " shortcut exists");
        field.getActionMap().get(binding).actionPerformed(new ActionEvent(field, ActionEvent.ACTION_PERFORMED, key));
    }
    private static void tableKey(JTable table, String key) {
        Object binding = table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke(key));
        check(binding != null && table.getActionMap().get(binding) != null, "catalogue " + key + " shortcut exists");
        table.getActionMap().get(binding).actionPerformed(new ActionEvent(table, ActionEvent.ACTION_PERFORMED, key));
    }
    private static JButton byText(Component root, String text) { return all(root, JButton.class).stream().filter(b -> text.equals(b.getText())).findFirst().orElseThrow(); }
    private static JButton button(Component root, String name) { return named(root, JButton.class, name); }
    private static <T extends Component> T named(Component root, Class<T> type, String name) { return all(root, type).stream().filter(c -> name.equals(c.getName())).findFirst().orElseThrow(); }
    private static <T> List<T> all(Component root, Class<T> type) {
        List<T> result = new ArrayList<>(); if (type.isInstance(root)) result.add(type.cast(root));
        if (root instanceof Container container) for (Component child : container.getComponents()) result.addAll(all(child, type)); return result;
    }
    private static void layout(Container container) { container.doLayout(); for (Component child : container.getComponents()) if (child instanceof Container nested) layout(nested); }
    private static void visible(Component child, Container root, String label) {
        Rectangle bounds = SwingUtilities.convertRectangle(child, new Rectangle(child.getSize()), root);
        check(bounds.width > 0 && bounds.height > 0 && new Rectangle(root.getSize()).contains(bounds), label + " fits the compact window");
    }
    private static void render(JComponent component, String name) {
        BufferedImage image = new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics(); g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        component.printAll(g); g.dispose();
        try { Files.createDirectories(Path.of("build", "previews")); ImageIO.write(image, "png", Path.of("build", "previews", name).toFile()); }
        catch (IOException ex) { throw new AssertionError("Cannot write search preview", ex); }
    }
    private static void check(boolean condition, String label) { if (!condition) throw new AssertionError(label); checks++; }
}
