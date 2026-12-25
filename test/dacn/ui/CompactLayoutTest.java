package dacn.ui;

import dacn.TestAccounts;

import dacn.model.Models.Customer;
import dacn.model.Models.Session;
import dacn.service.StoreService;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Checks usable controls and checkout space near the minimum desktop size. */
public final class CompactLayoutTest {
    private static final int WIDTH = 1200;
    private static final int HEIGHT = 720;
    private static int checks;
    private static int failures;
    private static int screens;

    private CompactLayoutTest() { }

    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory(Path.of("build"), "compact-layout-");
        Path previews = Path.of("build", "previews");
        Files.createDirectories(previews);
        try (StoreService service = TestAccounts.open(directory)) {
            SwingUtilities.invokeAndWait(() -> {
                Ui.setup();
                String[][] pages = {
                    {"admin", "Tổng quan", "Sản phẩm", "Kho hàng", "Kiểm kê", "Nhà cung cấp", "Khách hàng", "Nhân viên", "Hóa đơn", "Báo cáo", "Khuyến mãi", "Ca bán hàng"},
                    {"banhang", "Tổng quan", "Bán hàng", "Sản phẩm", "Khách hàng", "Hóa đơn", "Ca bán hàng"},
                    {"kho", "Tổng quan", "Sản phẩm", "Kho hàng", "Kiểm kê", "Nhà cung cấp"},
                    {"ketoan", "Tổng quan", "Hóa đơn", "Báo cáo", "Ca bán hàng"}
                };
                for (String[] rolePages : pages) {
                    Session session = service.login(rolePages[0], TestAccounts.password());
                    if (rolePages[0].equals("banhang")) {
                        service.addToDraft(session, "SP001", 1);
                        service.addToDraft(session, "SP002", 2);
                        service.addToDraft(session, "SP003", 1);
                    }
                    AppPanel app = new AppPanel(service, session, () -> { });
                    app.setSize(WIDTH, HEIGHT);
                    for (int page = 1; page < rolePages.length; page++) {
                        app.navigate(rolePages[page]);
                        layout(app);
                        String context = rolePages[0] + " / " + rolePages[page];
                        checkNavigation(app, rolePages, context);
                        checkControls(app, context);
                        checkTabs(app, context);
                        if (rolePages[page].equals("Bán hàng")) {
                            checkCheckout(app);
                            render(app, previews.resolve("compact-sales.png"));
                        } else if (rolePages[0].equals("admin") && rolePages[page].equals("Sản phẩm")) {
                            render(app, previews.resolve("compact-products.png"));
                        } else if (rolePages[0].equals("admin") && rolePages[page].equals("Tổng quan")) {
                            render(app, previews.resolve("compact-dashboard.png"));
                        }
                        screens++;
                    }
                    service.logout(session, true);
                }
            });
        }
        if (failures > 0) throw new AssertionError(failures + " compact layout failures in " + checks + " checks.");
        System.out.println("PASS: " + checks + " compact layout checks on " + screens
                + " role screens at " + WIDTH + "x" + HEIGHT + ". Previews: build/previews/compact-*.png");
    }

    private static void checkNavigation(AppPanel app, String[] rolePages, String context) {
        List<JButton> navigation = new ArrayList<>();
        for (int page = 1; page < rolePages.length; page++) {
            String name = rolePages[page];
            JButton button = findAll(app, JButton.class).stream()
                    .filter(b -> b.getText().equals(name)).findFirst().orElseThrow();
            navigation.add(button);
        }
        check(navigation.stream().allMatch(button -> fullyVisible(button, app)), context + ": every menu item fits");
    }

    private static void checkControls(AppPanel app, String context) {
        List<JComponent> controls = new ArrayList<>();
        collectControls(app, controls);
        for (JComponent control : controls) {
            check(fullyVisible(control, app), context + ": visible " + description(control));
            if (control instanceof JTextField || control instanceof JComboBox<?>) {
                Insets insets = control.getInsets();
                int naturalHeight = Math.max(control.getMinimumSize().height,
                        control.getFontMetrics(control.getFont()).getHeight() + insets.top + insets.bottom);
                check(control.getHeight() >= naturalHeight, context + ": natural field height " + description(control));
            }
        }
        for (int first = 0; first < controls.size(); first++) {
            for (int second = first + 1; second < controls.size(); second++) {
                JComponent a = controls.get(first), b = controls.get(second);
                Rectangle overlap = bounds(a, app).intersection(bounds(b, app));
                check(overlap.isEmpty(), context + ": controls do not overlap: " + description(a) + " / " + description(b));
            }
        }
    }

    private static void checkTabs(AppPanel app, String context) {
        for (JTabbedPane tabs : findAll(app, JTabbedPane.class)) {
            int original = tabs.getSelectedIndex();
            for (int index = 0; index < tabs.getTabCount(); index++) {
                Rectangle header = tabs.getBoundsAt(index);
                Rectangle visible = header == null ? new Rectangle() : header.intersection(new Rectangle(tabs.getSize()));
                // A selected Metal tab paints a two-pixel border above the tab area.
                check(header != null && visible.width >= header.width - 4
                        && visible.height >= tabs.getFontMetrics(tabs.getFont()).getHeight() + 12,
                        context + ": accessible tab " + tabs.getTitleAt(index)
                                + " " + header + " within " + tabs.getSize());
                tabs.setSelectedIndex(index);
                layout(app);
                checkControls(app, context + " / " + tabs.getTitleAt(index));
            }
            tabs.setSelectedIndex(original);
            layout(app);
        }
    }

    private static void checkCheckout(AppPanel app) {
        SalesPanel sales = findAll(app, SalesPanel.class).get(0);
        JTable cart = findAll(sales, JTable.class).stream()
                .filter(table -> table.getColumnCount() == 4 && table.getColumnName(0).equals("Sản phẩm")
                        && table.getColumnName(1).equals("SL")).findFirst().orElseThrow();
        JViewport viewport = (JViewport) cart.getParent();
        check(cart.getRowCount() >= 2, "sale has multiple real draft lines");
        check(viewport.getExtentSize().height >= 2 * cart.getRowHeight()
                && viewport.getViewRect().contains(cart.getCellRect(1, 0, true)), "at least two cart rows are fully visible: extent="
                        + viewport.getExtentSize() + ", rowHeight=" + cart.getRowHeight() + ", row2=" + cart.getCellRect(1, 0, true)
                        + ", view=" + viewport.getViewRect());
        JButton pay = findAll(sales, JButton.class).stream()
                .filter(button -> button.getText().startsWith("Thanh toán &")).findFirst().orElseThrow();
        JTextField received = findAll(sales, JTextField.class).stream()
                .filter(field -> field.getColumns() == 14).findFirst().orElseThrow();
        JComboBox<?> customer = findAll(sales, JComboBox.class).stream()
                .filter(combo -> combo.getItemCount() > 1 && combo.getItemAt(1) instanceof Customer).findFirst().orElseThrow();
        check(fullyVisible(pay, app) && pay.getHeight() >= pay.getPreferredSize().height, "checkout action remains fully usable");
        check(fullyVisible(received, app) && received.getHeight() >= received.getPreferredSize().height,
                "cash received field remains fully usable");
        check(fullyVisible(customer, app) && customer.getHeight() >= customer.getPreferredSize().height,
                "customer selection remains fully usable");
    }

    private static void collectControls(Component component, List<JComponent> result) {
        if (!component.isVisible()) return;
        if (component instanceof JTextField field) { result.add(field); return; }
        if (component instanceof JComboBox<?> combo) { result.add(combo); return; }
        if (component instanceof JButton button && button.getText() != null && !button.getText().isBlank()) {
            result.add(button);
            return;
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) collectControls(child, result);
        }
    }

    private static boolean fullyVisible(Component component, Container root) {
        if (component.getWidth() <= 0 || component.getHeight() <= 0) return false;
        Rectangle rectangle = bounds(component, root);
        for (Container ancestor = component.getParent(); ancestor != null; ancestor = ancestor.getParent()) {
            if (!ancestor.isVisible() || !bounds(ancestor, root).contains(rectangle)) return false;
            if (ancestor == root) return true;
        }
        return false;
    }

    private static Rectangle bounds(Component component, Container root) {
        return SwingUtilities.convertRectangle(component, new Rectangle(component.getSize()), root);
    }

    private static String description(JComponent component) {
        if (component instanceof JButton button) return "button [" + button.getText() + "]";
        if (component instanceof JComboBox<?> combo) return "selection [" + combo.getSelectedItem() + "]";
        if (component instanceof JTextField field) return "input [" + field.getColumns() + " columns]";
        return component.getClass().getSimpleName();
    }

    private static <T> List<T> findAll(Component parent, Class<T> type) {
        List<T> result = new ArrayList<>();
        if (type.isInstance(parent)) result.add(type.cast(parent));
        if (parent instanceof Container container) {
            for (Component child : container.getComponents()) result.addAll(findAll(child, type));
        }
        return result;
    }

    private static void render(JComponent component, Path destination) {
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        component.printAll(graphics);
        graphics.dispose();
        try { ImageIO.write(image, "png", destination.toFile()); }
        catch (IOException error) { throw new IllegalStateException(error); }
    }

    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) if (child instanceof Container nested) layout(nested);
    }

    private static void check(boolean condition, String description) {
        checks++;
        if (!condition) {
            failures++;
            if (failures <= 30) System.err.println("FAIL: " + description);
        }
    }
}
