package dacn.ui;

import dacn.model.Models.Session;
import dacn.model.Models.StockCheck;
import dacn.service.StoreService;
import static dacn.ui.InventoryCsv.cell;
import java.awt.BorderLayout;
import java.io.IOException;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import javax.swing.*;

final class InventoryHistoryPanel extends JPanel {
    private final StoreService service;
    private final Session session;
    private List<StockCheck> stockChecks = List.of();
    private List<StockCheck> monthChecks = List.of();
    private final JComboBox<YearMonth> checkMonth = new JComboBox<>();
    private final JButton exportChecks = Ui.button("Xuất CSV tháng", false, this::exportChecks);
    private final Ui.Grid<StockCheck> checks = new Ui.Grid<>(
            new String[]{"Mã phiếu", "Ngày kiểm kê", "Sản phẩm", "Tồn hệ thống", "Thực tế", "Thất thoát", "Thừa", "Người lập", "Ghi chú"},
            c -> new Object[]{c.id(), c.createdAt(), c.productName(), c.before(), c.actual(), c.shortageUnits(),
                    c.overageUnits(), c.employeeName(), c.note()});

    InventoryHistoryPanel(StoreService service, Session session, Runnable showMonthly) {
        super(new BorderLayout(0, 8));
        setOpaque(false);
        this.service = service;
        this.session = session;
        checkMonth.setName("stockCheckMonth");
        exportChecks.setName("stockCheckExport");
        checks.table.setName("stockCheckHistory");
        checks.table.putClientProperty("minimart.compact", Boolean.TRUE);
        int[] widths = {78, 137, 154, 98, 66, 78, 55, 104, 125};
        for (int column = 0; column < widths.length; column++) {
            checks.table.getColumnModel().getColumn(column).setPreferredWidth(widths[column]);
        }
        checkMonth.addActionListener(event -> showCheckMonth());
        JLabel label = Ui.label("Tháng kiểm kê", 12, Ui.MUTED, true);
        label.setLabelFor(checkMonth);
        add(Ui.flow(label, checkMonth, Ui.button("Tải lại", false, this::refresh), exportChecks,
                Ui.button("Xem kiểm kê tháng", false, showMonthly)), BorderLayout.NORTH);
        add(checks, BorderLayout.CENTER);
        refresh();
    }

    void refresh() {
        stockChecks = service.stockChecks(session);
        YearMonth current = YearMonth.now();
        YearMonth selected = (YearMonth) checkMonth.getSelectedItem();
        List<YearMonth> recordedMonths = stockChecks.stream().map(check -> YearMonth.from(check.createdAt()))
                .distinct().sorted(Comparator.reverseOrder()).toList();
        List<YearMonth> months = Stream.concat(Stream.of(current), recordedMonths.stream())
                .distinct().sorted(Comparator.reverseOrder()).toList();
        YearMonth initialMonth = recordedMonths.contains(current) || recordedMonths.isEmpty()
                ? current : recordedMonths.getFirst();
        DefaultComboBoxModel<YearMonth> options = new DefaultComboBoxModel<>(months.toArray(YearMonth[]::new));
        options.setSelectedItem(selected != null && months.contains(selected) ? selected : initialMonth);
        checkMonth.setModel(options);
        showCheckMonth();
    }

    private void showCheckMonth() {
        YearMonth month = (YearMonth) checkMonth.getSelectedItem();
        monthChecks = stockChecks.stream().filter(check -> YearMonth.from(check.createdAt()).equals(month)).toList();
        checks.setRows(monthChecks);
        checks.count.setText(monthChecks.isEmpty() ? "Tháng này chưa có phiếu lẻ hoặc điều chỉnh. Chọn Xem kiểm kê tháng để xem các đợt toàn kho."
                : Ui.number(monthChecks.size()) + " phiếu kiểm kê và điều chỉnh trong tháng " + month);
        exportChecks.setEnabled(!monthChecks.isEmpty());
    }

    private void exportChecks() {
        YearMonth month = (YearMonth) checkMonth.getSelectedItem();
        if (month == null || monthChecks.isEmpty()) return;
        try {
            Path path = InventoryCsv.save(this, "lich-su-kiem-ke-" + month + ".csv", checksCsv(monthChecks));
            if (path != null) Ui.info(this, "Đã xuất chi tiết kiểm kê tháng " + month + "\n" + path);
        } catch (IOException ex) {
            throw new IllegalStateException("Không xuất được CSV: " + ex.getMessage(), ex);
        }
    }

    static String checksCsv(List<StockCheck> records) {
        StringBuilder text = new StringBuilder("\uFEFFMã phiếu;Ngày kiểm kê;Mã SP;Sản phẩm;Tồn hệ thống;Thực tế;Thất thoát;Thừa;Chênh lệch;Người lập;Ghi chú\r\n");
        for (StockCheck check : records) {
            text.append(cell(check.id())).append(';').append(cell(check.createdAt().format(Ui.DATE_TIME))).append(';')
                    .append(cell(check.productId())).append(';').append(cell(check.productName())).append(';')
                    .append(check.before()).append(';').append(check.actual()).append(';')
                    .append(check.shortageUnits()).append(';').append(check.overageUnits()).append(';')
                    .append(check.difference()).append(';').append(cell(check.employeeName())).append(';')
                    .append(cell(check.note())).append("\r\n");
        }
        return text.toString();
    }
}
