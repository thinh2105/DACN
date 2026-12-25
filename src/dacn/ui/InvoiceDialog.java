package dacn.ui;

import dacn.model.Models.*;
import java.awt.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

public final class InvoiceDialog {
    private record Detail(String label, String value) { }

    private InvoiceDialog() { }

    private static String purchased(SaleLine line) {
        return Ui.number(line.quantity()) + " " + line.unit() + " × " + Ui.money(line.price());
    }

    private static String gift(SaleLine line) {
        return "Tặng " + Ui.number(line.giftQuantity()) + " " + line.unit() + " · " + Ui.money(line.giftCharge())
                + " · Giao " + Ui.number(line.deliveredQuantity()) + " " + line.unit();
    }

    private static List<Detail> invoiceDetails(Invoice invoice) {
        return List.of(new Detail("Thời gian", invoice.createdAt().format(Ui.DATE_TIME)),
                new Detail("Nhân viên", invoice.employeeName()), new Detail("Khách hàng", invoice.customerName()));
    }

    private static List<Detail> charges(Invoice invoice) {
        List<Detail> details = new ArrayList<>();
        details.add(new Detail("Tiền hàng", Ui.money(invoice.merchandiseSubtotal())));
        if (invoice.priceDiscount() > 0) details.add(new Detail("Giảm trực tiếp", "-" + Ui.money(invoice.priceDiscount())));
        if (invoice.discount() > 0) details.add(new Detail("Giảm bằng điểm", "-" + Ui.money(invoice.discount())));
        return details;
    }

    private static List<Detail> payment(Invoice invoice) {
        List<Detail> details = new ArrayList<>();
        details.add(new Detail("Phương thức", invoice.paymentMethod().toString()));
        if (invoice.paymentMethod() == PaymentMethod.CASH) {
            details.add(new Detail("Khách đưa", Ui.money(invoice.received())));
            details.add(new Detail("Tiền thừa", Ui.money(invoice.change())));
        }
        return details;
    }

    private static List<Detail> loyalty(Invoice invoice) {
        return List.of(new Detail("Điểm đã dùng", Ui.number(invoice.pointsUsed())),
                new Detail("Điểm tích thêm", "+" + Ui.number(invoice.pointsEarned())),
                new Detail("Điểm sau mua", Ui.number(invoice.pointsBalanceAfter())));
    }

    private static boolean hasMember(Invoice invoice) {
        return invoice.customerId() != null && !invoice.customerId().isBlank();
    }

    public static String receiptText(Invoice invoice) {
        StringBuilder text = new StringBuilder("MINIMART · HÓA ĐƠN BÁN HÀNG\n");
        text.append(invoice.id()).append(" · Đã thanh toán\n");
        appendDetails(text, invoiceDetails(invoice));
        text.append("\nSẢN PHẨM\n");
        for (SaleLine line : invoice.lines()) {
            text.append(line.productId()).append(" · ").append(line.productName()).append('\n')
                    .append("  Mua ").append(purchased(line)).append('\n');
            if (line.giftQuantity() > 0) text.append("  ").append(gift(line)).append('\n');
            if (!line.promotionName().isBlank()) text.append("  ").append(line.promotionName()).append('\n');
            if (line.priceDiscount() > 0)
                text.append("  Giảm trực tiếp: -").append(Ui.money(line.priceDiscount())).append('\n');
            text.append("  Thành tiền: ").append(Ui.money(line.total())).append('\n');
        }
        text.append("\nTHANH TOÁN\n");
        appendDetails(text, charges(invoice));
        text.append("TỔNG THANH TOÁN: ").append(Ui.money(invoice.total())).append('\n');
        appendDetails(text, payment(invoice));
        if (hasMember(invoice)) {
            text.append("\nĐIỂM THÀNH VIÊN\n");
            appendDetails(text, loyalty(invoice));
        }
        return text.append("\nCảm ơn và hẹn gặp lại!\n").toString();
    }

    private static void appendDetails(StringBuilder text, List<Detail> details) {
        details.forEach(d -> text.append(d.label()).append(": ").append(d.value()).append('\n'));
    }

    static JPanel receiptView(Invoice invoice) {
        ReceiptBody body = new ReceiptBody();
        body.add(header(invoice));
        body.add(Box.createVerticalStrut(10));
        body.add(items(invoice.lines()));
        body.add(Box.createVerticalStrut(10));
        JPanel paymentCard = card(pair("Thanh toán", "", true, Ui.DARK));
        addDetails(paymentCard, charges(invoice));
        paymentCard.add(Box.createVerticalStrut(6));
        addDetails(paymentCard, payment(invoice));
        body.add(paymentCard);
        if (hasMember(invoice)) {
            body.add(Box.createVerticalStrut(10));
            JPanel member = card(pair("Điểm thành viên", "", true, Ui.DARK));
            addDetails(member, loyalty(invoice));
            body.add(member);
        }

        JScrollPane scroll = new JScrollPane(body, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setBackground(Ui.BG);
        scroll.getVerticalScrollBar().setUnitIncrement(20);
        JPanel total = Ui.rounded(new BorderLayout(12, 0), Ui.PALE, 16);
        total.setBorder(new EmptyBorder(10, 14, 10, 14));
        total.add(Ui.label("Tổng thanh toán", 14, Ui.GREEN, true), BorderLayout.CENTER);
        JLabel amount = Ui.label(Ui.money(invoice.total()), 24, Ui.GREEN, true);
        amount.setName("receiptTotal");
        total.add(amount, BorderLayout.EAST);
        JPanel footer = Ui.panel(new BorderLayout());
        footer.setBorder(new EmptyBorder(8, 16, 0, 16));
        footer.add(total);

        JPanel view = new JPanel(new BorderLayout());
        view.setBackground(Ui.BG);
        view.add(scroll, BorderLayout.CENTER);
        view.add(footer, BorderLayout.SOUTH);
        return view;
    }

    private static JPanel header(Invoice invoice) {
        JPanel title = Ui.panel(new BorderLayout(12, 0));
        title.add(literal("Hóa đơn " + invoice.id(), 21, Ui.DARK, true), BorderLayout.CENTER);
        title.add(Ui.badge("Đã thanh toán", Ui.GREEN, Ui.PALE), BorderLayout.EAST);
        JPanel header = card(title);
        addDetails(header, invoiceDetails(invoice));
        return header;
    }

    private static JPanel items(List<SaleLine> lines) {
        JPanel items = card(pair("Sản phẩm", "Thành tiền", true, Ui.DARK));
        for (SaleLine line : lines) {
            JPanel item = Ui.panel(new GridLayout(0, 1, 0, 1));
            item.setAlignmentX(Component.LEFT_ALIGNMENT);
            item.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(1, 0, 0, 0, Ui.LINE), new EmptyBorder(6, 0, 0, 0)));
            item.add(pair(line.productName(), Ui.money(line.total()), true, Ui.DARK));
            item.add(literal(line.productId() + " · Mua " + purchased(line), 12, Ui.MUTED, false));
            if (line.giftQuantity() > 0) item.add(literal(gift(line), 12, Ui.GREEN, true));
            if (line.priceDiscount() > 0) {
                item.add(literal("Giảm trực tiếp " + Ui.money(line.priceDiscount()), 12, Ui.GREEN, true));
            }
            if (!line.promotionName().isBlank()) item.add(literal(line.promotionName(), 11, Ui.MUTED, false));
            items.add(item);
        }
        return items;
    }

    private static JPanel card(JComponent heading) {
        JPanel card = Ui.white(null);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(12, 14, 12, 14));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(heading);
        card.add(Box.createVerticalStrut(6));
        return card;
    }

    private static void addDetails(JPanel card, List<Detail> details) {
        for (Detail detail : details) card.add(pair(detail.label(), detail.value(), false, Ui.MUTED));
    }

    private static JPanel pair(String name, String value, boolean bold, Color color) {
        JPanel row = Ui.panel(new BorderLayout(8, 0));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        int fontSize = bold ? 13 : 12;
        row.add(literal(name, fontSize, color, bold), bold ? BorderLayout.CENTER : BorderLayout.WEST);
        if (!value.isEmpty()) {
            JLabel right = literal(value, fontSize, Ui.DARK, bold);
            right.setHorizontalAlignment(SwingConstants.RIGHT);
            row.add(right, bold ? BorderLayout.EAST : BorderLayout.CENTER);
        }
        return row;
    }

    private static JLabel literal(String value, int size, Color color, boolean bold) {
        JLabel label = Ui.label("", size, color, bold);
        label.putClientProperty("html.disable", Boolean.TRUE);
        label.setText(value);
        label.setToolTipText(value);
        return label;
    }

    private static final class ReceiptBody extends JPanel implements Scrollable {
        ReceiptBody() {
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setOpaque(false);
            setBorder(new EmptyBorder(14, 16, 2, 16));
        }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle area, int orientation, int direction) { return 20; }
        @Override public int getScrollableBlockIncrement(Rectangle area, int orientation, int direction) { return Math.max(20, area.height - 20); }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    public static void show(Component owner, Invoice invoice) {
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(owner), "Hóa đơn " + invoice.id(),
                Dialog.ModalityType.APPLICATION_MODAL);
        JTextArea text = new JTextArea(receiptText(invoice));
        text.setEditable(false);
        text.setFont(new Font("Monospaced", Font.PLAIN, 13));
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setMargin(new Insets(10, 12, 10, 12));
        dialog.add(receiptView(invoice), BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        actions.setBackground(Ui.BG);
        actions.setBorder(new EmptyBorder(0, 8, 4, 8));
        actions.add(Ui.button("In hóa đơn", true, () -> {
            try { text.print(); }
            catch (java.awt.print.PrinterException ex) {
                Ui.error(dialog, new IllegalStateException("Không in được. Kiểm tra máy in và in lại từ mục Hóa đơn.", ex));
            }
        }));
        actions.add(Ui.button("Lưu bản TXT", false, () -> {
            JFileChooser chooser = new JFileChooser();
            chooser.setSelectedFile(new java.io.File(invoice.id() + ".txt"));
            if (chooser.showSaveDialog(dialog) == JFileChooser.APPROVE_OPTION) {
                var file = chooser.getSelectedFile().toPath();
                if (Files.exists(file) && !Ui.confirm(dialog, "File đã tồn tại. Ghi đè?")) return;
                try { Files.writeString(file, text.getText(), StandardCharsets.UTF_8); }
                catch (IOException ex) { throw new IllegalStateException("Không lưu được hóa đơn: " + ex.getMessage(), ex); }
                Ui.info(dialog, "Đã lưu hóa đơn: " + file.toAbsolutePath());
            }
        }));
        actions.add(Ui.button("Đóng", false, dialog::dispose));
        dialog.add(actions, BorderLayout.SOUTH);
        Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        dialog.setMinimumSize(new Dimension(Math.min(500, usable.width), Math.min(385, usable.height)));
        dialog.setSize(Math.min(600, usable.width), Math.min(680, usable.height));
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }
}
