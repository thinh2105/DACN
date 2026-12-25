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
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Exercises the actual quantity controls and keyboard shortcuts without showing dialogs. */
public final class CartQuantityUiTest {
    private static int checks;
    private static final String ITEM_A = "Q_UI_A";
    private static final String ITEM_B = "Q_UI_B";
    private CartQuantityUiTest() { }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("build"));
        Path directory = Files.createTempDirectory(Path.of("build"), "cart-quantity-ui-");
        try (StoreService seeded = TestAccounts.open(directory)) { }
        State fixture;
        try (DataStore store = new DataStore(directory)) { fixture = store.load(); }
        fixture.drafts.clear(); fixture.invoices.clear(); fixture.promotions.clear();
        fixture.products.put(ITEM_A, new Product(ITEM_A, "Hàng thử A", "Kiểm thử", "Hộp", 10_000, 20, true));
        fixture.products.put(ITEM_B, new Product(ITEM_B, "Hàng thử B", "Kiểm thử", "Gói", 5_000, 50, true));
        fixture.customers.put("KH001", fixture.customers.get("KH001").withPoints(100));
        fixture.promotions.put("KM_Q_UI", new Promotion("KM_Q_UI", "Mua hai tặng một", ITEM_A,
                PromotionType.BUY_X_GET_Y, 2, 1, 0, LocalDate.now().minusDays(1), LocalDate.now().plusDays(1), true));
        fixture.drafts.put("NV002", new Draft("NV002", "", List.of(
                new SaleLine(ITEM_A, "Hàng thử A", "Hộp", 10_000, 2),
                new SaleLine(ITEM_B, "Hàng thử B", "Gói", 5_000, 1))));
        StateStore memory = new StateStore() {
            @Override public State load() { return fixture.copy(); }
            @Override public void save(State updated) { }
            @Override public Path directory() { return directory; }
            @Override public String description() { return "Isolated quantity UI fixture"; }
            @Override public void close() { }
        };
        try (StoreService service = TestAccounts.open(memory)) {
            Session cashier = service.login("banhang", TestAccounts.password());
            SwingUtilities.invokeAndWait(() -> exercise(service, cashier));
        }
        System.out.println("PASS: " + checks + " cart quantity UI checks (symbols, direct input, sorted selection, "
                + "promotion repricing, invalid entries, loyalty preservation, shortcuts and compact layout).");
    }

    private static void exercise(StoreService service, Session cashier) {
        Ui.setup();
        AppPanel app = new AppPanel(service, cashier, () -> { });
        app.navigate("Bán hàng");
        app.setSize(1200, 720); layout(app);
        SalesPanel sales = all(app, SalesPanel.class).get(0);
        JTable cart = all(sales, JTable.class).stream().filter(t -> t.getColumnName(0).equals("Sản phẩm")
                && t.getColumnName(1).equals("SL")).findFirst().orElseThrow();
        JTextField amount = named(sales, JTextField.class, "cartQuantity");
        JButton minus = named(sales, JButton.class, "cartDecrease");
        JButton plus = named(sales, JButton.class, "cartIncrease");
        JTextField points = named(sales, JTextField.class, "pointsToUse");
        JTextField received = named(sales, JTextField.class, "received");
        JLabel total = named(sales, JLabel.class, "checkoutTotal");
        JButton pay = all(sales, JButton.class).stream().filter(b -> b.getText() != null
                && b.getText().startsWith("Thanh toán &")).findFirst().orElseThrow();
        JComboBox<?> customer = all(sales, JComboBox.class).stream().filter(c -> c.getItemCount() > 1
                && c.getItemAt(1) instanceof Customer).findFirst().orElseThrow();
        JComboBox<?> method = all(sales, JComboBox.class).stream().filter(c -> c.getItemAt(0) instanceof PaymentMethod)
                .findFirst().orElseThrow();
        check(!minus.isEnabled() && !plus.isEnabled() && !amount.isEnabled(), "quantity controls wait for a cart selection");
        selectCustomer(customer, "KH001");
        points.setText("10");
        received.setText("100000");
        method.setSelectedItem(PaymentMethod.TRANSFER);
        cart.getRowSorter().toggleSortOrder(1);
        selectProduct(cart, "Hàng thử A");
        check(amount.getText().equals("2") && plus.isEnabled() && minus.isEnabled(), "selected row fills paid quantity editor");
        plus.doClick();
        check(line(service, cashier, ITEM_A).quantity() == 3 && line(service, cashier, ITEM_A).giftQuantity() == 1,
                "plus edits the selected sorted row rather than the first model row");
        check(line(service, cashier, ITEM_B).quantity() == 1, "sorted edit leaves other product unchanged");
        check(selectedName(cart).equals("Hàng thử A") && amount.getText().equals("3"), "plus preserves product selection after sorting changes");
        plus.doClick();
        check(line(service, cashier, ITEM_A).quantity() == 4 && line(service, cashier, ITEM_A).giftQuantity() == 2,
                "plus recalculates the second free-product group");
        minus.doClick();
        check(line(service, cashier, ITEM_A).quantity() == 3 && line(service, cashier, ITEM_A).giftQuantity() == 1,
                "minus recalculates gift quantity immediately");
        amount.setText("5");
        check(line(service, cashier, ITEM_A).quantity() == 3, "typing quantity does not persist partial keystrokes");
        amount.postActionEvent();
        check(line(service, cashier, ITEM_A).quantity() == 5 && line(service, cashier, ITEM_A).giftQuantity() == 2,
                "Enter sets an absolute paid quantity in one operation");
        check(total.getText().equals(Ui.money(54_000)), "promotion and point discounts follow the edited quantity");
        check(points.getText().equals("10") && received.getText().equals("100000")
                && method.getSelectedItem() == PaymentMethod.TRANSFER && customer.getSelectedItem() instanceof Customer member
                && member.id().equals("KH001"), "editing preserves member, redemption, payment and manual cash inputs");
        check(service.products(cashier).stream().filter(p -> p.id().equals(ITEM_A)).findFirst().orElseThrow().stock() == 20
                && service.customers(cashier).stream().filter(c -> c.id().equals("KH001")).findFirst().orElseThrow().points() == 100,
                "quantity previews do not consume stock or reward points");
        Draft accepted = service.draft(cashier);
        for (String invalid : List.of("abc", "-1", "1.5", "", "1000001")) {
            amount.setText(invalid);
            amount.postActionEvent();
            check(amount.getText().equals(invalid) && service.draft(cashier).equals(accepted),
                    "invalid absolute quantity remains editable and leaves accepted cart untouched: " + invalid);
            check(!pay.isEnabled(), "invalid pending quantity blocks checkout: " + invalid);
        }
        amount.setText("14"); amount.postActionEvent();
        check(!pay.isEnabled() && amount.getText().equals("14") && service.draft(cashier).equals(accepted),
                "physical stock includes gifts and an excessive edit stays uncommitted");
        points.setText("11");
        check(!pay.isEnabled() && amount.getText().equals("14"), "other checkout inputs cannot bypass an invalid quantity");
        points.setText("10");
        amount.setText("6"); amount.postActionEvent();
        check(pay.isEnabled() && line(service, cashier, ITEM_A).quantity() == 6, "corrected quantity restores checkout");
        app.navigate("Khách hàng"); app.navigate("Bán hàng"); layout(app);
        check(all(app, SalesPanel.class).get(0) == sales && selectedName(cart).equals("Hàng thử A")
                && amount.getText().equals("6"), "navigation retains edited quantity and selected product");
        check(points.getText().equals("10") && received.getText().equals("100000"), "navigation preserves checkout inputs after editing");
        render(app, "cart-quantity.png");
        visible(amount, app, "absolute quantity editor"); visible(minus, app, "minus button"); visible(plus, app, "plus button");
        JViewport viewport = (JViewport) cart.getParent();
        check(viewport.getExtentSize().height >= cart.getRowHeight() * 2, "compact cart retains space for two complete product rows");
        amount.setText("1"); amount.postActionEvent();
        minus.doClick();
        check(service.draft(cashier).lines().stream().noneMatch(l -> l.productId().equals(ITEM_A))
                && line(service, cashier, ITEM_B).quantity() == 1, "minus from one removes only the selected cart line");
        check(!minus.isEnabled() && !plus.isEnabled() && !amount.isEnabled(), "removed selection disables quantity controls");
        selectProduct(cart, "Hàng thử B");
        amount.setText("0"); amount.postActionEvent();
        check(service.draft(cashier).lines().isEmpty(), "direct zero quantity removes the final cart line");
        check(!pay.isEnabled(), "empty cart cannot be paid");
        shorthand(sales, service, cashier);
    }

    private static void shorthand(SalesPanel sales, StoreService service, Session cashier) {
        JTextField search = all(sales, JTextField.class).stream().filter(f -> "productSearch".equals(f.getName()))
                .findFirst().orElseGet(() -> all(sales, JTextField.class).stream().filter(f -> f.getColumns() == 21).findFirst().orElseThrow());
        search.setText("SP003*5"); search.postActionEvent();
        check(line(service, cashier, "SP003").quantity() == 5, "SKU star quantity adds five units with one Enter");
        search.setText(" sp003 * 3 "); search.postActionEvent();
        check(line(service, cashier, "SP003").quantity() == 8, "shortcut accepts case-insensitive SKU and surrounding spaces");
        Draft before = service.draft(cashier);
        for (String invalid : List.of("SP003*0", "SP003*abc", "SP003**2", "*2", "DOES_NOT_EXIST*2")) {
            search.setText(invalid); search.postActionEvent();
            check(service.draft(cashier).equals(before), "malformed or unknown shortcut does not add a fallback product: " + invalid);
        }
    }

    private static SaleLine line(StoreService service, Session session, String id) {
        return service.draft(session).lines().stream().filter(l -> l.productId().equals(id)).findFirst().orElseThrow();
    }
    private static void selectCustomer(JComboBox<?> combo, String id) {
        for (int i = 1; i < combo.getItemCount(); i++) if (combo.getItemAt(i) instanceof Customer c && c.id().equals(id)) {
            combo.setSelectedIndex(i); return;
        }
        throw new AssertionError("Missing member " + id);
    }
    private static void selectProduct(JTable table, String name) {
        for (int i = 0; i < table.getRowCount(); i++) if (table.getValueAt(i, 0).equals(name)) {
            table.setRowSelectionInterval(i, i); return;
        }
        throw new AssertionError("Missing cart item " + name);
    }
    private static String selectedName(JTable table) {
        return table.getSelectedRow() < 0 ? "" : table.getValueAt(table.getSelectedRow(), 0).toString();
    }
    private static <T extends Component> T named(Component parent, Class<T> type, String name) {
        return all(parent, type).stream().filter(c -> name.equals(c.getName())).findFirst().orElseThrow();
    }
    private static <T> List<T> all(Component parent, Class<T> type) {
        List<T> found = new ArrayList<>();
        if (type.isInstance(parent)) found.add(type.cast(parent));
        if (parent instanceof Container container) for (Component child : container.getComponents()) found.addAll(all(child, type));
        return found;
    }
    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) if (child instanceof Container nested) layout(nested);
    }
    private static void visible(Component child, Container root, String label) {
        Rectangle bounds = SwingUtilities.convertRectangle(child, new Rectangle(child.getSize()), root);
        check(bounds.width > 0 && bounds.height > 0 && new Rectangle(root.getSize()).contains(bounds), label + " fits small window");
    }
    private static void render(JComponent component, String filename) {
        BufferedImage image = new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        component.printAll(graphics); graphics.dispose();
        try { Files.createDirectories(Path.of("build", "previews")); ImageIO.write(image, "png", Path.of("build", "previews", filename).toFile()); }
        catch (IOException ex) { throw new AssertionError("Cannot write quantity preview", ex); }
    }
    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        checks++;
    }
}
