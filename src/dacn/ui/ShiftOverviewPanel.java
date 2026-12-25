package dacn.ui;

import dacn.model.Models.*;
import dacn.service.StoreService;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.math.BigInteger;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.function.Consumer;
import javax.swing.*;

/** Read-only cash and sales totals across complete shifts selected by their opening date. */
final class ShiftOverviewPanel extends JPanel {
    private static final NumberFormat NUMBER = NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN"));
    private final StoreService service;
    private final Session session;
    private final JTextField from = Ui.field("", 9);
    private final JTextField to = Ui.field("", 9);
    private final JPanel metrics = Ui.panel(new GridLayout(1, 4, 9, 0));
    private final JLabel scope = Ui.label(" ", 11, Ui.MUTED, false);
    private final Ui.Grid<ShiftReportRow> shifts = new Ui.Grid<>(
            new String[]{"Mã ca", "Nhân viên", "Mở ca", "Chốt ca", "Doanh thu", "Tiền mặt", "Chuyển khoản", "Quầy dự kiến", "Quầy thực đếm"},
            row -> new Object[]{row.shift().id(), row.shift().employeeName(), row.shift().openedAt(), row.shift().closedAt(),
                    new Ui.Money(row.summary().totalRevenue()), new Ui.Money(row.summary().cashSales()),
                    new Ui.Money(row.summary().transferSales()), new Ui.Money(row.summary().expectedCash()),
                    row.summary().actualCash() == null ? null : new Ui.Money(row.summary().actualCash())});
    private LocalDate appliedFrom;
    private LocalDate appliedTo;

    ShiftOverviewPanel(StoreService service, Session session, Consumer<String> showDetail) {
        super(new BorderLayout(0, 8));
        setOpaque(false);
        this.service = service;
        this.session = session;
        setName("shiftOverview");
        from.setName("shiftOverviewFrom"); to.setName("shiftOverviewTo");
        from.setToolTipText("Theo ngày mở ca · Nhập yyyy-MM-dd hoặc để trống.");
        to.setToolTipText(from.getToolTipText());
        scope.setName("shiftOverviewScope");
        shifts.table.setName("shiftOverviewTable");
        shifts.table.putClientProperty("minimart.compact", Boolean.TRUE);
        shifts.table.setRowHeight(39);
        int[] widths = {76, 126, 128, 128, 95, 82, 92, 95, 101};
        for (int i = 0; i < widths.length; i++) shifts.table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        JLabel fromLabel = Ui.label("Mở ca từ", 12, Ui.MUTED, true);
        JLabel toLabel = Ui.label("đến", 12, Ui.MUTED, true);
        fromLabel.setLabelFor(from); toLabel.setLabelFor(to);
        JButton apply = Ui.button("Áp dụng", true, this::applyDates);
        apply.setName("shiftOverviewApply");
        JButton all = Ui.button("Tất cả ca", false, () -> {
            from.setText(""); to.setText(""); applyDates();
        });
        all.setName("shiftOverviewAll");
        JPanel top = Ui.panel(new BorderLayout(0, 8));
        top.add(Ui.flow(fromLabel, from, toLabel, to, apply, all, Ui.label("yyyy-MM-dd", 11, Ui.MUTED, false)),
                BorderLayout.NORTH);
        top.add(metrics, BorderLayout.CENTER);
        top.add(scope, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);
        add(shifts, BorderLayout.CENTER);
        Runnable open = () -> showDetail.accept(shifts.selected().shift().id());
        JButton detail = Ui.button("Xem chi tiết ca", false, open);
        detail.setName("shiftOverviewDetail");
        detail.setEnabled(false);
        shifts.table.getSelectionModel().addListSelectionListener(event -> detail.setEnabled(shifts.table.getSelectedRow() >= 0));
        shifts.onDoubleClick(open);
        add(Ui.flow(detail), BorderLayout.SOUTH);
        from.addActionListener(e -> Ui.act(this, this::applyDates));
        to.addActionListener(e -> Ui.act(this, this::applyDates));
        refresh();
    }

    private static LocalDate date(JTextField field) {
        String value = field.getText().strip();
        if (value.isEmpty()) return null;
        try { return LocalDate.parse(value); }
        catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("Nhập ngày theo yyyy-MM-dd hoặc để trống.");
        }
    }

    private void applyDates() {
        LocalDate start = date(from);
        LocalDate end = date(to);
        ShiftOverview report = service.shiftOverview(session, start, end);
        appliedFrom = start;
        appliedTo = end;
        updateReport(report);
    }

    void refresh() {
        updateReport(service.shiftOverview(session, appliedFrom, appliedTo));
    }

    private void updateReport(ShiftOverview report) {
        shifts.setRows(report.rows());
        BigInteger revenue = BigInteger.ZERO, cash = BigInteger.ZERO, transfer = BigInteger.ZERO, card = BigInteger.ZERO;
        for (ShiftReportRow row : report.rows()) {
            ShiftSummary summary = row.summary();
            revenue = revenue.add(BigInteger.valueOf(summary.totalRevenue()));
            cash = cash.add(BigInteger.valueOf(summary.cashSales()));
            transfer = transfer.add(BigInteger.valueOf(summary.transferSales()));
            card = card.add(BigInteger.valueOf(summary.cardSales()));
        }
        metrics.removeAll();
        metrics.add(metric("TỔNG DOANH THU", money(revenue), Ui.number(report.rows().size()) + " ca · Sau giảm giá", "shiftOverviewRevenue"));
        metrics.add(metric("THU TIỀN MẶT", money(cash), "Tiền bán hàng đã thu", "shiftOverviewCash"));
        metrics.add(metric("THU CHUYỂN KHOẢN", money(transfer), "Tiền bán hàng đã chuyển", "shiftOverviewTransfer"));
        metrics.add(drawerMetric(report.drawer()));
        String period = appliedFrom == null && appliedTo == null ? "Tất cả ca"
                : "Ca mở " + (appliedFrom == null ? "" : "từ " + appliedFrom + " ")
                        + (appliedTo == null ? "" : "đến " + appliedTo);
        scope.setText(period.stripTrailing() + (card.signum() > 0 ? " · Doanh thu gồm " + money(card) + " thu bằng thẻ trước đây." : ""));
        scope.setToolTipText(scope.getText());
        metrics.revalidate();
        metrics.repaint();
    }

    private static JPanel drawerMetric(ShiftReportRow drawer) {
        if (drawer == null) return metric("TIỀN TRONG QUẦY", "—", "Chưa có dữ liệu ca", "shiftOverviewDrawer");
        SalesShift shift = drawer.shift();
        if (!shift.closed()) {
            return metric("QUẦY DỰ KIẾN", Ui.money(drawer.summary().expectedCash()),
                    "Ca đang mở · " + shift.id(), "shiftOverviewDrawer");
        }
        Long actual = drawer.summary().actualCash();
        return metric("QUẦY ĐẾM GẦN NHẤT", actual == null ? "Chưa đếm" : Ui.money(actual),
                shift.closedAt().format(Ui.DATE_TIME), "shiftOverviewDrawer");
    }

    private static JPanel metric(String title, String value, String detail, String name) {
        JPanel panel = Ui.metric(title, value, detail);
        ((JComponent) ((BorderLayout) panel.getLayout()).getLayoutComponent(BorderLayout.CENTER)).setName(name);
        return panel;
    }

    private static String money(BigInteger amount) { return NUMBER.format(amount) + " đ"; }
}
