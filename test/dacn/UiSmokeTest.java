package dacn;

import dacn.model.Models.Session;
import dacn.service.StoreService;
import dacn.ui.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Khởi tạo và render mọi màn hình mà không mở cửa sổ trên máy người dùng. */
public final class UiSmokeTest {
    private UiSmokeTest() { }
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory(Path.of("build"), "ui-test-");
        Path previews = Path.of("build", "previews");
        Files.createDirectories(previews);
        try (StoreService service = TestAccounts.open(directory)) {
            SwingUtilities.invokeAndWait(() -> {
                Ui.setup();
                render(new LoginPanel(service, s -> { }), previews.resolve("login.png"));
                String[][] pages = {
                    {"admin", "Tổng quan", "Sản phẩm", "Kho hàng", "Kiểm kê", "Nhà cung cấp", "Khách hàng", "Nhân viên", "Hóa đơn", "Báo cáo", "Khuyến mãi", "Ca bán hàng"},
                    {"banhang", "Tổng quan", "Bán hàng", "Sản phẩm", "Khách hàng", "Hóa đơn", "Ca bán hàng"},
                    {"kho", "Tổng quan", "Sản phẩm", "Kho hàng", "Kiểm kê", "Nhà cung cấp"},
                    {"ketoan", "Tổng quan", "Hóa đơn", "Báo cáo", "Ca bán hàng"}
                };
                int screens = 1;
                for (String[] row : pages) {
                    Session session = service.login(row[0], TestAccounts.password());
                    AppPanel app = new AppPanel(service, session, () -> { });
                    for (int i = 1; i < row.length; i++) {
                        app.navigate(row[i]);
                        render(app, previews.resolve(row[0] + "-" + i + ".png"));
                        screens++;
                    }
                    service.logout(session, true);
                }
                System.out.println("PASS: " + screens + " UI screens rendered. Previews: build/previews");
            });
        }
    }
    private static void render(JComponent component, Path output) {
        component.setSize(1360, 820);
        layout(component);
        BufferedImage image = new BufferedImage(1360, 820, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        component.printAll(graphics);
        graphics.dispose();
        try { ImageIO.write(image, "png", output.toFile()); }
        catch (java.io.IOException ex) { throw new IllegalStateException(ex); }
    }
    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) if (child instanceof Container nested) layout(nested);
    }
}
