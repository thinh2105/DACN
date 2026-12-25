package dacn.ui;

import dacn.model.Models.Session;
import dacn.service.StoreService;
import java.awt.*;
import java.util.Arrays;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

public final class LoginPanel extends JPanel {
    public LoginPanel(StoreService service, Consumer<Session> onLogin) {
        super(new GridBagLayout());
        setBackground(Ui.BG);
        JPanel card = Ui.white(new GridLayout(1, 2, 0, 0));
        card.setBorder(new EmptyBorder(12, 12, 12, 12));
        card.setPreferredSize(new Dimension(1020, 600));
        JPanel intro = new IntroPanel();
        intro.setLayout(new BorderLayout(0, 24));
        intro.setBorder(new EmptyBorder(32, 32, 28, 32));
        JLabel brand = Ui.label("MiniMart", 25, Ui.GREEN, true);
        brand.setIcon(Ui.icon("bag", 31, Ui.GREEN));
        brand.setIconTextGap(10);
        intro.add(brand, BorderLayout.NORTH);
        JPanel story = Ui.panel(new BorderLayout(0, 14));
        JPanel message = Ui.panel(new BorderLayout(0, 12));
        message.add(Ui.label("<html>Siêu thị nhỏ.<br>Ngày mới thảnh thơi.</html>", 32, Ui.DARK, true), BorderLayout.NORTH);
        message.add(Ui.label("<html>Một nơi để bán hàng, quản lý kho<br>và theo dõi từng chuyển động của cửa hàng.</html>", 13, Ui.MUTED, false), BorderLayout.CENTER);
        story.add(message, BorderLayout.NORTH);
        story.add(new StoreIllustration(), BorderLayout.CENTER);
        intro.add(story, BorderLayout.CENTER);
        JPanel caption = Ui.panel(new BorderLayout(0, 7));
        caption.add(Ui.label("MỌI VIỆC TRONG TẦM TAY", 10, Ui.GREEN, true), BorderLayout.NORTH);
        caption.add(Ui.label("Sản phẩm  ·  Bán hàng  ·  Kho  ·  Báo cáo", 12, Ui.MUTED, false), BorderLayout.SOUTH);
        intro.add(caption, BorderLayout.SOUTH);
        JPanel login = Ui.panel(new BorderLayout(0, 22));
        login.setBorder(new EmptyBorder(36, 34, 30, 30));
        JPanel greeting = Ui.panel(new BorderLayout(0, 10));
        greeting.add(Ui.badge("KHÔNG GIAN LÀM VIỆC", Ui.GREEN, Ui.PALE), BorderLayout.NORTH);
        greeting.add(Ui.label("Chào mừng trở lại!", 26, Ui.DARK, true), BorderLayout.CENTER);
        greeting.add(Ui.label("Đăng nhập để bắt đầu ca làm việc của bạn.", 12, Ui.MUTED, false), BorderLayout.SOUTH);
        login.add(greeting, BorderLayout.NORTH);
        Ui.Form form = new Ui.Form();
        JTextField username = Ui.field("", 20);
        JPasswordField password = Ui.password();
        username.setToolTipText("Nhập tài khoản được cấp cho bạn");
        password.setToolTipText("Nhập mật khẩu đăng nhập");
        form.addRow("Tên đăng nhập", username);
        form.addRow("Mật khẩu", password);
        JLabel error = Ui.label(" ", 12, new Color(177, 59, 47), false);
        JPanel fields = Ui.panel(new BorderLayout(0, 8));
        fields.add(form, BorderLayout.NORTH);
        error.setVerticalAlignment(SwingConstants.TOP);
        fields.add(error, BorderLayout.CENTER);
        login.add(fields, BorderLayout.CENTER);
        JButton submit = Ui.button("Đăng nhập", true, () -> { });
        submit.setIcon(Ui.icon("arrow", 18, Color.WHITE));
        submit.setHorizontalTextPosition(SwingConstants.LEFT);
        submit.setIconTextGap(12);
        for (var listener : submit.getActionListeners()) submit.removeActionListener(listener);
        Runnable authenticate = () -> {
            if (!submit.isEnabled()) return;
            char[] secret = password.getPassword();
            String loginName = username.getText();
            submit.setEnabled(false);
            error.setText("Đang xác thực...");
            new SwingWorker<Session, Void>() {
                @Override protected Session doInBackground() {
                    try { return service.login(loginName, secret); }
                    finally { Arrays.fill(secret, '\0'); }
                }
                @Override protected void done() {
                    submit.setEnabled(true);
                    try { onLogin.accept(get()); }
                    catch (Exception ex) {
                        Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                        error.setText("<html>" + escape(cause.getMessage()) + "</html>");
                        password.setText("");
                        password.requestFocusInWindow();
                    }
                }
            }.execute();
        };
        submit.addActionListener(e -> authenticate.run());
        username.addActionListener(e -> password.requestFocusInWindow());
        password.addActionListener(e -> authenticate.run());
        JPanel bottom = Ui.panel(new BorderLayout(0, 18));
        bottom.add(submit, BorderLayout.NORTH);
        JPanel demo = Ui.rounded(new BorderLayout(0, 5), new Color(247, 248, 251), 14);
        demo.setBorder(new EmptyBorder(12, 14, 12, 14));
        bottom.add(demo, BorderLayout.SOUTH);
        login.add(bottom, BorderLayout.SOUTH);
        card.add(intro);
        card.add(login);
        add(card);
    }

    private static final class IntroPanel extends JPanel {
        IntroPanel() { setOpaque(false); }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setPaint(new GradientPaint(0, 0, new Color(234, 247, 239), getWidth(), getHeight(), new Color(240, 246, 251)));
            g.fillRoundRect(0, 0, getWidth(), getHeight(), 26, 26);
            g.setColor(new Color(255, 255, 255, 100));
            g.fillOval(getWidth() - 145, -80, 240, 240);
            g.fillOval(-80, getHeight() - 155, 230, 230);
            g.dispose();
            super.paintComponent(graphics);
        }
    }

    /** A small vector storefront keeps the login artwork crisp at every display scale. */
    private static final class StoreIllustration extends JComponent {
        StoreIllustration() { setPreferredSize(new Dimension(370, 190)); }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            double scale = Math.min(getWidth() / 370.0, getHeight() / 190.0);
            g.translate((getWidth() - 370 * scale) / 2, (getHeight() - 190 * scale) / 2);
            g.scale(scale, scale);
            g.setColor(new Color(204, 223, 215, 90));
            g.fillOval(56, 168, 270, 17);
            g.setColor(Color.WHITE);
            g.fillRoundRect(84, 47, 212, 127, 18, 18);
            g.setColor(new Color(213, 233, 223));
            g.setStroke(new BasicStroke(1.5f));
            g.drawRoundRect(84, 47, 212, 127, 18, 18);
            g.setColor(Ui.GREEN);
            g.fillRoundRect(100, 30, 180, 34, 12, 12);
            g.setFont(new Font("Segoe UI", Font.BOLD, 14));
            g.setColor(Color.WHITE);
            g.drawString("MiniMart", 158, 52);
            for (int i = 0; i < 8; i++) {
                g.setColor(i % 2 == 0 ? new Color(181, 221, 199) : new Color(234, 246, 238));
                g.fillRoundRect(86 + i * 26, 67, 26, 24, 7, 7);
            }
            g.setColor(new Color(237, 247, 241));
            g.fillRoundRect(103, 100, 105, 56, 7, 7);
            g.setColor(new Color(208, 229, 217));
            g.fillRect(108, 126, 95, 3);
            Color[] goods = {new Color(246, 192, 136), new Color(178, 204, 230), new Color(183, 216, 191)};
            for (int row = 0; row < 2; row++) for (int i = 0; i < 5; i++) {
                g.setColor(goods[(i + row) % goods.length]);
                g.fillRoundRect(111 + i * 18, 106 + row * 25, 12, 17, 3, 3);
            }
            g.setColor(new Color(208, 232, 224));
            g.fillRoundRect(223, 100, 52, 73, 7, 7);
            g.setColor(new Color(239, 249, 247));
            g.fillRoundRect(230, 108, 38, 44, 4, 4);
            g.setColor(Ui.GREEN);
            g.fillOval(259, 144, 4, 4);
            g.setColor(new Color(245, 222, 195));
            g.fillRoundRect(50, 134, 42, 35, 8, 8);
            g.setColor(new Color(223, 189, 145));
            g.drawLine(71, 135, 71, 147);
            g.setColor(new Color(224, 236, 250));
            g.fillRoundRect(269, 110, 91, 36, 12, 12);
            Ui.icon("check", 18, Ui.GREEN).paintIcon(this, g, 279, 118);
            g.setColor(Ui.DARK);
            g.setFont(new Font("Segoe UI", Font.BOLD, 11));
            g.drawString("Sẵn sàng", 303, 126);
            g.setColor(new Color(242, 222, 169));
            g.fillOval(315, 42, 13, 13);
            g.setColor(new Color(178, 213, 193));
            g.fillOval(40, 76, 8, 8);
            g.dispose();
        }
    }
    private static String escape(String value) {
        return value == null ? "Không thể đăng nhập." : value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
