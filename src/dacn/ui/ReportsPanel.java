package dacn.ui;

import dacn.model.Models.*;
import dacn.service.StoreService;
import java.awt.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.swing.*;

final class ReportsPanel extends JPanel {
    private final StoreService service;
    private final Session session;
    private final boolean report;
    private final JTextField from = Ui.field(LocalDate.now().withDayOfMonth(1).toString(), 10);
    private final JTextField to = Ui.field(LocalDate.now().toString(), 10);
    private final JPanel metrics = Ui.panel(new GridLayout(1, 3, 15, 0));
    private final Ui.Grid<Invoice> invoices = new Ui.Grid<>(
            new String[]{"Mã hóa đơn", "Thời gian", "Khách hàng", "Nhân viên", "Thanh toán", "Tiền hàng", "Giảm giá", "Giảm điểm", "Phải trả"},
            i -> new Object[]{i.id(), i.createdAt(), i.customerName(), i.employeeName(), i.paymentMethod(),
                    new Ui.Money(i.merchandiseSubtotal()), new Ui.Money(i.priceDiscount()), new Ui.Money(i.discount()), new Ui.Money(i.total())});
    private final Ui.Grid<BestSeller> best = new Ui.Grid<>(new String[]{"Mã SP", "Sản phẩm", "SL xuất (cả tặng)", "Doanh thu sau giảm"},
            b -> new Object[]{b.productId(), b.productName(), b.quantity(), new Ui.Money(b.revenue())});
    private final RevenueChart chart = new RevenueChart();
    private List<Invoice> loaded = List.of();
    private List<BestSeller> loadedBest = List.of();
    private LocalDate appliedFrom;
    private LocalDate appliedTo;
    private final JTabbedPane tabs = new JTabbedPane();

    ReportsPanel(StoreService service, Session session, boolean report) {
        super(new BorderLayout(0, 18));
        setOpaque(false);
        this.service = service;
        this.session = session;
        this.report = report;
        JPanel top = Ui.panel(new BorderLayout(0, 15));
        top.add(Ui.flow(Ui.label("Từ ngày", 12, Ui.MUTED, true), from,
                Ui.label("Đến ngày", 12, Ui.MUTED, true), to, Ui.button("Áp dụng", true, this::refresh),
                Ui.label("yyyy-MM-dd", 11, Ui.MUTED, false)), BorderLayout.NORTH);
        top.add(metrics, BorderLayout.CENTER);
        add(top, BorderLayout.NORTH);
        if (report) {
            tabs.addTab("Doanh thu theo ngày", chart);
            tabs.addTab("Sản phẩm bán chạy", best);
            tabs.addTab("Chi tiết hóa đơn", invoices);
            add(tabs, BorderLayout.CENTER);
        } else add(invoices, BorderLayout.CENTER);
        add(Ui.flow(Ui.button("Xem / in hóa đơn", false, () -> {
            if (report) tabs.setSelectedIndex(2);
            InvoiceDialog.show(this, invoices.selected());
        }), Ui.button("Xuất CSV", false, this::export)), BorderLayout.SOUTH);
        invoices.onDoubleClick(() -> InvoiceDialog.show(this, invoices.selected()));
        refresh();
    }
    private void refresh() {
        LocalDate start;
        LocalDate end;
        try { start = LocalDate.parse(from.getText().strip()); end = LocalDate.parse(to.getText().strip()); }
        catch (DateTimeParseException ex) { throw new IllegalArgumentException("Nhập ngày theo yyyy-MM-dd, ví dụ 2026-11-04."); }
        List<Invoice> result = service.invoices(session, start, end);
        List<BestSeller> ranking = report ? service.bestSellers(session, start, end) : List.of();
        loaded = result;
        loadedBest = ranking;
        appliedFrom = start;
        appliedTo = end;
        invoices.setRows(loaded);
        long revenue = loaded.stream().mapToLong(Invoice::total).sum();
        metrics.removeAll();
        metrics.add(Ui.metric("DOANH THU TRONG KỲ", Ui.money(revenue), "Sau khuyến mãi và đổi điểm"));
        metrics.add(Ui.metric("SỐ HÓA ĐƠN", Ui.number(loaded.size()), "Theo khoảng thời gian đã chọn"));
        metrics.add(Ui.metric("GIÁ TRỊ TRUNG BÌNH", Ui.money(loaded.isEmpty() ? 0 : revenue / loaded.size()), "Trên mỗi hóa đơn"));
        if (report) { best.setRows(loadedBest); chart.setInvoices(loaded); }
        revalidate();
        repaint();
    }
    private void export() {
        boolean ranking = report && tabs.getSelectedIndex() == 1;
        StringBuilder csv = new StringBuilder("\uFEFF");
        if (ranking) {
            csv.append("Mã SP;Sản phẩm;SL xuất (cả tặng);Doanh thu sau giảm\r\n");
            for (BestSeller row : loadedBest) {
                csv.append(cell(row.productId())).append(';').append(cell(row.productName())).append(';')
                        .append(row.quantity()).append(';').append(row.revenue()).append("\r\n");
            }
        } else {
            csv.append("Mã hóa đơn;Thời gian;Khách hàng;Nhân viên;Thanh toán;Tiền hàng (gồm quà);Giảm khuyến mãi (gồm quà);Giảm bằng điểm;Tổng thanh toán;Điểm đã dùng;Điểm tích;Điểm sau giao dịch;Giá trị quà tặng;Tiền hàng tính phí;Giảm trực tiếp\r\n");
            for (Invoice row : loaded) {
                csv.append(cell(row.id())).append(';').append(cell(row.createdAt().format(Ui.DATE_TIME))).append(';')
                        .append(cell(row.customerName())).append(';').append(cell(row.employeeName())).append(';')
                        .append(cell(row.paymentMethod().toString())).append(';').append(row.subtotal()).append(';')
                        .append(row.promotionDiscount()).append(';').append(row.discount()).append(';').append(row.total()).append(';').append(row.pointsUsed()).append(';')
                        .append(row.pointsEarned()).append(';').append(row.pointsBalanceAfter()).append(';')
                        .append(row.giftCredit()).append(';').append(row.merchandiseSubtotal()).append(';')
                        .append(row.priceDiscount()).append("\r\n");
            }
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new java.io.File((ranking ? "ban-chay_" : "doanh-thu_") + appliedFrom + "_" + appliedTo + ".csv"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        var file = chooser.getSelectedFile().toPath();
        if (Files.exists(file) && !Ui.confirm(this, "File đã tồn tại. Ghi đè?")) return;
        try { Files.writeString(file, csv, StandardCharsets.UTF_8); }
        catch (IOException ex) { throw new IllegalStateException("Không xuất được báo cáo: " + ex.getMessage(), ex); }
        Ui.info(this, "Đã xuất báo cáo: " + file.toAbsolutePath());
    }
    private static String cell(String value) {
        if (!value.isEmpty() && "=+-@".indexOf(value.charAt(0)) >= 0) value = "'" + value;
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private static final class RevenueChart extends JPanel {
        private Map<LocalDate, Long> data = Map.of();
        RevenueChart() { setOpaque(false); }
        void setInvoices(List<Invoice> invoices) {
            Map<LocalDate, Long> values = new TreeMap<>();
            for (Invoice invoice : invoices) values.merge(invoice.createdAt().toLocalDate(), invoice.total(), Long::sum);
            data = values;
            repaint();
        }
        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(Color.WHITE);
                g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 20, 20);
                g.setColor(Ui.LINE);
                g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 20, 20);
                g.setFont(new Font("Segoe UI", Font.BOLD, 16));
                g.setColor(Ui.DARK);
                g.drawString("Doanh thu theo ngày", 30, 40);
                g.setFont(new Font("Segoe UI", Font.PLAIN, 12));
                g.setColor(Ui.MUTED);
                g.drawString("Đơn vị: đồng  ·  Chỉ tính hóa đơn đã thanh toán", 30, 62);
                if (data.isEmpty()) { g.drawString("Chưa có giao dịch trong khoảng thời gian này.", 30, 85); return; }
                if (data.size() > 31) {
                    g.drawString("Khoảng thời gian có hơn 31 ngày giao dịch. Chọn khoảng ngắn hơn để xem biểu đồ.", 30, 85);
                    return;
                }
                int left = 120, top = 95, bottom = getHeight() - 60;
                int width = Math.max(100, getWidth() - left - 35);
                int height = Math.max(40, bottom - top);
                long max = Math.max(1, data.values().stream().mapToLong(Long::longValue).max().orElse(1));
                for (int i = 0; i <= 4; i++) {
                    int y = bottom - i * height / 4;
                    g.setColor(Ui.LINE); g.drawLine(left, y, left + width, y);
                    g.setColor(Ui.MUTED); g.drawString(Ui.number(max * i / 4), 18, y + 4);
                }
                int slot = width / data.size();
                int bar = Math.max(4, Math.min(70, slot - 18));
                int index = 0;
                for (var point : data.entrySet()) {
                    int x = left + slot * index + (slot - bar) / 2;
                    int barHeight = (int) ((double) point.getValue() / max * height);
                    g.setPaint(new GradientPaint(0, bottom - barHeight, new Color(81, 172, 146), 0, bottom, Ui.GREEN));
                    g.fillRoundRect(x, bottom - barHeight, bar, Math.max(1, barHeight), 10, 10);
                    g.setColor(Ui.MUTED);
                    String label = point.getKey().getDayOfMonth() + "/" + point.getKey().getMonthValue();
                    if (data.size() <= 15 || index % 2 == 0) g.drawString(label, x, bottom + 24);
                    index++;
                }
            } finally { g.dispose(); }
        }
    }
}
