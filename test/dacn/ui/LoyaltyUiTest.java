package dacn.ui;

import dacn.TestAccounts;

import dacn.model.Models.*;
import dacn.service.StoreService;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Exercises the member selector and point-entry flow without accepting a real payment. */
public final class LoyaltyUiTest {
    private static int checks;
    private LoyaltyUiTest() { }

    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory(Path.of("build"), "loyalty-ui-");
        try (StoreService service = TestAccounts.open(directory)) {
            Session cashier = service.login("banhang", TestAccounts.password());
            Session manager = service.login("admin", TestAccounts.password());
            String memberId = service.customers(cashier).get(0).id();
            service.addToDraft(cashier, "SP006", 1);
            service.checkout(cashier, memberId, PaymentMethod.CASH, 165000, true);
            service.saveProduct(manager, new Product("LOYAL_ZERO", "Hàng đổi điểm", "Kiểm thử", "Cái", 1500, 10, true), true);
            service.addToDraft(cashier, "SP001", 2);
            SwingUtilities.invokeAndWait(() -> exercise(service, cashier, memberId));
        }
        System.out.println("PASS: " + checks + " loyalty UI checks (preview, invalid entry, member changes, navigation, net payment, compact layout).");
    }

    private static void exercise(StoreService service, Session cashier, String memberId) {
        Ui.setup();
        AppPanel app = new AppPanel(service, cashier, () -> { });
        app.navigate("Bán hàng");
        app.setSize(1200, 720);
        layout(app);
        SalesPanel sales = all(app, SalesPanel.class).get(0);
        JTextField points = named(sales, "pointsToUse", JTextField.class);
        JTextField cash = named(sales, "received", JTextField.class);
        JLabel total = named(sales, "checkoutTotal", JLabel.class);
        JLabel error = named(sales, "loyaltyError", JLabel.class);
        JComboBox<?> customer = all(sales, JComboBox.class).stream()
                .filter(c -> c.getItemCount() > 1 && c.getItemAt(1) instanceof Customer).findFirst().orElseThrow();
        JComboBox<?> method = all(sales, JComboBox.class).stream()
                .filter(c -> c.getItemAt(0) instanceof PaymentMethod).findFirst().orElseThrow();
        JButton pay = all(sales, JButton.class).stream()
                .filter(b -> b.getText() != null && b.getText().startsWith("Thanh toán &")).findFirst().orElseThrow();
        check(!points.isEnabled() && points.getText().equals("0"), "guest cannot redeem points");
        select(customer, memberId);
        check(points.isEnabled(), "registered member can enter points");
        check(named(sales, "loyaltyBalance", JLabel.class).getText().contains("16"), "earned balance visible");
        points.setText("5");
        check(total.getText().equals(Ui.money(15500)), "five points discount the sixteen-thousand bill by five hundred");
        check(named(sales, "loyaltyPreview", JLabel.class).getText().contains(Ui.money(500)), "discount is explicit");
        check(named(sales, "loyaltyEarned", JLabel.class).getText().contains("+1"), "new points calculated on net amount");
        check(cash.getText().equals("15500") && pay.isEnabled(), "untouched cash field follows the discounted total");
        cash.setText("20000");
        points.setText("6");
        check(cash.getText().equals("20000"), "manual cash is preserved when redemption changes");
        points.setText("17");
        check(!pay.isEnabled() && error.getText().contains("Không đủ điểm"), "overspending is explained inline");
        check(points.getText().equals("17"), "invalid points are retained for correction");
        for (String invalid : List.of("-1", "1.5", "abc", "", "9223372036854775808")) {
            points.setText(invalid);
            check(!pay.isEnabled() && !error.getText().isBlank(), "invalid entry blocks checkout: " + invalid);
            check(points.getText().equals(invalid), "invalid entry is not silently rewritten: " + invalid);
        }
        points.setText("5");
        check(pay.isEnabled(), "correcting points restores checkout");
        method.setSelectedItem(PaymentMethod.TRANSFER);
        app.navigate("Khách hàng");
        JTable members = all(app, JTable.class).get(0);
        check(members.getColumnName(members.getColumnCount() - 1).equals("Điểm thưởng"), "member list includes point balance");
        check(members.getModel().getColumnClass(members.getColumnCount() - 1) == Long.class, "member points sort numerically");
        app.navigate("Bán hàng");
        layout(app);
        check(all(app, SalesPanel.class).get(0) == sales && points.getText().equals("5"), "redemption survives navigation");
        check(cash.getText().equals("20000") && method.getSelectedItem() == PaymentMethod.TRANSFER,
                "payment selections survive navigation with redemption");
        button(sales, "Tải lại").doClick();
        check(points.getText().equals("5") && cash.getText().equals("20000"), "same-member reload preserves pending inputs");
        render(app, "loyalty-sales.png");
        checkVisible(points, app, "redemption input");
        checkVisible(pay, app, "payment action");
        checkVisible(total, app, "net total");
        customer.setSelectedIndex(0);
        check(!points.isEnabled() && points.getText().equals("0") && total.getText().equals(Ui.money(16000)),
                "switching to guest clears discount");
        select(customer, memberId);
        points.setText("5");
        customer.setSelectedIndex(2);
        check(points.getText().equals("0"), "switching between members resets redemption");
        points.setText("1");
        check(!pay.isEnabled(), "another member cannot use the first member's points");
        select(customer, memberId);
        button(sales, "Dùng tối đa").doClick();
        check(points.getText().equals("16") && total.getText().equals(Ui.money(14400)), "maximum uses available prior balance");
        service.discardDraft(cashier);
        service.addToDraft(cashier, "LOYAL_ZERO", 1);
        sales.refreshData();
        button(sales, "Dùng tối đa").doClick();
        check(points.getText().equals("15") && total.getText().equals(Ui.money(0)), "maximum is capped by bill value");
        check(named(sales, "loyaltyEarned", JLabel.class).getText().contains("+0"), "fully redeemed bill earns no new points");
        method.setSelectedItem(PaymentMethod.CASH);
        cash.setText("0");
        check(pay.isEnabled(), "zero-net redemption accepts zero cash");
        cash.setText("bad");
        check(!pay.isEnabled() && cash.getText().equals("bad"), "invalid cash is blocked and preserved");
        cash.setText("9999999999999999");
        check(!pay.isEnabled() && error.getText().contains("vượt giới hạn"), "cash above service limit is blocked inline");
        method.setSelectedItem(PaymentMethod.TRANSFER);
        check(pay.isEnabled(), "noncash payment uses net amount independently of cash text");
        check(service.customers(cashier).stream().filter(c -> c.id().equals(memberId)).findFirst().orElseThrow().points() == 16,
                "all previews leave real balance untouched");
        service.checkout(cashier, memberId, PaymentMethod.TRANSFER, 0, true, 15);
        service.addToDraft(cashier, "LOYAL_ZERO", 1);
        points.setText("2");
        check(!pay.isEnabled() && named(sales, "loyaltyBalance", JLabel.class).getText().contains("Hiện có 1 điểm"),
                "preview reads the latest balance even while the selected combo item is cached");
        button(sales, "Dùng tối đa").doClick();
        check(points.getText().equals("1") && total.getText().equals(Ui.money(1400)),
                "maximum redemption uses the latest balance without requiring a member reload");
    }

    private static void select(JComboBox<?> combo, String id) {
        for (int i = 1; i < combo.getItemCount(); i++) if (combo.getItemAt(i) instanceof Customer c && c.id().equals(id)) {
            combo.setSelectedIndex(i); return;
        }
        throw new AssertionError("Missing member " + id);
    }
    private static JButton button(Component root, String text) {
        return all(root, JButton.class).stream().filter(b -> text.equals(b.getText())).findFirst().orElseThrow();
    }
    private static <T extends Component> T named(Component root, String name, Class<T> type) {
        return all(root, type).stream().filter(c -> name.equals(c.getName())).findFirst().orElseThrow();
    }
    private static <T> List<T> all(Component root, Class<T> type) {
        List<T> found = new ArrayList<>();
        if (type.isInstance(root)) found.add(type.cast(root));
        if (root instanceof Container container) for (Component child : container.getComponents()) found.addAll(all(child, type));
        return found;
    }
    private static void checkVisible(Component child, Container root, String name) {
        Rectangle bounds = SwingUtilities.convertRectangle(child, new Rectangle(child.getSize()), root);
        check(bounds.width > 0 && bounds.height > 0 && new Rectangle(root.getSize()).contains(bounds), name + " fits small window");
    }
    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) if (child instanceof Container nested) layout(nested);
    }
    private static void render(JComponent component, String name) {
        BufferedImage image = new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        component.printAll(g); g.dispose();
        try { Files.createDirectories(Path.of("build", "previews")); ImageIO.write(image, "png", Path.of("build", "previews", name).toFile()); }
        catch (java.io.IOException ex) { throw new IllegalStateException(ex); }
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
