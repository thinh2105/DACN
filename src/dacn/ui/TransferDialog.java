package dacn.ui;

import dacn.payment.VietQr;
import dacn.payment.VietQr.Account;
import java.awt.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Optional;
import java.util.Properties;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

final class TransferDialog {
    private static final Path SETTINGS = Path.of("config", "transfer.properties");

    private TransferDialog() { }

    static Optional<Account> configuredAccount() {
        Properties values = loadSettings();
        if (!"true".equals(values.getProperty("enabled"))) return Optional.empty();
        try { return Optional.of(account(values)); }
        catch (IllegalArgumentException ex) {
            throw new IllegalStateException("Thiết lập VietQR chưa hợp lệ. Nhờ quản lý kiểm tra lại. " + ex.getMessage(), ex);
        }
    }

    static void configure(Component owner) {
        Properties values = loadSettings();
        JCheckBox enabled = new JCheckBox("Dùng VietQR khi thanh toán chuyển khoản", "true".equals(values.getProperty("enabled")));
        JTextField bankName = Ui.field(values.getProperty("bank", ""), 25);
        JTextField bin = Ui.field(values.getProperty("bin", ""), 25);
        JTextField number = Ui.field(values.getProperty("account", ""), 25);
        JTextField holder = Ui.field(values.getProperty("holder", ""), 25);
        Ui.Form form = new Ui.Form();
        form.addRow("Chế độ tại quầy", enabled);
        form.addRow("Tên ngân hàng", bankName);
        form.addRow("Mã BIN ngân hàng (6 số)", bin);
        form.addRow("Số tài khoản nhận", number);
        form.addRow("Tên chủ tài khoản", holder);
        if (Ui.edit(owner, "Thiết lập VietQR", form, () -> {
            Properties updated = new Properties();
            updated.setProperty("enabled", Boolean.toString(enabled.isSelected()));
            updated.setProperty("bank", bankName.getText().strip());
            updated.setProperty("bin", bin.getText().strip());
            updated.setProperty("account", number.getText().strip());
            updated.setProperty("holder", holder.getText().strip());
            if (enabled.isSelected()) account(updated);
            saveSettings(updated);
        })) Ui.info(owner, enabled.isSelected() ? "Đã lưu tài khoản nhận VietQR." : "Đã lưu chế độ chuyển khoản mô phỏng.");
    }

    private static Account account(Properties values) {
        return new Account(values.getProperty("bank", ""), values.getProperty("bin", ""),
                values.getProperty("account", ""), values.getProperty("holder", ""));
    }

    private static Properties loadSettings() {
        Properties values = new Properties();
        try (var reader = Files.newBufferedReader(SETTINGS, StandardCharsets.UTF_8)) {
            values.load(reader);
        } catch (NoSuchFileException ex) {
            return values;
        } catch (IOException | IllegalArgumentException ex) {
            throw new IllegalStateException("Không đọc được thiết lập VietQR tại " + SETTINGS + ".", ex);
        }
        return values;
    }

    private static void saveSettings(Properties values) {
        try {
            Files.createDirectories(SETTINGS.getParent());
            Path temporary = Files.createTempFile(SETTINGS.getParent(), "transfer-", ".tmp");
            try {
                try (var writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                    values.store(writer, "MiniMart VietQR");
                }
                try { Files.move(temporary, SETTINGS, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
                catch (AtomicMoveNotSupportedException ex) { Files.move(temporary, SETTINGS, StandardCopyOption.REPLACE_EXISTING); }
            } finally { Files.deleteIfExists(temporary); }
        } catch (IOException ex) {
            throw new IllegalStateException("Không lưu được thiết lập VietQR tại " + SETTINGS + ".", ex);
        }
    }

    static boolean confirm(Component owner, Account account, long amount, String reference) {
        JPanel panel = Ui.white(new BorderLayout(0, 10));
        panel.setBorder(new EmptyBorder(10, 14, 10, 14));
        JLabel total = Ui.label(Ui.money(amount), 26, Ui.GREEN, true);
        total.setHorizontalAlignment(SwingConstants.CENTER);
        panel.add(total, BorderLayout.NORTH);
        panel.add(new JLabel(new ImageIcon(VietQr.image(account, amount, reference))), BorderLayout.CENTER);
        JPanel details = Ui.panel(new GridLayout(0, 1, 0, 3));
        details.add(Ui.label("Ngân hàng: " + account.bankName(), 12, Ui.DARK, false));
        details.add(Ui.label("Tài khoản: " + account.number(), 13, Ui.DARK, true));
        details.add(Ui.label("Chủ tài khoản: " + account.holder(), 12, Ui.DARK, false));
        details.add(Ui.label("Nội dung: " + reference, 12, Ui.DARK, false));
        JCheckBox checked = new JCheckBox("Đã đối chiếu số tiền và nội dung trong tài khoản.");
        checked.setOpaque(false);
        details.add(checked);
        panel.add(details, BorderLayout.SOUTH);
        JButton confirm = Ui.button("Chốt hóa đơn", true, () -> { });
        confirm.setEnabled(false);
        checked.addActionListener(e -> confirm.setEnabled(checked.isSelected()));
        JButton back = Ui.button("Quay lại", false, () -> { });
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(owner),
                "Chuyển khoản VietQR", Dialog.ModalityType.APPLICATION_MODAL);
        boolean[] accepted = {false};
        confirm.addActionListener(e -> { if (checked.isSelected()) { accepted[0] = true; dialog.dispose(); } });
        back.addActionListener(e -> dialog.dispose());
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.add(panel, BorderLayout.CENTER);
        dialog.add(Ui.flow(back, confirm), BorderLayout.SOUTH);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
        return accepted[0];
    }
}
