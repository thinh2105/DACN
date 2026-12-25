package dacn.ui;

import dacn.data.SampleProducts;
import dacn.model.Models.Product;
import dacn.model.Models.ReceiptLine;
import dacn.model.Models.Supplier;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Regression checks for clipped edit forms, without opening any modal dialogs. */
public final class FormLayoutTest {
    private static int checks;
    private static final Path PREVIEWS = Path.of("build", "previews");

    private FormLayoutTest() { }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(PREVIEWS);
        SwingUtilities.invokeAndWait(() -> {
            Ui.setup();
            int previousProductHeight = 0;
            for (float scale : new float[]{1f, 1.5f, 2f}) {
                previousProductHeight = productForm(scale, previousProductHeight);
                importForm(scale);
            }
            receiptEntry();
        });
        System.out.println("PASS: " + checks + " form and receipt checks (font scaling, scrolling, search, quick entry, totals and edits).");
    }

    private static int productForm(float scale, int previousHeight) {
        String scenario = "product " + (int) (scale * 100) + "%";
        Ui.Form form = new Ui.Form();
        JTextField id = Ui.field("SP003", 24);
        id.setEditable(false);
        JTextField stock = Ui.field("96", 24);
        form.addRow("Mã sản phẩm *", id);
        form.addRow("Tên sản phẩm *", Ui.field("Nước suối Lavie 500ml", 24));
        form.addRow("Nhóm hàng *", Ui.field("Sữa & đồ uống", 24));
        form.addRow("Đơn vị tính *", Ui.field("Chai", 24));
        form.addRow("Giá bán (đồng, không dấu phân cách) *", Ui.field("6000", 24));
        form.addRow("Số lượng tồn kho *", stock);
        scaleFonts(form, scale);
        Dimension size = form.getPreferredSize();
        form.setSize(size);
        layout(form);
        check(size.width >= 430, scenario + ": default width is retained");
        check(size.height >= form.getMinimumSize().height, scenario + ": preferred height fits minimum content");
        check(size.height > previousHeight, scenario + ": height adapts when fonts increase");
        check(fullyWithin(form.getComponent(0), form) && form.getComponent(0).getHeight() >= form.getComponent(0).getPreferredSize().height,
                scenario + ": first label remains fully visible");
        check(fullyWithin(stock, form) && stock.getHeight() >= stock.getPreferredSize().height,
                scenario + ": final stock field has its complete natural height");
        check(allChildrenWithin(form), scenario + ": every label and input stays inside the form");
        check("SP003".equals(id.getText()) && "96".equals(stock.getText()), scenario + ": form retains product and stock values");
        render(form, "form-product-" + (int) (scale * 100) + ".png");
        scrolling(form, stock, new Dimension(620, 220), scenario, "form-product-scrolled-" + (int) (scale * 100) + ".png");
        return size.height;
    }

    private static void importForm(float scale) {
        String scenario = "import " + (int) (scale * 100) + "%";
        GoodsReceiptPanel form = receiptForm();
        JTextField search = named(form, "receiptProductSearch", JTextField.class);
        search.setText("SP003*24@5000"); search.postActionEvent();
        search.setText("SP001*12@7000"); search.postActionEvent();
        search.setText("nuoc suoi lavie");
        scaleFonts(form, scale);
        form.setSize(965, 530);
        layout(form);
        for (String name : List.of("receiptSupplier", "receiptProductSearch", "receiptQuantity", "receiptCost", "receiptTotal")) {
            Component field = named(form, name, JComponent.class);
            Rectangle bounds = SwingUtilities.convertRectangle(field, new Rectangle(field.getSize()), form);
            check(new Rectangle(form.getSize()).contains(bounds) && field.getHeight() >= field.getPreferredSize().height
                    && field.getWidth() > 0, scenario + ": visible field " + name);
        }
        for (String name : List.of("receiptProductResults", "receiptDetailTable")) {
            JTable table = named(form, name, JTable.class);
            JViewport view = (JViewport) table.getParent();
            check(view.getViewRect().height >= table.getRowHeight(),
                    scenario + ": at least one complete data row fits in " + name);
            if (scale == 2f) check(((JScrollPane) view.getParent()).getHorizontalScrollBar().isVisible(),
                    scenario + ": can scroll to full-width columns in " + name);
        }
        render(form, "form-import-" + (int) (scale * 100) + ".png");
    }

    private static GoodsReceiptPanel receiptForm() {
        List<Product> products = new ArrayList<>(SampleProducts.additional());
        products.add(new Product("SP001", "Sữa tươi Vinamilk 180ml", "Sữa & đồ uống", "Hộp", 8_000, 100, true));
        products.add(new Product("SP003", "Nước suối Lavie 500ml (mẫu kiểm tra)", "Sữa & đồ uống", "Chai", 6_000, 96, true));
        return new GoodsReceiptPanel(products, List.of(new Supplier("NCC001", "Nhà cung cấp thử", "0000000001", "Kho thử")));
    }

    private static void receiptEntry() {
        GoodsReceiptPanel form = receiptForm();
        JTextField search = named(form, "receiptProductSearch", JTextField.class);
        JTable results = named(form, "receiptProductResults", JTable.class);
        JTable detail = named(form, "receiptDetailTable", JTable.class);
        JTextField quantity = named(form, "receiptQuantity", JTextField.class);
        JTextField cost = named(form, "receiptCost", JTextField.class);
        check(results.getRowCount() == 60, "product lookup caps rendered suggestions");
        search.setText("nuoc suoi lavie"); search.postActionEvent();
        check(named(form, "receiptPickedProduct", JLabel.class).getText().startsWith("SP003"),
                "search without accents selects the matching product");
        quantity.setText("3"); cost.setText("5000"); cost.postActionEvent();
        check(search.getText().isEmpty() && form.receiptLines().getFirst().total() == 15_000,
                "Enter adds the manual line and the lookup is ready for another code");
        search.setText("sp003*2@5000"); search.postActionEvent();
        search.setText("SP003*1@5200"); search.postActionEvent();
        check(form.receiptLines().stream().map(ReceiptLine::quantity).toList().equals(List.of(5, 1)),
                "same product and cost merge while a different cost remains a separate line");
        search.setText("SP001*4"); search.postActionEvent();
        check(quantity.getText().equals("4") && cost.getText().isEmpty(), "partial quick input fills quantity and awaits cost");
        cost.setText("7000"); cost.postActionEvent();
        detail.getRowSorter().toggleSortOrder(0);
        detail.setRowSelectionInterval(0, 0);
        button(form, "Sửa dòng").doClick();
        quantity.setText("6"); cost.postActionEvent();
        check(form.receiptLines().stream().filter(row -> row.productId().equals("SP001")).findFirst().orElseThrow().quantity() == 6,
                "editing a sorted row updates the corresponding line");
        search.setText("SP003*1000000@5000"); search.postActionEvent();
        check(named(form, "receiptMessage", JLabel.class).getText().contains("vượt giới hạn") && detail.getRowCount() == 3,
                "overflowing projected stock leaves the draft intact");
        search.setText("");
        check(named(form, "receiptTotal", JLabel.class).getText().contains("72.200 đ"),
                "receipt total follows edits and grouped lines");
    }

    private static JButton button(Container root, String text) {
        for (Component child : root.getComponents()) {
            if (child instanceof JButton b && text.equals(b.getText())) return b;
            if (child instanceof Container nested) {
                JButton found = button(nested, text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static <T extends Component> T named(Container root, String name, Class<T> type) {
        T found = findNamed(root, name, type);
        if (found == null) throw new AssertionError("Missing receipt control " + name);
        return found;
    }

    private static <T extends Component> T findNamed(Container root, String name, Class<T> type) {
        for (Component child : root.getComponents()) {
            if (name.equals(child.getName()) && type.isInstance(child)) return type.cast(child);
            if (child instanceof Container nested) {
                T found = findNamed(nested, name, type);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void scrolling(Ui.Form form, JComponent lastField, Dimension limit, String scenario, String preview) {
        int naturalHeight = form.getPreferredSize().height;
        JScrollPane scroll = Ui.formScrollPane(form, limit);
        Dimension preferred = scroll.getPreferredSize();
        check(preferred.width <= limit.width && preferred.height <= limit.height, scenario + ": scroll area respects available dimensions");
        scroll.setSize(preferred);
        layout(scroll);
        check(form instanceof Scrollable && ((Scrollable) form).getScrollableTracksViewportWidth(),
                scenario + ": content follows viewport width");
        check(form.getHeight() >= naturalHeight, scenario + ": viewport does not squeeze form height");
        check(scroll.getVerticalScrollBar().isVisible(), scenario + ": tall form offers vertical scrolling");
        form.scrollRectToVisible(lastField.getBounds());
        check(scroll.getViewport().getViewPosition().y > 0, scenario + ": viewport can move to the final field");
        check(scroll.getViewport().getViewRect().contains(lastField.getBounds()), scenario + ": final field can be seen completely");
        render(scroll, preview);
        Component first = form.getComponent(0);
        form.scrollRectToVisible(first.getBounds());
        check(scroll.getViewport().getViewRect().contains(first.getBounds()), scenario + ": first label can be reached again");
    }

    private static boolean allChildrenWithin(Container parent) {
        for (Component child : parent.getComponents()) if (!fullyWithin(child, parent)) return false;
        return true;
    }

    private static boolean fullyWithin(Component child, Container parent) {
        Rectangle bounds = child.getBounds();
        return bounds.width > 0 && bounds.height > 0 && new Rectangle(0, 0, parent.getWidth(), parent.getHeight()).contains(bounds);
    }

    private static void scaleFonts(Component component, float scale) {
        Font font = component.getFont();
        if (font != null) component.setFont(font.deriveFont(font.getSize2D() * scale));
        if (component instanceof Container container) for (Component child : container.getComponents()) scaleFonts(child, scale);
    }

    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) if (child instanceof Container nested) layout(nested);
    }

    private static void render(JComponent component, String filename) {
        BufferedImage image = new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Ui.BG);
        graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        component.printAll(graphics);
        graphics.dispose();
        try { ImageIO.write(image, "png", PREVIEWS.resolve(filename).toFile()); }
        catch (java.io.IOException ex) { throw new IllegalStateException(ex); }
    }

    private static void check(boolean condition, String label) {
        checks++;
        if (!condition) throw new AssertionError(label);
    }
}
