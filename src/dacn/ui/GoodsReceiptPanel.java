package dacn.ui;

import dacn.model.Models.Product;
import dacn.model.Models.ReceiptLine;
import dacn.model.Models.Session;
import dacn.model.Models.Supplier;
import dacn.service.ProductSearch;
import dacn.service.StoreService;
import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

final class GoodsReceiptPanel extends JPanel {
    private static final int RESULT_LIMIT = 60;
    private static final Pattern QUICK = Pattern.compile("([A-Za-z0-9_-]{2,30})\\s*\\*\\s*([0-9]{1,7})(?:\\s*@\\s*([0-9]{1,10}))?");

    private final ProductSearch.Index index;
    private final Map<String, Product> byCode;
    private final JComboBox<Supplier> supplier;
    private final JTextField search = Ui.searchField(20, "Tìm mã hoặc tên sản phẩm…");
    private final JTextField quantity = Ui.field("1", 5);
    private final JTextField cost = Ui.field("", 10);
    private final JLabel pickedLabel = Ui.label("Chọn sản phẩm để nhập", 12, Ui.DARK, true);
    private final JLabel total = Ui.label("", 14, Ui.GREEN, true);
    private final JLabel message = Ui.label(" ", 11, Ui.MUTED, false);
    private final JButton add = Ui.button("+ Thêm dòng", true, () -> attempt(this::addFromFields));
    private final Ui.Grid<Product> results = new Ui.Grid<>(
            new String[]{"Mã SP", "Sản phẩm", "Đơn vị", "Tồn kho"},
            p -> new Object[]{p.id(), p.name(), p.unit(), p.stock()});
    private final Ui.Grid<ReceiptLine> detail = new Ui.Grid<>(
            new String[]{"Mã SP", "Sản phẩm", "SL", "Giá nhập", "Thành tiền"},
            line -> new Object[]{line.productId(), line.productName(), line.quantity(),
                    new Ui.Money(line.cost()), new Ui.Money(line.total())});
    private final List<ReceiptLine> lines = new ArrayList<>();
    private Product picked;
    private int editingRow = -1;

    GoodsReceiptPanel(List<Product> products, List<Supplier> suppliers) {
        super(new BorderLayout(0, 10));
        setBackground(Ui.BG);
        setBorder(new EmptyBorder(12, 14, 8, 14));
        index = new ProductSearch.Index(products);
        byCode = products.stream().collect(Collectors.toMap(product -> product.id().toUpperCase(Locale.ROOT), Function.identity(),
                (first, second) -> first));
        supplier = new JComboBox<>(suppliers.toArray(Supplier[]::new));
        search.setName("receiptProductSearch"); quantity.setName("receiptQuantity"); cost.setName("receiptCost");
        results.table.setName("receiptProductResults"); detail.table.setName("receiptDetailTable");
        pickedLabel.setName("receiptPickedProduct"); total.setName("receiptTotal"); message.setName("receiptMessage");
        supplier.setName("receiptSupplier");

        JPanel header = Ui.panel(new BorderLayout(10, 0));
        JLabel supplierLabel = Ui.label("Nhà cung cấp", 12, Ui.MUTED, true);
        supplierLabel.setLabelFor(supplier);
        header.add(supplierLabel, BorderLayout.WEST);
        header.add(supplier, BorderLayout.CENTER);
        add(header, BorderLayout.NORTH);

        JPanel catalogue = Ui.panel(new BorderLayout(0, 5));
        JPanel lookup = Ui.panel(new BorderLayout(0, 4));
        lookup.add(search, BorderLayout.NORTH);
        lookup.add(Ui.label("Nhập nhanh: SP001*5@7000", 11, Ui.MUTED, false), BorderLayout.SOUTH);
        catalogue.add(lookup, BorderLayout.NORTH);
        catalogue.add(results, BorderLayout.CENTER);
        JPanel draft = Ui.panel(new BorderLayout(0, 5));
        draft.add(Ui.label("Hàng trên phiếu", 13, Ui.DARK, true), BorderLayout.NORTH);
        draft.add(detail, BorderLayout.CENTER);
        draft.add(Ui.flow(Ui.button("Sửa dòng", false, () -> attempt(this::editLine)),
                Ui.button("Xóa dòng", false, () -> attempt(this::deleteLine))), BorderLayout.SOUTH);
        JSplitPane columns = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, catalogue, draft);
        columns.setBorder(BorderFactory.createEmptyBorder());
        columns.setBackground(Ui.BG);
        columns.setDividerSize(7);
        columns.setResizeWeight(0.47);
        columns.setDividerLocation(425);
        columns.setPreferredSize(new Dimension(930, 337));
        catalogue.setMinimumSize(new Dimension(240, 0));
        draft.setMinimumSize(new Dimension(255, 0));
        add(columns, BorderLayout.CENTER);

        JPanel editor = Ui.white(new BorderLayout(0, 4));
        editor.setBorder(new EmptyBorder(8, 12, 8, 12));
        JPanel editorHeading = Ui.panel(new BorderLayout(10, 0));
        editorHeading.add(pickedLabel, BorderLayout.CENTER);
        editorHeading.add(total, BorderLayout.EAST);
        editor.add(editorHeading, BorderLayout.NORTH);
        JPanel inputs = Ui.panel(new GridLayout(1, 3, 8, 0));
        inputs.add(field("Số lượng", quantity));
        inputs.add(field("Giá nhập (đồng)", cost));
        JPanel addRow = Ui.panel(new BorderLayout());
        addRow.add(add, BorderLayout.SOUTH);
        inputs.add(addRow);
        editor.add(inputs, BorderLayout.CENTER);
        editor.add(message, BorderLayout.SOUTH);
        add(editor, BorderLayout.SOUTH);

        compactTable(results.table, 74, 192, 58, 72);
        compactTable(detail.table, 73, 175, 47, 90, 105);
        detail.count.setVisible(false);
        Ui.onChange(search, this::searchChanged);
        search.addActionListener(e -> attempt(this::chooseSearchResult));
        quantity.addActionListener(e -> focusAndSelect(cost));
        cost.addActionListener(e -> attempt(this::addFromFields));
        results.onDoubleClick(() -> attempt(() -> pick(results.selected(), 1, false)));
        detail.onDoubleClick(() -> attempt(this::editLine));
        bind(search, "DOWN", "nextResult", () -> moveResult(1));
        bind(search, "UP", "previousResult", () -> moveResult(-1));
        bind(this, "ESCAPE", "clearReceiptEntry", this::clearEntry);
        searchChanged();
        refreshDetail();
    }

    private static void compactTable(JTable table, int... widths) {
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.putClientProperty("minimart.compact", Boolean.TRUE);
        Runnable adaptColumns = () -> {
            float scale = Math.max(1f, table.getFont().getSize2D() / 13f);
            table.setRowHeight(Math.max(36, table.getFontMetrics(table.getFont()).getHeight() + 6));
            for (int i = 0; i < widths.length; i++) {
                table.getColumnModel().getColumn(i).setPreferredWidth(Math.round(widths[i] * scale));
            }
        };
        adaptColumns.run();
        table.addPropertyChangeListener("font", event -> adaptColumns.run());
    }

    private static JPanel field(String text, JTextField input) {
        JPanel field = Ui.panel(new BorderLayout(0, 3));
        JLabel label = Ui.label(text, 12, Ui.MUTED, true);
        label.setLabelFor(input);
        field.add(label, BorderLayout.NORTH);
        field.add(input, BorderLayout.SOUTH);
        return field;
    }

    private static void bind(JComponent component, String key, String name, Runnable run) {
        int condition = component instanceof JTextField ? WHEN_FOCUSED : WHEN_ANCESTOR_OF_FOCUSED_COMPONENT;
        component.getInputMap(condition).put(KeyStroke.getKeyStroke(key), name);
        component.getActionMap().put(name, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { run.run(); }
        });
    }

    private static void focusAndSelect(JTextField field) {
        field.requestFocusInWindow();
        field.selectAll();
    }

    private void searchChanged() {
        picked = null;
        editingRow = -1;
        pickedLabel.setText("Chọn sản phẩm để nhập");
        pickedLabel.setToolTipText(null);
        add.setText("+ Thêm dòng");
        quantity.setText("1");
        cost.setText("");
        String query = search.getText().split("[*@]", 2)[0].strip();
        List<Product> found = index.search(query);
        results.setRows(found.subList(0, Math.min(RESULT_LIMIT, found.size())));
        results.count.setVisible(found.isEmpty() || found.size() > RESULT_LIMIT);
        results.count.setText(found.isEmpty() ? "Không tìm thấy sản phẩm phù hợp."
                : "Hiện " + RESULT_LIMIT + " / " + Ui.number(found.size()) + " kết quả · Gõ thêm để thu hẹp");
        if (!query.isEmpty() && !found.isEmpty()) results.table.setRowSelectionInterval(0, 0);
        feedback(" ", false);
    }

    private void moveResult(int step) {
        int size = results.table.getRowCount();
        if (size == 0) return;
        int selected = results.table.getSelectedRow();
        int next = selected < 0 && step < 0 ? size - 1 : Math.clamp(selected + step, 0, size - 1);
        results.table.setRowSelectionInterval(next, next);
        results.table.scrollRectToVisible(results.table.getCellRect(next, 0, true));
    }

    private void chooseSearchResult() {
        String query = search.getText().strip();
        if (query.contains("*") || query.contains("@")) {
            var match = QUICK.matcher(query);
            if (!match.matches()) throw new IllegalArgumentException("Nhập theo mẫu SP001*5 hoặc SP001*5@7000.");
            Product product = byCode.get(match.group(1).toUpperCase(Locale.ROOT));
            if (product == null) throw new IllegalArgumentException("Mã sản phẩm chưa có hoặc đã ngừng bán.");
            int amount = Integer.parseInt(match.group(2));
            Long unitCost = match.group(3) == null ? null : Long.parseLong(match.group(3));
            validateValues(amount, unitCost == null ? 0 : unitCost);
            if (unitCost == null) pick(product, amount, true);
            else putLine(product, amount, unitCost);
        } else pick(currentProduct(), 1, false);
    }

    private void pick(Product product, int amount, boolean focusCost) {
        editingRow = -1;
        picked = product;
        showPicked(product);
        quantity.setText(Integer.toString(amount));
        cost.setText("");
        focusAndSelect(focusCost ? cost : quantity);
    }

    private void showPicked(Product product) {
        pickedLabel.setText(product.id() + " · " + product.name());
        pickedLabel.setToolTipText(pickedLabel.getText());
        add.setText(editingRow >= 0 ? "Cập nhật dòng" : "+ Thêm dòng");
        feedback(" ", false);
    }

    private void addFromFields() {
        if (picked == null && (search.getText().contains("*") || search.getText().contains("@"))) {
            chooseSearchResult();
            return;
        }
        Product product = picked == null ? currentProduct() : picked;
        int amount = Ui.parseQuantity(quantity, "Số lượng");
        long unitCost = Ui.parseMoney(cost, "Giá nhập");
        putLine(product, amount, unitCost);
    }

    private Product currentProduct() {
        Product exact = byCode.get(search.getText().strip().toUpperCase(Locale.ROOT));
        return exact != null ? exact : results.selected();
    }

    private static void validateValues(int amount, long unitCost) {
        if (amount < 1 || amount > StoreService.MAX_STOCK)
            throw new IllegalArgumentException("Số lượng nhập cần từ 1 đến " + Ui.number(StoreService.MAX_STOCK) + ".");
        if (unitCost < 0 || unitCost > StoreService.MAX_PRICE)
            throw new IllegalArgumentException("Giá nhập cần từ 0 đến " + Ui.money(StoreService.MAX_PRICE) + ".");
    }

    private void putLine(Product product, int amount, long unitCost) {
        validateValues(amount, unitCost);
        long newStock = (long) product.stock() + amount;
        long newTotal = Math.multiplyExact((long) amount, unitCost);
        int mergeRow = -1;
        for (int i = 0; i < lines.size(); i++) {
            ReceiptLine line = lines.get(i);
            if (i == editingRow) continue;
            if (Long.MAX_VALUE - newTotal < line.total()) {
                throw new IllegalArgumentException("Tổng giá trị phiếu vượt giới hạn.");
            }
            newTotal += line.total();
            if (!line.productId().equals(product.id())) continue;
            newStock += line.quantity();
            if (line.cost() == unitCost) mergeRow = i;
        }
        if (newStock > StoreService.MAX_STOCK) {
            throw new IllegalArgumentException(product.name() + " sẽ vượt giới hạn tồn " + Ui.number(StoreService.MAX_STOCK) + ".");
        }
        if (mergeRow >= 0) {
            amount += lines.get(mergeRow).quantity();
            lines.set(mergeRow, new ReceiptLine(product.id(), product.name(), amount, unitCost));
            if (editingRow >= 0) lines.remove(editingRow);
        } else {
            ReceiptLine line = new ReceiptLine(product.id(), product.name(), amount, unitCost);
            if (editingRow >= 0) lines.set(editingRow, line); else lines.add(line);
        }
        refreshDetail();
        clearEntry();
        feedback("Đã cập nhật " + product.id() + " trong phiếu.", false);
    }

    private int selectedDetailIndex() {
        int row = detail.table.getSelectedRow();
        if (row < 0) throw new IllegalArgumentException("Chọn một dòng trong bảng Hàng trên phiếu.");
        return detail.table.convertRowIndexToModel(row);
    }

    private void editLine() {
        int row = selectedDetailIndex();
        ReceiptLine line = lines.get(row);
        search.setText(line.productId());
        editingRow = row;
        picked = byCode.get(line.productId().toUpperCase(Locale.ROOT));
        showPicked(picked);
        quantity.setText(Integer.toString(line.quantity()));
        cost.setText(Long.toString(line.cost()));
        focusAndSelect(quantity);
    }

    private void deleteLine() {
        lines.remove(selectedDetailIndex());
        refreshDetail();
        clearEntry();
    }

    private void refreshDetail() {
        detail.setRows(lines);
        long amount = 0;
        for (ReceiptLine line : lines) amount = Math.addExact(amount, line.total());
        total.setText(Ui.number(lines.size()) + " dòng · " + Ui.money(amount));
    }

    private void clearEntry() {
        if (search.getText().isEmpty()) searchChanged(); else search.setText("");
        focusAndSelect(search);
    }

    private void attempt(Runnable action) {
        try { action.run(); }
        catch (IllegalArgumentException | IllegalStateException | ArithmeticException ex) { feedback(ex.getMessage(), true); }
    }

    private void feedback(String text, boolean error) {
        message.setText(text);
        message.setToolTipText(text);
        message.setForeground(error ? Ui.ORANGE : Ui.MUTED);
    }

    List<ReceiptLine> receiptLines() {
        if (picked != null || !search.getText().isBlank() || !cost.getText().isBlank() || !quantity.getText().equals("1")) {
            throw new IllegalArgumentException("Còn dòng đang nhập. Thêm vào phiếu hoặc nhấn Esc để bỏ dòng nháp.");
        }
        if (lines.isEmpty()) throw new IllegalArgumentException("Thêm ít nhất một sản phẩm trước khi lưu phiếu.");
        return List.copyOf(lines);
    }

    static boolean show(Component owner, StoreService service, Session session) {
        List<Product> products = service.inventory(session).stream().filter(Product::active).toList();
        List<Supplier> suppliers = service.suppliers(session);
        if (products.isEmpty() || suppliers.isEmpty()) throw new IllegalArgumentException("Cần có sản phẩm và nhà cung cấp trước khi nhập hàng.");
        GoodsReceiptPanel panel = new GoodsReceiptPanel(products, suppliers);
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(owner), "Lập phiếu nhập", Dialog.ModalityType.APPLICATION_MODAL);
        boolean[] saved = {false};
        Runnable close = () -> {
            if (panel.lines.isEmpty() || Ui.confirm(dialog, "Hủy phiếu đang nhập?")) dialog.dispose();
        };
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        dialog.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent event) { close.run(); }
            @Override public void windowOpened(WindowEvent event) { focusAndSelect(panel.search); }
        });
        JButton save = Ui.button("Lưu phiếu nhập", true, () -> panel.attempt(() -> {
            Supplier selected = (Supplier) panel.supplier.getSelectedItem();
            if (selected == null) throw new IllegalArgumentException("Chọn nhà cung cấp.");
            service.receiveGoods(session, selected.id(), panel.receiptLines());
            saved[0] = true;
            dialog.dispose();
        }));
        dialog.add(panel, BorderLayout.CENTER);
        JPanel actions = new JPanel(new BorderLayout());
        actions.setBackground(Ui.BG);
        JLabel shortcut = Ui.label("Ctrl + Enter để lưu phiếu", 11, Ui.MUTED, false);
        shortcut.setBorder(new EmptyBorder(0, 14, 0, 0));
        actions.add(shortcut, BorderLayout.CENTER);
        actions.add(Ui.flow(Ui.button("Quay lại", false, close), save), BorderLayout.EAST);
        dialog.add(actions, BorderLayout.SOUTH);
        dialog.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ctrl ENTER"), "saveReceipt");
        dialog.getRootPane().getActionMap().put("saveReceipt", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { save.doClick(); }
        });
        dialog.pack();
        GraphicsConfiguration graphics = owner.getGraphicsConfiguration();
        if (graphics == null) graphics = dialog.getGraphicsConfiguration();
        Rectangle bounds = graphics.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(graphics);
        int width = bounds.width - insets.left - insets.right;
        int height = bounds.height - insets.top - insets.bottom;
        dialog.setMinimumSize(new Dimension(Math.min(width, 675), Math.min(height, 445)));
        dialog.setSize(Math.min(width, 995), Math.min(height, 620));
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
        return saved[0];
    }
}
