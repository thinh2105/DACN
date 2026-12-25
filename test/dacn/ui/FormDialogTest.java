package dacn.ui;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Native window layout without showing dialogs or touching application data. */
public final class FormDialogTest {
    private static int checks;
    private FormDialogTest() { }

    public static void main(String[] args) throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("SKIP: native dialog geometry needs a desktop; run FormLayoutTest for headless checks.");
            return;
        }
        Files.createDirectories(Path.of("build", "previews"));
        SwingUtilities.invokeAndWait(() -> {
            Ui.setup();
            for (int percent : new int[]{100, 150, 200}) checkDialog(percent);
        });
        System.out.println("PASS: " + checks + " native dialog checks (screen bounds, full stock field, OK/Cancel access).");
    }

    private static void checkDialog(int percent) {
        Ui.Form form = new Ui.Form();
        String[] titles = {"Mã sản phẩm *", "Tên sản phẩm *", "Nhóm hàng *", "Đơn vị tính *",
                "Giá bán (đồng, không dấu phân cách) *", "Số lượng tồn kho *"};
        String[] values = {"SP003", "Nước suối Lavie 500ml", "Sữa & đồ uống", "Chai", "6000", "96"};
        JTextField stock = null;
        for (int i = 0; i < titles.length; i++) {
            JTextField field = Ui.field(values[i], 24);
            field.setEditable(i != 0);
            form.addRow(titles[i], field);
            stock = field;
        }
        for (Component component : form.getComponents()) component.setFont(component.getFont().deriveFont(
                component.getFont().getSize2D() * percent / 100f));
        Ui.FormDialog editor = Ui.createFormDialog(null, "Sửa sản phẩm", form);
        try {
            JDialog dialog = editor.dialog();
            dialog.validate();
            layout(dialog.getContentPane());
            Rectangle work = new Rectangle(dialog.getGraphicsConfiguration().getBounds());
            Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(dialog.getGraphicsConfiguration());
            work.x += insets.left; work.y += insets.top;
            work.width -= insets.left + insets.right; work.height -= insets.top + insets.bottom;
            check(work.contains(dialog.getBounds()), "dialog fits desktop at " + percent);
            check(!dialog.isVisible(), "test dialog remains hidden");
            JScrollPane scroll = findAll(editor.options(), JScrollPane.class).get(0);
            Rectangle firstLabel = form.getComponent(0).getBounds();
            check(firstLabel.y >= 0 && firstLabel.height > 0, "first label has its full row");
            check(stock.getHeight() >= stock.getPreferredSize().height, "stock input retains full height");
            form.scrollRectToVisible(stock.getBounds());
            check(scroll.getViewport().getViewRect().contains(stock.getBounds()), "entire stock field reachable");
            check(stock.getText().equals("96"), "stock value unchanged");
            List<JButton> buttons = findAll(editor.options(), JButton.class).stream()
                    .filter(button -> button.getText() != null && !button.getText().isBlank()).toList();
            check(buttons.size() == 2, "OK and Cancel available");
            Rectangle content = new Rectangle(0, 0, editor.options().getWidth(), editor.options().getHeight());
            for (JButton button : buttons) check(content.contains(SwingUtilities.convertRectangle(
                    button.getParent(), button.getBounds(), editor.options())), "dialog action button is inside content bounds");
            BufferedImage image = new BufferedImage(editor.options().getWidth(), editor.options().getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            editor.options().printAll(graphics);
            graphics.dispose();
            try { ImageIO.write(image, "png", Path.of("build", "previews", "product-dialog-" + percent + ".png").toFile()); }
            catch (java.io.IOException ex) { throw new IllegalStateException(ex); }
        } finally { editor.dialog().dispose(); }
    }

    private static <T> List<T> findAll(Component parent, Class<T> type) {
        List<T> result = new ArrayList<>();
        if (type.isInstance(parent)) result.add(type.cast(parent));
        if (parent instanceof Container container) for (Component child : container.getComponents()) result.addAll(findAll(child, type));
        return result;
    }
    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) if (child instanceof Container nested) layout(nested);
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
