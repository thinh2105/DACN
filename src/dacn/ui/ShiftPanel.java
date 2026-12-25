package dacn.ui;

import dacn.model.Models.*;
import dacn.service.StoreService;
import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** Cash reconciliation and immutable sales/stock history for one employee's shift. */
final class ShiftPanel extends JPanel {
    private record Choice(String id, String label) { @Override public String toString() { return label; } }
    private final StoreService service;
    private final Session session;
    private final Staff staff;
    private final boolean cashier;
    private final JComboBox<Choice> shifts = new JComboBox<>();
    private final JTextField opening = Ui.field("0", 10);
    private final JTextField actual = Ui.field("", 10);
    private final JTextField note = Ui.field("", 20);
    private final JTextField search = Ui.searchField(24, "Tìm mã, tên hoặc nhóm hàng…");
    private final JComboBox<String> productFilter = new JComboBox<>(new String[]{"Tất cả mặt hàng", "Đã bán / tặng", "Còn hàng", "Hết hàng"});
    private final JLabel status = narrowLabel("Chưa có ca bán hàng.", 12, Ui.GREEN, true);
    private final JLabel message = narrowLabel(" ", 11, Ui.MUTED, false);
    private final JLabel invoiceCount = Ui.label("0", 21, Ui.DARK, true);
    private final JLabel soldUnits = Ui.label("0", 21, Ui.DARK, true);
    private final JLabel revenue = Ui.label("0 đ", 21, Ui.DARK, true);
    private final JLabel expectedCash = Ui.label("0 đ", 21, Ui.GREEN, true);
    private final JLabel giftUnits = Ui.label("Hàng tặng: 0", 10, Ui.MUTED, false);
    private final JLabel openingValue = Ui.label("—", 13, Ui.DARK, true);
    private final JLabel cashValue = Ui.label("—", 13, Ui.DARK, true);
    private final JLabel transferValue = Ui.label("—", 13, Ui.DARK, true);
    private final JLabel cardValue = Ui.label("—", 13, Ui.DARK, true);
    private final JPanel historicalCards = fact("Thu bằng thẻ (lịch sử)", cardValue);
    private final JLabel actualValue = Ui.label("Chưa đếm", 13, Ui.DARK, true);
    private final JLabel difference = Ui.label("Chưa đếm", 13, Ui.MUTED, true);
    private final JButton open = Ui.button("Mở ca", true, this::openShift);
    private final JButton close = Ui.button("Chốt ca", true, this::closeShift);
    private final JButton reset = Ui.button("Nhập lại", false, this::resetEditor);
    private final JButton export = Ui.button("Xuất CSV", false, this::exportShift);
    private final JButton reload = Ui.button("Tải lại", false, this::refresh);
    private JPanel openingControls;
    private final Ui.Grid<ShiftLine> products = new Ui.Grid<>(
            new String[]{"Mã SP", "Sản phẩm", "Đơn vị", "Đầu ca", "Đã bán", "Tặng", "Còn lại", "Doanh thu"},
            line -> new Object[]{line.productId(), line.productName(), line.unit(), line.openingStock(),
                    line.soldQuantity(), line.giftQuantity(), line.remainingStock(), new Ui.Money(line.revenue())});
    private SalesShift selected;
    private ShiftSummary summary;
    private boolean updating;
    private boolean dirty;

    ShiftPanel(StoreService service, Session session) {
        super(new BorderLayout(0, 10));
        setOpaque(false);
        this.service = service; this.session = session;
        staff = service.currentUser(session); cashier = staff.role().allows(Permission.SELL);
        setName("shiftPanel"); shifts.setName("shiftSelector");
        opening.setName("shiftOpeningCash"); actual.setName("shiftActualCash"); note.setName("shiftCloseNote");
        open.setName("shiftOpen"); close.setName("shiftClose"); reset.setName("shiftReset");
        export.setName("shiftExport"); reload.setName("shiftRefresh"); message.setName("shiftMessage");
        invoiceCount.setName("shiftInvoiceCount"); soldUnits.setName("shiftSoldUnits");
        revenue.setName("shiftRevenue"); expectedCash.setName("shiftExpectedCash"); difference.setName("shiftCashDifference");
        search.setName("shiftProductSearch"); productFilter.setName("shiftProductFilter"); products.table.setName("shiftProductsTable");
        JPanel top = Ui.panel(new BorderLayout(0, 9));
        JPanel toolbar = Ui.panel(new BorderLayout(8, 0));
        toolbar.add(shifts, BorderLayout.CENTER);
        toolbar.add(Ui.flow(reload, export), BorderLayout.EAST);
        top.add(toolbar, BorderLayout.NORTH);
        JPanel metrics = Ui.panel(new GridLayout(1, 4, 9, 0));
        metrics.add(metric("HÓA ĐƠN", invoiceCount, Ui.label("Đã thanh toán trong ca", 10, Ui.MUTED, false)));
        metrics.add(metric("HÀNG ĐÃ BÁN", soldUnits, giftUnits));
        metrics.add(metric("DOANH THU", revenue, Ui.label("Sau khuyến mãi và đổi điểm", 10, Ui.MUTED, false)));
        metrics.add(metric("TIỀN QUẦY DỰ KIẾN", expectedCash, Ui.label("Đầu ca + doanh thu tiền mặt", 10, Ui.MUTED, false)));
        top.add(metrics, BorderLayout.CENTER); top.add(status, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);
        JTabbedPane tabs = new JTabbedPane(); tabs.setName("shiftTabs");
        tabs.addTab("Tiền trong ca", cashPanel());
        tabs.addTab("Hàng bán / tồn cuối", productPanel());
        if (staff.role().allows(Permission.REPORTS)) {
            ShiftOverviewPanel overview = new ShiftOverviewPanel(service, session, id -> showShiftDetails(tabs, id));
            tabs.insertTab("Tổng hợp ca", null, overview, null, 0);
            tabs.setSelectedComponent(overview);
            top.setVisible(false);
            message.setVisible(false);
            tabs.addChangeListener(event -> {
                boolean showingOverview = tabs.getSelectedComponent() == overview;
                top.setVisible(!showingOverview);
                message.setVisible(!showingOverview);
                if (showingOverview) overview.refresh();
                revalidate();
            });
        }
        add(tabs, BorderLayout.CENTER);
        add(message, BorderLayout.SOUTH);
        products.table.setRowHeight(38);
        products.table.getColumnModel().getColumn(0).setPreferredWidth(80);
        products.table.getColumnModel().getColumn(1).setPreferredWidth(225);
        products.table.getColumnModel().getColumn(7).setPreferredWidth(125);
        actual.setToolTipText("Nhập số tiền mặt đếm thực tế tại quầy, kể cả 0.");
        opening.setToolTipText("Tiền mặt có sẵn tại quầy trước khi bắt đầu ca, nhập số nguyên đồng.");
        note.setToolTipText("Ghi lý do nếu tiền mặt thực tế bị thừa hoặc thiếu.");
        shifts.addActionListener(event -> { if (!updating) selectionChanged(); });
        Ui.onChange(actual, this::editorChanged); Ui.onChange(note, this::editorChanged);
        Ui.onChange(search, this::refreshProducts); productFilter.addActionListener(event -> refreshProducts());
        opening.addActionListener(event -> openShift());
        actual.addActionListener(event -> closeShift());
        refresh();
    }

    private void showShiftDetails(JTabbedPane tabs, String id) {
        refresh();
        for (int i = 0; i < shifts.getItemCount(); i++) {
            if (shifts.getItemAt(i).id().equals(id)) {
                shifts.setSelectedIndex(i);
                tabs.setSelectedIndex(tabs.indexOfTab("Tiền trong ca"));
                return;
            }
        }
        throw new IllegalArgumentException("Không tìm thấy ca bán hàng " + id + ".");
    }

    private JPanel cashPanel() {
        JPanel panel = Ui.white(new BorderLayout(0, 10)); panel.setBorder(new EmptyBorder(12, 14, 12, 14));
        JPanel start = Ui.panel(new BorderLayout(9, 0));
        openingControls = start;
        JPanel fields = Ui.panel(new FlowLayout(FlowLayout.LEFT, 7, 0));
        fields.add(Ui.label("Tiền mặt đầu ca", 12, Ui.MUTED, true)); fields.add(opening); fields.add(open);
        start.add(fields, BorderLayout.WEST);
        JLabel hint = narrowLabel("Tiền lẻ / tiền bàn giao trước khi bán.", 11, Ui.MUTED, false);
        start.add(hint, BorderLayout.CENTER); panel.add(start, BorderLayout.NORTH);
        JPanel facts = Ui.panel(new GridLayout(3, 2, 20, 6));
        facts.add(fact("Tiền mặt đầu ca", openingValue)); facts.add(fact("Thu bằng tiền mặt", cashValue));
        facts.add(fact("Thu bằng chuyển khoản", transferValue)); facts.add(historicalCards);
        facts.add(fact("Tiền đếm thực tế", actualValue)); facts.add(fact("Thừa / thiếu tiền mặt", difference));
        panel.add(facts, BorderLayout.CENTER);
        JPanel finish = Ui.panel(new BorderLayout(0, 7));
        JLabel policy = narrowLabel("Tiền quầy dự kiến = tiền đầu ca + tiền bán hàng bằng tiền mặt sau khi trả tiền thừa.", 11, Ui.MUTED, false);
        policy.setToolTipText("Chỉ tiền bán hàng thu bằng tiền mặt được cộng vào tiền quầy dự kiến.");
        finish.add(policy, BorderLayout.NORTH);
        JPanel inputs = Ui.panel(new GridBagLayout());
        addInput(inputs, Ui.label("Tiền đếm thực tế *", 11, Ui.MUTED, true), 0, 0);
        addInput(inputs, actual, 1, 0);
        addInput(inputs, Ui.label("Ghi chú", 11, Ui.MUTED, true), 2, 0);
        addInput(inputs, note, 3, 1);
        addInput(inputs, reset, 4, 0); addInput(inputs, close, 5, 0);
        finish.add(inputs, BorderLayout.CENTER); panel.add(finish, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel productPanel() {
        JPanel panel = Ui.panel(new BorderLayout(0, 8));
        JPanel filters = Ui.panel(new BorderLayout(8, 0));
        filters.add(search, BorderLayout.CENTER); filters.add(productFilter, BorderLayout.EAST);
        productFilter.setPreferredSize(new Dimension(195, productFilter.getPreferredSize().height));
        JPanel heading = Ui.panel(new BorderLayout(0, 6));
        heading.add(filters, BorderLayout.NORTH);
        JLabel hint = narrowLabel("Còn lại là tồn kho hệ thống của cửa hàng; không phải số kiểm đếm thực tế của nhân viên.", 11, Ui.MUTED, false);
        heading.add(hint, BorderLayout.SOUTH); panel.add(heading, BorderLayout.NORTH);
        panel.add(products, BorderLayout.CENTER); return panel;
    }

    private static void addInput(JPanel parent, Component child, int x, double weight) {
        GridBagConstraints c = new GridBagConstraints(); c.gridx = x; c.gridy = 0; c.weightx = weight;
        c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(0, x == 0 ? 0 : 7, 0, 0); parent.add(child, c);
    }

    private static JLabel narrowLabel(String text, int size, Color color, boolean bold) {
        JLabel label = new JLabel(text) {
            @Override public Dimension getPreferredSize() { return new Dimension(10, super.getPreferredSize().height); }
        };
        label.setFont(new Font("Segoe UI", bold ? Font.BOLD : Font.PLAIN, size)); label.setForeground(color);
        label.setToolTipText(text); return label;
    }

    private static JPanel fact(String text, JLabel value) {
        JPanel panel = Ui.panel(new BorderLayout(8, 0)); panel.add(Ui.label(text, 12, Ui.MUTED, false), BorderLayout.WEST);
        panel.add(value, BorderLayout.EAST); return panel;
    }

    private static JPanel metric(String text, JLabel value, JLabel detail) {
        JPanel panel = Ui.white(new BorderLayout(0, 3)); panel.setBorder(new EmptyBorder(9, 11, 9, 11));
        panel.add(Ui.label(text, 10, Ui.MUTED, true), BorderLayout.NORTH);
        panel.add(value, BorderLayout.CENTER); panel.add(detail, BorderLayout.SOUTH); return panel;
    }

    void refresh() {
        if (dirty) { showMessage("Còn tiền đếm chưa lưu. Chốt ca hoặc chọn Nhập lại trước khi tải lại.", true); return; }
        String id = selected == null ? "" : selected.id();
        updating = true;
        try {
            shifts.removeAllItems();
            for (SalesShift shift : service.salesShifts(session)) shifts.addItem(new Choice(shift.id(),
                    shift.id() + " · " + shift.employeeName() + " · " + shift.openedAt().format(Ui.DATE_TIME)
                            + (shift.closed() ? " · Đã chốt" : " · Đang mở")));
            for (int i = 0; i < shifts.getItemCount(); i++) if (shifts.getItemAt(i).id().equals(id)) shifts.setSelectedIndex(i);
        } finally { updating = false; }
        loadSelected();
    }

    private void selectionChanged() {
        if (dirty) {
            updating = true;
            try { for (int i = 0; i < shifts.getItemCount(); i++) if (selected != null && shifts.getItemAt(i).id().equals(selected.id())) shifts.setSelectedIndex(i); }
            finally { updating = false; }
            showMessage("Hãy chốt ca hoặc chọn Nhập lại trước khi chuyển lịch sử.", true); return;
        }
        loadSelected();
    }

    private void loadSelected() {
        Choice choice = (Choice) shifts.getSelectedItem();
        selected = choice == null ? null : service.salesShift(session, choice.id());
        summary = selected == null ? null : service.summaryShift(session, selected.id());
        updating = true;
        try {
            dirty = false;
            actual.setText(selected != null && selected.actualCash() != null ? Long.toString(selected.actualCash()) : "");
            note.setText(selected != null ? selected.note() : "");
        } finally { updating = false; }
        invoiceCount.setText(summary == null ? "0" : Ui.number(summary.invoiceCount()));
        soldUnits.setText(summary == null ? "0" : Ui.number(summary.soldQuantity()));
        giftUnits.setText("Hàng tặng: " + (summary == null ? "0" : Ui.number(summary.giftQuantity())));
        revenue.setText(summary == null ? "0 đ" : Ui.money(summary.totalRevenue()));
        expectedCash.setText(summary == null ? "0 đ" : Ui.money(summary.expectedCash()));
        openingValue.setText(selected == null ? "—" : Ui.money(selected.openingCash()));
        cashValue.setText(summary == null ? "—" : Ui.money(summary.cashSales()));
        transferValue.setText(summary == null ? "—" : Ui.money(summary.transferSales()));
        cardValue.setText(summary == null ? "—" : Ui.money(summary.cardSales()));
        historicalCards.setVisible(summary != null && summary.cardSales() > 0);
        actualValue.setText(summary == null || summary.actualCash() == null ? "Chưa đếm" : Ui.money(summary.actualCash()));
        showDifference(summary == null ? null : summary.cashDifference());
        String text = selected == null ? "Chưa có ca. Nhập tiền mặt đầu ca rồi chọn Mở ca để bắt đầu."
                : selected.employeeName() + " · Mở " + selected.openedAt().format(Ui.DATE_TIME)
                        + (selected.closed() ? " · Chốt " + selected.closedAt().format(Ui.DATE_TIME) : " · Đang bán hàng");
        status.setText(text); status.setToolTipText(text);
        refreshProducts(); updateControls();
        showMessage(!cashier ? "Chế độ xem lịch sử ca của nhân viên."
                : selected != null && selected.closed() ? "Ca đã chốt; số bán, tiền và tồn cuối được giữ nguyên."
                : "Cuối ca đếm tiền mặt thực tế tại quầy rồi nhập để đối chiếu.", false);
    }

    private boolean editable() { return cashier && selected != null && !selected.closed() && selected.employeeId().equals(staff.id()); }

    private void updateControls() {
        boolean editable = editable();
        actual.setEnabled(editable); note.setEnabled(editable); close.setEnabled(editable); reset.setEnabled(editable);
        boolean canOpen = cashier && service.activeShift(session) == null && !dirty;
        opening.setEnabled(canOpen); open.setEnabled(canOpen);
        openingControls.setVisible(canOpen);
        shifts.setEnabled(!dirty); search.setEnabled(!dirty); productFilter.setEnabled(!dirty);
        export.setEnabled(selected != null && !dirty); reload.setEnabled(!dirty);
    }

    private void editorChanged() {
        if (updating || !editable()) return;
        dirty = true; updateControls();
        try {
            long value = Ui.parseMoney(actual, "Tiền đếm thực tế");
            if (value > StoreService.MAX_TOTAL) throw new IllegalArgumentException("Tiền đếm thực tế vượt giới hạn cho phép.");
            actualValue.setText(Ui.money(value) + " · Chưa chốt");
            showDifference(Math.subtractExact(value, summary.expectedCash()));
            showMessage("Tiền đếm chưa chốt · Chọn Chốt ca hoặc Nhập lại.", false);
        } catch (IllegalArgumentException | ArithmeticException ex) { actualValue.setText("Chưa đếm"); showDifference(null); showMessage(ex.getMessage(), true); }
    }

    private void showDifference(Long value) {
        difference.setText(value == null ? "Chưa đếm" : (value > 0 ? "+" : "") + Ui.money(value));
        difference.setForeground(value == null || value == 0 ? Ui.GREEN : Ui.ORANGE);
        difference.setToolTipText("Tiền đếm thực tế − tiền quầy dự kiến; âm là thiếu, dương là thừa.");
    }

    private void refreshProducts() {
        if (updating || dirty) return;
        List<ShiftLine> lines = selected == null ? List.of() : selected.lines();
        String[] words = normalized(search.getText()).split("\\s+");
        List<ShiftLine> visible = lines.stream().filter(line -> {
            String haystack = normalized(line.productId() + " " + line.productName() + " " + line.category() + " " + line.unit());
            for (String word : words) if (!haystack.contains(word)) return false;
            return true;
        }).filter(line -> switch (productFilter.getSelectedIndex()) {
            case 1 -> line.deliveredQuantity() > 0; case 2 -> line.remainingStock() > 0;
            case 3 -> line.remainingStock() == 0; default -> true;
        }).toList();
        products.setRows(visible);
        long remaining = lines.stream().mapToLong(ShiftLine::remainingStock).sum();
        products.count.setText(visible.size() + " / " + lines.size() + " mặt hàng · Tổng tồn hệ thống: " + Ui.number(remaining) + " · "
                + (selected != null && selected.closed() ? "Tồn cuối lúc chốt ca" : "Tồn kho hệ thống hiện tại"));
    }

    private static String normalized(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replace('đ', 'd').strip();
    }

    private void openShift() {
        if (!cashier || dirty) return;
        try {
            long amount = Ui.parseMoney(opening, "Tiền mặt đầu ca");
            selected = service.openShift(session, amount); refresh(); showMessage("Đã mở ca; các hóa đơn mới của bạn sẽ được tổng hợp vào ca này.", false);
        } catch (RuntimeException ex) { showMessage(ex.getMessage(), true); }
    }

    private void resetEditor() { dirty = false; loadSelected(); }

    private void closeShift() {
        if (!editable()) return;
        try {
            if (!service.draft(session).lines().isEmpty()) throw new IllegalArgumentException("Còn hóa đơn tạm. Hãy thanh toán hoặc hủy hóa đơn trước khi chốt ca.");
            long amount = Ui.parseMoney(actual, "Tiền đếm thực tế");
            if (amount > StoreService.MAX_TOTAL) throw new IllegalArgumentException("Tiền đếm thực tế vượt giới hạn cho phép.");
            ShiftSummary current = service.summaryShift(session, selected.id());
            long delta = Math.subtractExact(amount, current.expectedCash());
            if (delta != 0 && note.getText().isBlank()) throw new IllegalArgumentException("Nhập ghi chú giải thích chênh lệch tiền quầy.");
            String text = "Chốt ca " + selected.id() + " của " + selected.employeeName() + "?\nHóa đơn: " + current.invoiceCount()
                    + " · Hàng bán: " + Ui.number(current.soldQuantity()) + " · Hàng tặng: " + Ui.number(current.giftQuantity())
                    + "\nDoanh thu: " + Ui.money(current.totalRevenue()) + "\nTiền quầy dự kiến: " + Ui.money(current.expectedCash())
                    + "\nTiền đếm thực tế: " + Ui.money(amount) + "\nThừa / thiếu: " + (delta > 0 ? "+" : "") + Ui.money(delta)
                    + "\nXác nhận lưu báo cáo và kết thúc ca?";
            if (!Ui.confirm(this, text)) return;
            selected = service.closeShift(session, selected.id(), amount, note.getText(), true);
            dirty = false; refresh(); showMessage("Đã chốt ca và lưu báo cáo tiền, hàng bán, tồn kho cuối ca.", false);
        } catch (RuntimeException ex) { showMessage(ex.getMessage(), true); }
    }

    private void exportShift() {
        if (dirty) { showMessage("Hãy chốt ca hoặc chọn Nhập lại trước khi xuất CSV.", true); return; }
        if (selected == null) return;
        try {
            SalesShift shift = service.salesShift(session, selected.id());
            ShiftSummary values = service.summaryShift(session, selected.id());
            JFileChooser chooser = new JFileChooser(); chooser.setSelectedFile(new java.io.File("chot-ca-" + shift.id() + ".csv"));
            if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
            Path path = chooser.getSelectedFile().toPath();
            if (Files.exists(path) && !Ui.confirm(this, "File đã tồn tại. Ghi đè?")) return;
            Files.writeString(path, csv(shift, values), StandardCharsets.UTF_8);
            showMessage("Đã xuất toàn bộ báo cáo ca: " + path.toAbsolutePath(), false);
        } catch (java.io.IOException | RuntimeException ex) { showMessage("Không xuất được CSV: " + ex.getMessage(), true); }
    }

    static String csv(SalesShift shift, ShiftSummary summary) {
        StringBuilder text = new StringBuilder("\uFEFFMã ca;Nhân viên;Mở ca;Chốt ca;Trạng thái;Tiền đầu ca;Hóa đơn;Hàng bán;Hàng tặng;Thu tiền mặt;Thu chuyển khoản;Thu thẻ;Doanh thu;Tiền quầy dự kiến;Tiền thực tế;Thừa thiếu;Ghi chú\r\n");
        text.append(cell(shift.id())).append(';').append(cell(shift.employeeName())).append(';').append(cell(shift.openedAt().format(Ui.DATE_TIME))).append(';')
                .append(cell(shift.closedAt() == null ? "" : shift.closedAt().format(Ui.DATE_TIME))).append(';').append(cell(shift.closed() ? "Đã chốt" : "Đang mở")).append(';')
                .append(shift.openingCash()).append(';').append(summary.invoiceCount()).append(';').append(summary.soldQuantity()).append(';').append(summary.giftQuantity()).append(';')
                .append(summary.cashSales()).append(';').append(summary.transferSales()).append(';').append(summary.cardSales()).append(';').append(summary.totalRevenue()).append(';')
                .append(summary.expectedCash()).append(';').append(summary.actualCash() == null ? "" : summary.actualCash()).append(';')
                .append(summary.cashDifference() == null ? "" : summary.cashDifference()).append(';').append(cell(shift.note())).append("\r\n\r\n")
                .append("Mã SP;Sản phẩm;Nhóm hàng;Đơn vị;Tồn đầu ca;Đã bán;Hàng tặng;Tổng giao;Tồn hệ thống cuối ca;Doanh thu sau giảm\r\n");
        for (ShiftLine line : shift.lines()) text.append(cell(line.productId())).append(';').append(cell(line.productName())).append(';')
                .append(cell(line.category())).append(';').append(cell(line.unit())).append(';').append(line.openingStock()).append(';')
                .append(line.soldQuantity()).append(';').append(line.giftQuantity()).append(';').append(line.deliveredQuantity()).append(';')
                .append(line.remainingStock()).append(';').append(line.revenue()).append("\r\n");
        return text.toString();
    }

    private static String cell(String value) {
        String text = value == null ? "" : value;
        String stripped = text.stripLeading();
        if (!stripped.isEmpty() && "=+-@".indexOf(stripped.charAt(0)) >= 0 || text.startsWith("\t") || text.startsWith("\r")) text = "'" + text;
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }

    private void showMessage(String text, boolean error) {
        message.setText(text == null ? "Thao tác không thành công." : text); message.setToolTipText(message.getText());
        message.setForeground(error ? Ui.ORANGE : Ui.MUTED);
    }
}
