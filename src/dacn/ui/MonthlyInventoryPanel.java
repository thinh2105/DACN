package dacn.ui;

import dacn.data.InventoryWorkbook;
import dacn.model.Models.*;
import dacn.service.ProductSearch;
import dacn.service.StoreService;
import dacn.service.StoreService.InventoryCountInput;
import static dacn.ui.InventoryCsv.cell;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.TableCellRenderer;

/** A complete count records every SKU before one atomic stock reconciliation. */
final class MonthlyInventoryPanel extends JPanel {
    private static final Pattern QUICK_COUNT = Pattern.compile("([A-Za-z0-9_-]{2,30})\\s*\\*\\s*([0-9]{1,7})");
    private record Choice(String id, String label, String detail) { @Override public String toString() { return label; } }
    record ImportPreview(String cycleId, Map<String, InventoryCountInput> counts, int matched, int shortage, int overage, int recounted) { }
    private final StoreService service;
    private final Session session;
    private final boolean writable;
    private final JComboBox<Choice> cycles = new JComboBox<>();
    private final JTextField search = Ui.searchField(22, "Tìm hàng hoặc nhập nhanh SP001*12…");
    private final JComboBox<String> category = new JComboBox<>(new String[]{"Tất cả nhóm hàng"});
    private final JComboBox<String> status = new JComboBox<>(new String[]{"Ẩn dòng đã khớp", "Chưa đếm", "Đã đếm", "Chênh lệch", "Cần đếm lại", "Thiếu", "Thừa", "Khớp", "Tất cả trạng thái"});
    private final JTextField actual = Ui.field("", 7);
    private final JTextField note = Ui.field("", 18);
    private final JLabel reminder = Ui.label("", 12, Ui.GREEN, true);
    private final JLabel selection = Ui.label("Chọn sản phẩm để ghi số lượng thực tế.", 12, Ui.DARK, true);
    private final JLabel baseline = Ui.label(" ", 11, Ui.MUTED, false);
    private final JLabel preview = Ui.label(" ", 12, Ui.GREEN, true);
    private final JLabel message = Ui.label(" ", 11, Ui.MUTED, false);
    private final JPanel metrics = Ui.panel(new GridLayout(1, 4, 8, 0));
    private final JButton start = Ui.button("Bắt đầu / tiếp tục", true, this::startCycle);
    private final JButton save = Ui.button("Lưu & đếm tiếp", true, this::saveCount);
    private final JButton recount = Ui.button("Đếm lại dòng", false, this::recountSelected);
    private final JButton finish = Ui.button("Hoàn tất đợt", true, this::finishCycle);
    private final JButton export = Ui.button("Xuất CSV tháng", false, this::exportCycle);
    private final JButton template = Ui.button("Tải mẫu Excel", false, this::downloadTemplate);
    private final JButton importFile = Ui.button("Nhập Excel", false, this::importExcel);
    private final Ui.Grid<InventoryCountLine> grid = new Ui.Grid<>(
            new String[]{"Mã SP", "Sản phẩm", "Tồn hệ thống", "Thực tế", "Thất thoát", "Thừa", "Ngày kiểm kê", "Đơn vị", "Trạng thái"},
            line -> new Object[]{line.productId(), line.productName(), line.expected(), line.actual(),
                    line.counted() ? line.shortageUnits() : null, line.counted() ? line.overageUnits() : null,
                    line.countedAt(), line.unit(), lineStatus(line)});
    private final Map<String, Product> currentStock = new LinkedHashMap<>();
    private final Map<String, InventoryCountLine> lines = new LinkedHashMap<>();
    private List<InventoryCountLine> visible = List.of();
    private List<Product> indexedProducts = List.of();
    private ProductSearch.Index index = new ProductSearch.Index(List.of());
    private InventoryCycle selectedCycle;
    private String openCycleId = "";
    private String editingId = "";
    private int editingExpected;
    private boolean updating;
    private boolean updatingEditor;
    private boolean editorDirty;

    MonthlyInventoryPanel(StoreService service, Session session) {
        super(new BorderLayout(0, 8));
        setOpaque(false);
        this.service = service;
        this.session = session;
        writable = service.currentUser(session).role().allows(Permission.MANAGE_STOCK);
        setName("monthlyInventoryPanel");
        cycles.setName("inventoryCycleSelector");
        search.setName("monthlyInventorySearch");
        category.setName("monthlyInventoryCategory");
        status.setName("monthlyInventoryStatus");
        grid.table.setName("monthlyInventoryTable");
        actual.setName("inventoryActual");
        note.setName("inventoryNote");
        selection.setName("inventorySelectedProduct");
        baseline.setName("inventoryExpected");
        preview.setName("inventoryDifferencePreview");
        message.setName("inventoryMessage");
        reminder.setName("inventoryReminder");
        start.setName("inventoryStart"); save.setName("inventorySaveNext");
        recount.setName("inventoryRecount"); finish.setName("inventoryFinish"); export.setName("inventoryExport");
        template.setName("inventoryExcelTemplate"); importFile.setName("inventoryExcelImport");
        JPanel top = Ui.panel(new BorderLayout(0, 8));
        JPanel banner = Ui.rounded(new BorderLayout(10, 0), Ui.PALE, 14);
        banner.setBorder(new EmptyBorder(4, 12, 4, 12));
        banner.add(reminder, BorderLayout.CENTER);
        JPanel controls = Ui.panel(new BorderLayout(8, 0));
        JLabel monthLabel = Ui.label("Đợt kiểm kê", 12, Ui.MUTED, true);
        monthLabel.setLabelFor(cycles);
        controls.add(monthLabel, BorderLayout.WEST);
        controls.add(cycles, BorderLayout.CENTER);
        JPanel actions = Ui.panel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        actions.add(Ui.button("Tải lại", false, this::refresh)); actions.add(template); actions.add(importFile);
        actions.add(export); actions.add(start); actions.add(finish);
        controls.add(actions, BorderLayout.EAST);
        top.add(controls, BorderLayout.NORTH);
        JPanel heading = Ui.panel(new BorderLayout(0, 8));
        heading.add(banner, BorderLayout.NORTH); heading.add(metrics, BorderLayout.CENTER);
        JPanel filters = Ui.panel(new BorderLayout(8, 0));
        filters.add(search, BorderLayout.CENTER);
        JPanel choices = Ui.panel(new GridLayout(1, 2, 8, 0));
        choices.add(category); choices.add(status); choices.setPreferredSize(new Dimension(350, status.getPreferredSize().height));
        filters.add(choices, BorderLayout.EAST); heading.add(filters, BorderLayout.SOUTH);
        top.add(heading, BorderLayout.CENTER); add(top, BorderLayout.NORTH);
        add(grid, BorderLayout.CENTER);
        JPanel editor = Ui.white(new BorderLayout(0, 5));
        editor.setBorder(new EmptyBorder(9, 12, 9, 12));
        selection.setFont(selection.getFont().deriveFont(Font.BOLD, 15f));
        actual.setFont(actual.getFont().deriveFont(Font.BOLD, 17f));
        JPanel selected = Ui.panel(new BorderLayout(8, 0));
        JPanel description = Ui.panel(new BorderLayout(0, 2));
        JPanel comparison = Ui.panel(new BorderLayout(8, 0));
        comparison.add(baseline, BorderLayout.CENTER);
        comparison.add(preview, BorderLayout.EAST);
        description.add(selection, BorderLayout.NORTH); description.add(comparison, BorderLayout.SOUTH);
        selected.add(description, BorderLayout.CENTER); selected.add(recount, BorderLayout.EAST);
        editor.add(selected, BorderLayout.NORTH);
        JPanel inputs = Ui.panel(new GridBagLayout());
        JLabel countLabel = Ui.label("Thực tế *", 12, Ui.MUTED, true);
        countLabel.setLabelFor(actual);
        addInput(inputs, countLabel, 0, 0);
        addInput(inputs, actual, 1, 0);
        addInput(inputs, Ui.label("Ghi chú", 11, Ui.MUTED, true), 2, 0);
        addInput(inputs, note, 3, 1);
        addInput(inputs, save, 4, 0);
        editor.add(inputs, BorderLayout.CENTER); editor.add(message, BorderLayout.SOUTH);
        add(editor, BorderLayout.SOUTH);
        actual.setToolTipText("Nhập số đã đếm thực tế, kể cả 0. Enter để lưu và chọn sản phẩm chưa đếm tiếp theo.");
        search.setToolTipText("Gõ mã hoặc tên rồi nhấn Enter để chọn. Gõ SP001*12 và Enter để lưu số thực đếm là 12.");
        note.setToolTipText("Ghi nguyên nhân nếu thiếu hoặc thừa hàng.");
        export.setToolTipText("Xuất toàn bộ sản phẩm của tháng kiểm kê đã chọn, kể cả dòng chưa đếm.");
        template.setToolTipText("Tải tệp .xlsx có mã và tên sản phẩm để điền số thực đếm.");
        importFile.setToolTipText("Nhập số thực đếm từ tệp .xlsx vào đợt kiểm kê đang mở.");
        status.setToolTipText("Chọn Khớp để xem hoặc đếm lại các dòng đang ẩn.");
        grid.table.putClientProperty("minimart.compact", Boolean.TRUE);
        grid.table.setRowHeight(36);
        int[] widths = {75, 205, 101, 67, 81, 58, 139, 62, 102};
        for (int column = 0; column < widths.length; column++) {
            grid.table.getColumnModel().getColumn(column).setPreferredWidth(widths[column]);
        }
        TableCellRenderer baseRenderer = grid.table.getDefaultRenderer(Object.class);
        grid.table.getColumn("Thất thoát").setCellRenderer((table, value, chosen, focus, row, column) -> {
            Component cell = baseRenderer.getTableCellRendererComponent(table, value, chosen, focus, row, column);
            if (value instanceof Integer loss && loss > 0) {
                cell.setForeground(Ui.ORANGE);
                cell.setFont(table.getFont().deriveFont(Font.BOLD));
            }
            return cell;
        });
        grid.table.getColumn("Trạng thái").setCellRenderer((table, value, chosen, focus, row, column) -> {
            Component cell = baseRenderer.getTableCellRendererComponent(table, value, chosen, focus, row, column);
            cell.setForeground("Cần đếm lại".equals(value) || "Thiếu".equals(value) ? Ui.ORANGE
                    : "Khớp".equals(value) || "Thừa".equals(value) ? Ui.GREEN : Ui.MUTED);
            return cell;
        });
        cycles.addActionListener(event -> { if (!updating) cycleChanged(); });
        category.addActionListener(event -> { if (!updating) refreshGrid(); });
        status.addActionListener(event -> { if (!updating) refreshGrid(); });
        Ui.onChange(search, this::refreshGrid);
        Ui.onChange(actual, () -> { markEditorDirty(); previewDifference(); });
        Ui.onChange(note, this::markEditorDirty);
        search.addActionListener(event -> searchEntered());
        actual.addActionListener(event -> saveCount()); note.addActionListener(event -> saveCount());
        grid.table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting() && !updating) selectionChanged();
        });
        grid.onDoubleClick(this::focusActual);
        grid.table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("ENTER"), "countSelected");
        grid.table.getActionMap().put("countSelected", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { focusActual(); }
        });
        bind("ctrl F", "findInventory", this::focusSearch);
        bind("ESCAPE", "cancelInventoryInput", this::cancelInput);
        refresh();
    }

    private static void addInput(JPanel parent, Component component, int column, double weight) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = column; c.gridy = 0; c.weightx = weight; c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, column == 0 ? 0 : 8, 0, 0); parent.add(component, c);
    }

    private void bind(String key, String name, Runnable run) {
        getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), name);
        getActionMap().put(name, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { run.run(); }
        });
    }

    private void focusActual() {
        if (actual.isEnabled()) {
            actual.requestFocusInWindow();
            actual.selectAll();
        } else if (visible.isEmpty()) {
            InventoryCountLine line = lines.get(exactProductId(search.getText().strip()));
            if (line != null && status.getSelectedIndex() == 0 && isMatched(line))
                showMessage("Sản phẩm đã khớp tồn. Chọn bộ lọc Khớp để xem lại.", false);
            else showMessage("Không tìm thấy sản phẩm phù hợp với bộ lọc.", true);
        } else if (selectedCycle == null && start.isEnabled()) {
            showMessage("Bấm Bắt đầu kiểm kê để mở đợt.", false);
        }
    }

    private void searchEntered() {
        String text = search.getText().strip();
        if (text.indexOf('*') < 0) { focusActual(); return; }
        if (editorDirty) {
            showMessage("Lưu số đếm đang nhập hoặc nhấn Esc trước khi nhập mã khác.", true);
            return;
        }
        if (!writable) {
            showMessage("Nhân viên kho thực hiện ghi số đếm.", true);
            return;
        }
        if (selectedCycle == null || selectedCycle.completed()) {
            showMessage("Mở một đợt đang kiểm kê trước khi nhập số đếm.", true);
            return;
        }
        try {
            var command = QUICK_COUNT.matcher(text);
            if (!command.matches()) throw new IllegalArgumentException("Nhập theo mẫu SP001*12. Hết hàng nhập SP001*0.");
            String id = exactProductId(command.group(1));
            InventoryCountLine line = lines.get(id);
            if (line == null) throw new IllegalArgumentException("Không tìm thấy mã " + command.group(1) + ".");
            if (!visible.contains(line)) {
                if (status.getSelectedIndex() == 0 && isMatched(line))
                    throw new IllegalArgumentException(id + " đã khớp tồn. Chọn bộ lọc Khớp để đếm lại.");
                throw new IllegalArgumentException(id + " nằm ngoài bộ lọc hiện tại.");
            }
            int value = Integer.parseInt(command.group(2));
            if (value > StoreService.MAX_STOCK)
                throw new IllegalArgumentException("Số đếm cần từ 0 đến " + Ui.number(StoreService.MAX_STOCK) + ".");
            Product product = currentStock.get(id);
            if (product == null) throw new IllegalArgumentException("Tải lại tồn kho trước khi nhập số đếm cho " + id + ".");
            if (!line.counted() || isStale(line) || line.actual() != value) {
                persistCount(id, product.stock(), value, line.note());
            }
            search.setText(id);
            focusSearch();
            showMessage("Đã lưu " + id + " · Thực tế " + Ui.number(value) + " " + line.unit() + ". Gõ mã tiếp theo.", false);
        } catch (RuntimeException ex) { showMessage(ex.getMessage(), true); }
    }

    private void focusSearch() {
        if (editorDirty) {
            showMessage("Lưu số đếm bằng Enter hoặc nhấn Esc để bỏ phần đang nhập.", true);
            return;
        }
        search.requestFocusInWindow();
        search.selectAll();
    }

    private void cancelInput() {
        if (!editorDirty) return;
        loadEditor(false);
        refreshSummary();
        updateReminder();
        showMessage("Đã bỏ phần đang nhập.", false);
        focusSearch();
    }

    private void previewDifference() {
        String value = actual.getText().strip();
        boolean quick = false;
        if (!editorDirty && writable && selectedCycle != null && !selectedCycle.completed()) {
            var command = QUICK_COUNT.matcher(search.getText().strip());
            if (command.matches() && editingId.equalsIgnoreCase(command.group(1))) {
                value = command.group(2);
                quick = true;
            }
        }
        if (editingId.isEmpty() || selectedCycle == null || value.isEmpty() || !value.matches("[0-9]{1,7}")) {
            preview.setText(" ");
            return;
        }
        int amount = Integer.parseInt(value);
        if (amount > StoreService.MAX_STOCK) {
            preview.setText(" ");
            return;
        }
        int difference = amount - editingExpected;
        preview.setForeground(difference < 0 ? Ui.ORANGE : Ui.GREEN);
        String prefix = quick ? "Thực tế " + Ui.number(amount) + " · " : "";
        preview.setText(prefix + (difference == 0 ? "Khớp tồn" : (difference < 0 ? "Thiếu " : "Thừa ") + Ui.number(Math.abs(difference))));
    }

    void refresh() {
        if (editorDirty) { showMessage("Còn số đếm chưa lưu. Nhấn Lưu & đếm tiếp hoặc Đếm lại dòng để nhập lại.", true); return; }
        String selectedId = selectedCycle == null ? "" : selectedCycle.id();
        updating = true;
        try {
            cycles.removeAllItems();
            openCycleId = "";
            for (InventoryCycle cycle : service.inventoryCycles(session)) {
                if (!cycle.completed() && openCycleId.isEmpty()) openCycleId = cycle.id();
                String label = reportMonth(cycle) + " · " + cycle.id();
                cycles.addItem(new Choice(cycle.id(), label, label
                        + (cycle.completed() ? " · Chốt " + cycle.completedAt().format(Ui.DATE_TIME) : " · Đang kiểm kê")));
            }
            if (cycles.getItemCount() == 0) cycles.addItem(new Choice("", "Chưa mở đợt", YearMonth.now() + " · Chưa mở đợt"));
            for (int i = 0; i < cycles.getItemCount(); i++) if (cycles.getItemAt(i).id().equals(selectedId)) cycles.setSelectedIndex(i);
        } finally { updating = false; }
        loadSelectedCycle();
    }

    private void cycleChanged() {
        if (editorDirty) {
            updating = true;
            try { for (int i = 0; i < cycles.getItemCount(); i++) if (selectedCycle != null && cycles.getItemAt(i).id().equals(selectedCycle.id())) cycles.setSelectedIndex(i); }
            finally { updating = false; }
            showMessage("Hãy lưu số đếm trước khi chuyển đợt kiểm kê.", true); return;
        }
        loadSelectedCycle();
    }

    private void loadSelectedCycle() {
        Choice choice = (Choice) cycles.getSelectedItem();
        boolean wasCompleted = selectedCycle != null && selectedCycle.completed();
        selectedCycle = choice == null || choice.id().isEmpty() ? null : service.inventoryCycle(session, choice.id());
        if (selectedCycle != null && (selectedCycle.completed() ? status.getSelectedIndex() == 0 : wasCompleted)) {
            updating = true;
            try { status.setSelectedIndex(selectedCycle.completed() ? status.getItemCount() - 1 : 0); }
            finally { updating = false; }
        }
        cycles.setToolTipText(choice == null ? null : choice.detail());
        refreshStock();
        List<InventoryCountLine> displayLines = selectedCycle == null
                ? currentStock.values().stream().map(InventoryCountLine::uncounted).toList()
                : selectedCycle.lines();
        syncLines(displayLines);
        editingId = ""; editorDirty = false;
        refreshGrid(); refreshSummary(); updateReminder();
    }

    private void syncLines(List<InventoryCountLine> displayLines) {
        lines.clear();
        displayLines.forEach(line -> lines.put(line.productId(), line));
        List<Product> indexed = displayLines.stream().map(line -> new Product(line.productId(), line.productName(),
                line.category(), line.unit(), 0, 0, true)).toList();
        if (indexed.equals(indexedProducts)) return;
        indexedProducts = indexed;
        index = new ProductSearch.Index(indexed);
        String group = (String) category.getSelectedItem();
        updating = true;
        try {
            category.removeAllItems(); category.addItem("Tất cả nhóm hàng");
            lines.values().stream().map(InventoryCountLine::category).distinct().sorted().forEach(category::addItem);
            if (group != null && lines.values().stream().anyMatch(line -> line.category().equals(group))) category.setSelectedItem(group);
        } finally { updating = false; }
    }

    private void updateReminder() {
        boolean due = service.monthlyInventoryDue(session);
        YearMonth month = YearMonth.now();
        String monthLabel = month.getMonthValue() + "/" + month.getYear();
        if (!openCycleId.isEmpty()) {
            reminder.setText("Đợt " + openCycleId + " đang kiểm kê · " + Ui.number(currentStock.size()) + " mặt hàng trong kho.");
        } else if (selectedCycle == null) {
            reminder.setText("Chưa mở đợt kiểm kê tháng " + monthLabel + " · " + Ui.number(lines.size()) + " mặt hàng trong kho.");
        } else {
            reminder.setText(due ? "Tháng " + monthLabel + " chưa hoàn tất kiểm kê toàn bộ kho."
                    : "Đã hoàn tất kiểm kê kho tháng " + monthLabel + ".");
        }
        start.setText(openCycleId.isEmpty() ? "Bắt đầu kiểm kê" : writable ? "Tiếp tục đếm" : "Xem đợt mở");
        reminder.setToolTipText("Mỗi sản phẩm cần được đếm thực tế, kể cả hàng hết hoặc ngừng bán.");
        start.setEnabled(!editorDirty && service.canStartInventoryCycle(session));
    }

    private void refreshSummary() {
        InventorySummary summary = selectedCycle == null ? new InventorySummary(lines.size(), 0, 0, 0, 0, 0, 0)
                : service.summaryInventoryCycle(session, selectedCycle.id());
        long stale = lines.values().stream().filter(this::isStale).count();
        metrics.removeAll();
        metrics.add(metric("inventoryProgress", "ĐÃ ĐẾM", summary.countedProducts() + " / " + summary.totalProducts(), "Còn " + (summary.totalProducts() - summary.countedProducts()) + " sản phẩm", Ui.GREEN));
        metrics.add(metric("inventoryChanged", "CÓ CHÊNH LỆCH", Ui.number(summary.changedProducts()) + " mã", "Cần đếm lại: " + Ui.number(stale), Ui.ORANGE));
        metrics.add(metric("inventoryShortage", "THẤT THOÁT", Ui.number(summary.shortageUnits()), "Ước giá bán: " + Ui.money(summary.shortageValue()), Ui.ORANGE));
        metrics.add(metric("inventoryOverage", "THỪA HÀNG", "+" + Ui.number(summary.overageUnits()), "Ước giá bán: " + Ui.money(summary.overageValue()), Ui.GREEN));
        boolean open = selectedCycle != null && !selectedCycle.completed();
        finish.setEnabled(writable && open && summary.totalProducts() > 0 && summary.countedProducts() == summary.totalProducts() && stale == 0 && !editorDirty);
        export.setEnabled(selectedCycle != null && !editorDirty);
        metrics.revalidate(); metrics.repaint();
    }

    private static JPanel metric(String name, String title, String value, String detail, Color color) {
        JPanel panel = Ui.white(new BorderLayout(0, 2)); panel.setBorder(new EmptyBorder(6, 10, 6, 10));
        panel.add(Ui.label(title, 10, Ui.MUTED, true), BorderLayout.NORTH);
        JLabel amount = Ui.label(value, 18, color, true); amount.setToolTipText(value); amount.setName(name);
        panel.add(amount, BorderLayout.CENTER);
        JLabel caption = Ui.label(detail, 10, Ui.MUTED, false); caption.setToolTipText(detail);
        if (name.equals("inventoryChanged")) caption.setName("inventoryStale");
        panel.add(caption, BorderLayout.SOUTH); return panel;
    }

    private boolean isStale(InventoryCountLine line) {
        Product product = currentStock.get(line.productId());
        return selectedCycle != null && !selectedCycle.completed() && line.counted()
                && (countedOutsideThisMonth(line) || product == null || product.stock() != line.expected());
    }

    private static boolean countedOutsideThisMonth(InventoryCountLine line) {
        return line.countedAt() == null || !YearMonth.from(line.countedAt()).equals(YearMonth.now());
    }

    private String lineStatus(InventoryCountLine line) {
        if (!line.counted()) return "Chưa đếm";
        if (isStale(line)) return "Cần đếm lại";
        return line.difference() < 0 ? "Thiếu" : line.difference() > 0 ? "Thừa" : "Khớp";
    }

    private boolean isMatched(InventoryCountLine line) {
        return line.counted() && line.difference() == 0 && !isStale(line);
    }

    private String exactProductId(String query) {
        return lines.keySet().stream().filter(id -> id.equalsIgnoreCase(query)).findFirst().orElse("");
    }

    private void refreshGrid() {
        if (updating) return;
        if (editorDirty) {
            showMessage("Số đếm chưa lưu. Hãy lưu hoặc đếm lại dòng trước khi đổi bộ lọc.", true);
            return;
        }
        String previousId = selectedLineId();
        String query = search.getText().strip();
        int separator = query.indexOf('*');
        if (separator >= 0) query = query.substring(0, separator).strip();
        String exactId = exactProductId(query);
        visible = index.search(query).stream().map(product -> lines.get(product.id()))
                .filter(line -> exactId.isEmpty() || line.productId().equals(exactId))
                .filter(line -> category.getSelectedIndex() <= 0 || line.category().equals(category.getSelectedItem()))
                .filter(this::matchesStatus).toList();
        updating = true;
        try {
            grid.setRows(visible);
            selectLine(previousId);
            if (grid.table.getSelectedRow() < 0 && grid.table.getRowCount() > 0) grid.table.setRowSelectionInterval(0, 0);
        } finally { updating = false; }
        grid.count.setText(Ui.number(visible.size()) + " / " + Ui.number(lines.size()) + " sản phẩm"
                + (writable && selectedCycle != null && !selectedCycle.completed() ? " · Nhập nhanh: SP001*12 rồi Enter · Ctrl + F tìm hàng" : ""));
        if (!editorDirty) loadEditor(false);
    }

    private boolean matchesStatus(InventoryCountLine line) {
        return switch (status.getSelectedIndex()) {
            case 0 -> (selectedCycle != null && selectedCycle.completed()) || !isMatched(line);
            case 1 -> !line.counted(); case 2 -> line.counted();
            case 3 -> line.counted() && line.difference() != 0;
            case 4 -> isStale(line); case 5 -> line.counted() && line.difference() < 0;
            case 6 -> line.counted() && line.difference() > 0;
            case 7 -> isMatched(line);
            default -> true;
        };
    }

    private String selectedLineId() {
        int row = grid.table.getSelectedRow();
        return row < 0 ? "" : grid.table.getValueAt(row, 0).toString();
    }

    private void selectLine(String id) {
        for (int row = 0; row < grid.table.getRowCount(); row++) if (grid.table.getValueAt(row, 0).equals(id)) {
            grid.table.setRowSelectionInterval(row, row);
            grid.table.scrollRectToVisible(grid.table.getCellRect(row, 0, true));
            return;
        }
        grid.table.clearSelection();
    }

    private void selectionChanged() {
        if (editorDirty) {
            if (!selectedLineId().equals(editingId)) {
                updating = true; try { selectLine(editingId); } finally { updating = false; }
                showMessage("Số đếm chưa lưu. Nhấn Lưu & đếm tiếp hoặc Đếm lại dòng.", true);
            }
            return;
        }
        loadEditor(false);
    }

    private void loadEditor(boolean recounting) {
        InventoryCountLine line = lines.get(selectedLineId());
        boolean open = selectedCycle != null && !selectedCycle.completed();
        boolean enabled = writable && open && line != null;
        actual.setEnabled(enabled); note.setEnabled(enabled); save.setEnabled(enabled); recount.setEnabled(enabled);
        updatingEditor = true;
        try {
            editorDirty = false; editingId = line == null ? "" : line.productId();
            if (selectedCycle == null || line == null) {
                selection.setText(selectedCycle == null ? "Chưa có số đếm thực tế" : "Chọn sản phẩm để ghi số lượng thực tế.");
                baseline.setText(line == null ? " " : line.productName() + " · Tồn hiện tại: " + Ui.number(line.expected()) + " " + line.unit());
                actual.setText(""); note.setText("");
                if (selectedCycle == null) {
                    showMessage(writable ? "Bấm Bắt đầu kiểm kê để mở đợt và nhập số đếm."
                            : "Bấm Bắt đầu kiểm kê để mở đợt cho nhân viên kho.", false);
                } else {
                    showMessage(" ", false);
                }
                return;
            }
            selection.setText(line.productId() + " · " + line.productName()); selection.setToolTipText(selection.getText());
            Product product = open ? currentStock.get(line.productId()) : null;
            editingExpected = open && product != null ? product.stock() : line.expected();
            baseline.setText((open ? "Tồn hệ thống hiện tại: " : "Tồn hệ thống lúc đếm: ") + Ui.number(editingExpected) + " " + line.unit()
                    + (isStale(line) ? countedOutsideThisMonth(line) ? " · Cần đếm lại trong tháng này."
                            : " · Mốc đã đếm cũ: " + Ui.number(line.expected()) + ", cần đếm lại." : ""));
            baseline.setToolTipText(baseline.getText());
            actual.setText(line.counted() && !isStale(line) && !recounting ? Integer.toString(line.actual()) : "");
            note.setText(line.note() == null ? "" : line.note());
            showMessage(!writable ? "Chế độ xem; nhân viên kho thực hiện ghi số đếm."
                    : !open ? "Đợt đã hoàn tất; dữ liệu lịch sử được giữ nguyên."
                    : "Nhập số thực tế và nhấn Enter để lưu rồi đếm tiếp. Hết hàng nhập 0.", false);
        } finally {
            updatingEditor = false;
            previewDifference();
            updateEditingControls();
        }
    }

    private void markEditorDirty() {
        if (updatingEditor || editingId.isEmpty() || !writable || selectedCycle == null || selectedCycle.completed()) return;
        editorDirty = true; finish.setEnabled(false); start.setEnabled(false);
        updateEditingControls();
        showMessage("Số đếm chưa lưu · Nhấn Enter hoặc Lưu & đếm tiếp.", false);
    }

    private void updateEditingControls() {
        search.setEnabled(!editorDirty);
        category.setEnabled(!editorDirty);
        status.setEnabled(!editorDirty);
        cycles.setEnabled(!editorDirty && cycles.getItemCount() > 1);
        export.setEnabled(selectedCycle != null && !editorDirty);
        template.setEnabled(!editorDirty && (selectedCycle == null || !selectedCycle.completed())
                && lines.values().stream().anyMatch(line -> !isMatched(line)));
        importFile.setEnabled(writable && !editorDirty && selectedCycle != null && !selectedCycle.completed());
    }

    private void refreshStock() {
        currentStock.clear();
        service.inventory(session).forEach(product -> currentStock.put(product.id(), product));
    }

    private void recountSelected() {
        refreshStock();
        loadEditor(true);
        refreshSummary(); updateReminder(); focusActual();
    }

    private void startCycle() {
        if (editorDirty) { showMessage("Hãy lưu số đếm đang nhập trước khi mở đợt.", true); return; }
        try {
            InventoryCycle cycle = service.startInventoryCycle(session);
            if (selectedCycle == null || !selectedCycle.id().equals(cycle.id())) {
                updating = true;
                try {
                    search.setText("");
                    category.setSelectedIndex(0);
                    status.setSelectedIndex(0);
                } finally { updating = false; }
            }
            selectedCycle = cycle;
            refresh();
            if (writable) selectNextUncounted("", 0);
            else showMessage("Đợt " + cycle.id() + " đang mở. Nhân viên kho có thể nhập số đếm.", false);
        } catch (RuntimeException ex) { showMessage(ex.getMessage(), true); }
    }

    private void saveCount() {
        if (!writable || selectedCycle == null || selectedCycle.completed() || editingId.isEmpty()) return;
        try {
            int value = Ui.parseQuantity(actual, "Số lượng thực tế");
            String savedId = editingId;
            int position = grid.table.getSelectedRow();
            persistCount(savedId, editingExpected, value, note.getText());
            selectNextUncounted(savedId, position);
        } catch (RuntimeException ex) { showMessage(ex.getMessage(), true); }
    }

    private void persistCount(String id, int expected, int value, String reason) {
        selectedCycle = service.recordInventoryCount(session, selectedCycle.id(), id, expected, value, reason);
        refreshAfterCount();
    }

    private void refreshAfterCount() {
        refreshStock();
        editorDirty = false;
        syncLines(selectedCycle.lines());
        refreshGrid(); refreshSummary(); updateReminder();
    }

    private void downloadTemplate() {
        if (!template.isEnabled()) return;
        JFileChooser chooser = excelChooser("Lưu mẫu kiểm kê");
        chooser.setSelectedFile(new java.io.File("Mau_kiem_ke_MiniMart.xlsx"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path path = chooser.getSelectedFile().toPath();
        if (!path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xlsx"))
            path = path.resolveSibling(path.getFileName() + ".xlsx");
        if (Files.exists(path) && !Ui.confirm(this, "File đã tồn tại. Ghi đè?")) return;
        try {
            InventoryWorkbook.writeTemplate(path, lines.values().stream().filter(line -> !isMatched(line)).toList());
            showMessage("Đã lưu mẫu Excel. Điền cột Thực tế rồi bấm Nhập Excel.", false);
        } catch (IOException ex) { Ui.error(this, ex); }
    }

    private void importExcel() {
        if (!importFile.isEnabled()) return;
        JFileChooser chooser = excelChooser("Chọn tệp số đếm kiểm kê");
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            ImportPreview batch = previewImport(InventoryWorkbook.read(chooser.getSelectedFile().toPath()));
            String description = "Lưu " + Ui.number(batch.counts().size()) + " số đếm vào đợt " + batch.cycleId() + "?"
                    + "\nKhớp " + Ui.number(batch.matched()) + " mã · Thiếu " + Ui.number(batch.shortage())
                    + " mã · Thừa " + Ui.number(batch.overage()) + " mã"
                    + (batch.recounted() == 0 ? "" : "\nGhi lại số đếm cho " + Ui.number(batch.recounted()) + " mã đã đếm.")
                    + "\nTồn kho sẽ được cập nhật khi hoàn tất đợt.";
            if (Ui.confirm(this, description)) applyImport(batch);
        } catch (IOException | RuntimeException ex) { Ui.error(this, ex); }
    }

    ImportPreview previewImport(List<InventoryWorkbook.Entry> entries) {
        if (!importFile.isEnabled()) throw new IllegalStateException("Mở đợt kiểm kê và lưu phần đang nhập trước khi nhập Excel.");
        Map<String, InventoryCountInput> counts = new LinkedHashMap<>();
        int matched = 0, shortage = 0, overage = 0, recounted = 0;
        for (InventoryWorkbook.Entry entry : entries) {
            String id = lines.containsKey(entry.productId()) ? entry.productId() : exactProductId(entry.productId());
            Product product = currentStock.get(id);
            if (product == null) throw new IllegalArgumentException("Dòng " + entry.row() + " · Mã " + entry.productId() + " không có trong đợt kiểm kê.");
            if (lines.get(id).counted()) recounted++;
            int expected = product.stock();
            if (entry.actual() == expected) matched++;
            else if (entry.actual() < expected) shortage++;
            else overage++;
            counts.put(id, new InventoryCountInput(expected, entry.actual(), entry.note().isEmpty() ? null : entry.note()));
        }
        return new ImportPreview(selectedCycle.id(), Map.copyOf(counts), matched, shortage, overage, recounted);
    }

    void applyImport(ImportPreview batch) {
        if (!importFile.isEnabled() || !selectedCycle.id().equals(batch.cycleId()))
            throw new IllegalStateException("Hãy mở đúng đợt kiểm kê trước khi lưu số đếm.");
        selectedCycle = service.recordInventoryCounts(session, batch.cycleId(), batch.counts());
        updating = true;
        try {
            search.setText("");
            status.setSelectedIndex(0);
        } finally { updating = false; }
        refreshAfterCount();
        showMessage("Đã nhập " + Ui.number(batch.counts().size()) + " số đếm từ Excel · " + Ui.number(batch.matched()) + " mã khớp tồn.", false);
    }

    private static JFileChooser excelChooser(String title) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(title);
        chooser.setAcceptAllFileFilterUsed(false);
        chooser.setFileFilter(new FileNameExtensionFilter("Tệp Excel (*.xlsx)", "xlsx"));
        return chooser;
    }

    private void selectNextUncounted(String previousId, int previousPosition) {
        int size = grid.table.getRowCount();
        int startAt = Math.max(0, previousPosition);
        for (int row = 0; row < size; row++) if (previousId.equals(grid.table.getValueAt(row, 0))) {
            startAt = row + 1;
            break;
        }
        String next = "";
        for (int offset = 0; offset < size; offset++) {
            String id = grid.table.getValueAt((startAt + offset) % size, 0).toString();
            InventoryCountLine line = lines.get(id);
            if (!line.counted() || isStale(line)) {
                next = id;
                break;
            }
        }
        updating = true; try { selectLine(next); } finally { updating = false; }
        loadEditor(false);
        if (!next.isEmpty()) focusActual();
        else if (selectedCycle != null && !selectedCycle.completed()) {
            focusSearch();
            showMessage(search.getText().isBlank() ? "Đã đếm xong các dòng trong bộ lọc."
                    : "Đã lưu số đếm. Gõ mã tiếp theo để tiếp tục.", false);
        }
    }

    private void finishCycle() {
        if (selectedCycle == null || selectedCycle.completed() || editorDirty) return;
        try {
            InventorySummary summary = service.summaryInventoryCycle(session, selectedCycle.id());
            String text = "Hoàn tất kiểm kê " + selectedCycle.period() + "?\nĐã đếm: " + summary.countedProducts() + "/" + summary.totalProducts()
                    + " sản phẩm\nChênh lệch: " + summary.changedProducts() + " mã\nThất thoát: " + Ui.number(summary.shortageUnits()) + " · Ước giá bán: " + Ui.money(summary.shortageValue())
                    + "\nThừa: " + Ui.number(summary.overageUnits()) + " · Ước giá bán: " + Ui.money(summary.overageValue())
                    + "\nXác nhận cập nhật tồn kho theo số thực tế và lưu lịch sử điều chỉnh?";
            if (!Ui.confirm(this, text)) return;
            selectedCycle = service.finishInventoryCycle(session, selectedCycle.id(), true);
            refresh(); showMessage("Đã hoàn tất kiểm kê và lưu lịch sử điều chỉnh tồn kho.", false);
        } catch (RuntimeException ex) { showMessage(ex.getMessage(), true); }
    }

    private void exportCycle() {
        if (editorDirty) { showMessage("Hãy lưu số đếm đang nhập trước khi xuất CSV.", true); return; }
        if (selectedCycle == null) return;
        InventoryCycle cycle = service.inventoryCycle(session, selectedCycle.id());
        try {
            Path path = InventoryCsv.save(this, "kiem-ke-" + reportMonth(cycle) + "-" + cycle.id() + ".csv", csv(cycle));
            if (path != null) showMessage("Đã xuất chi tiết kiểm kê: " + path, false);
        } catch (IOException ex) { showMessage("Không xuất được CSV: " + ex.getMessage(), true); }
    }

    private static YearMonth reportMonth(InventoryCycle cycle) {
        return cycle.completed() ? YearMonth.from(cycle.completedAt()) : YearMonth.now();
    }

    static String csv(InventoryCycle cycle) {
        StringBuilder text = new StringBuilder("\uFEFFMã đợt;Kỳ mở đợt;Trạng thái;Mã SP;Sản phẩm;Nhóm hàng;Đơn vị;Giá bán;Tồn hệ thống;Thực tế;Chênh lệch;Trị giá lệch;Người đếm;Ngày kiểm kê;Ghi chú;Thất thoát;Thừa;Tháng báo cáo;Ngày chốt\r\n");
        String month = reportMonth(cycle).toString();
        String closedAt = cycle.completed() ? cycle.completedAt().format(Ui.DATE_TIME) : "";
        for (InventoryCountLine line : cycle.lines()) {
            text.append(cell(cycle.id())).append(';').append(cell(cycle.period())).append(';').append(cell(cycle.completed() ? "Đã hoàn tất" : "Đang kiểm kê")).append(';')
                    .append(cell(line.productId())).append(';').append(cell(line.productName())).append(';').append(cell(line.category())).append(';').append(cell(line.unit())).append(';')
                    .append(line.price()).append(';').append(line.expected()).append(';').append(line.actual() == null ? "" : line.actual()).append(';')
                    .append(line.counted() ? line.difference() : "").append(';').append(line.counted() ? line.valueDifference() : "").append(';')
                    .append(cell(line.countedBy())).append(';').append(cell(line.countedAt() == null ? "" : line.countedAt().format(Ui.DATE_TIME))).append(';')
                    .append(cell(line.note())).append(';').append(line.counted() ? line.shortageUnits() : "").append(';')
                    .append(line.counted() ? line.overageUnits() : "").append(';').append(cell(month)).append(';')
                    .append(cell(closedAt)).append("\r\n");
        }
        return text.toString();
    }

    private void showMessage(String text, boolean error) {
        message.setText(text == null ? "Thao tác không thành công." : text);
        message.setForeground(error ? Ui.ORANGE : Ui.MUTED); message.setToolTipText(message.getText());
    }
}
