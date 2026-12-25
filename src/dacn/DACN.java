package dacn;

import dacn.model.Models.*;
import dacn.service.StoreService;
import dacn.data.Stores;
import dacn.ui.*;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import javax.swing.*;

/** Điểm chạy Java Application trong NetBeans: Run Project (F6). */
public final class DACN {
    private DACN() { }
    public static void main(String[] args) {
        Ui.setup();
        try {
            StoreService service = new StoreService(
                    Stores.configured(Path.of(System.getProperty("dacn.data.dir", "data"))),
                    DACN::initialPassword);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try { service.close(); } catch (IOException ignored) { }
            }, "minimart-close"));
            SwingUtilities.invokeLater(() -> new Window(service).setVisible(true));
        } catch (Exception ex) {
            SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(null,
                    "Không thể mở ứng dụng.\n" + ex.getMessage(), "MiniMart", JOptionPane.ERROR_MESSAGE));
        }
    }

    private static char[] initialPassword(String username) throws IOException {
        FutureTask<char[]> prompt = new FutureTask<>(() -> {
            JPasswordField password = new JPasswordField(24);
            JPasswordField confirm = new JPasswordField(24);
            JPanel form = new JPanel(new GridLayout(0, 1, 0, 4));
            form.add(new JLabel("Tài khoản " + username + " · Mật khẩu mới (12–128 ký tự)"));
            form.add(password);
            form.add(new JLabel("Nhập lại mật khẩu"));
            form.add(confirm);
            while (JOptionPane.showConfirmDialog(null, form, "Khởi tạo MiniMart",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
                char[] first = password.getPassword();
                char[] second = confirm.getPassword();
                boolean valid = first.length >= 12 && first.length <= 128 && Arrays.equals(first, second);
                Arrays.fill(second, (char) 0);
                password.setText("");
                confirm.setText("");
                if (valid) return first;
                Arrays.fill(first, (char) 0);
                JOptionPane.showMessageDialog(null, "Kiểm tra độ dài và nhập hai mật khẩu giống nhau.");
            }
            return null;
        });
        SwingUtilities.invokeLater(prompt);
        try {
            return prompt.get();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Đã dừng khởi tạo tài khoản.", ex);
        } catch (ExecutionException ex) {
            throw new IOException("Không thể mở hộp thoại đặt mật khẩu.", ex.getCause());
        }
    }

    private static final class Window extends JFrame {
        private final StoreService service;
        private Session session;
        Window(StoreService service) {
            super("MiniMart · Quản lý siêu thị mini · Nhóm 12");
            this.service = service;
            setSize(1360, 860);
            setMinimumSize(new Dimension(1200, 760));
            setLocationRelativeTo(null);
            setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            addWindowListener(new WindowAdapter() {
                @Override public void windowClosing(WindowEvent event) { Ui.act(Window.this, () -> leave(true)); }
            });
            login();
        }
        private void login() {
            session = null;
            setContentPane(new LoginPanel(service, value -> {
                session = value;
                setContentPane(new AppPanel(service, value, () -> leave(false)));
                revalidate(); repaint();
            }));
            revalidate(); repaint();
        }
        private void leave(boolean close) {
            if (session != null) {
                boolean cashier = service.currentUser(session).role().allows(Permission.SELL);
                boolean pending = cashier && !service.draft(session).lines().isEmpty();
                SalesShift active = cashier ? service.activeShift(session) : null;
                if (pending || active != null) {
                    String message = pending ? "Có hóa đơn chưa thanh toán; tiếp tục sẽ hủy hóa đơn này.\n" : "";
                    if (active != null) message += "Ca " + active.id() + " chưa chốt và sẽ được giữ để tiếp tục.\n"
                            + "Bạn có thể quay lại mục Ca bán hàng để chốt và bàn giao quầy.\n";
                    if (!Ui.confirm(this, message + "Tiếp tục " + (close ? "đóng ứng dụng" : "đăng xuất") + "?")) return;
                }
                service.logout(session, true);
                session = null;
            }
            if (close) {
                try { service.close(); }
                catch (IOException ex) { throw new IllegalStateException("Không đóng được file dữ liệu.", ex); }
                dispose();
            } else login();
        }
    }
}
