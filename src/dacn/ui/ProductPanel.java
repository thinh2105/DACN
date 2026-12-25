package dacn.ui;

import dacn.model.Models.*;
import dacn.service.StoreService;
import dacn.service.ProductSearch;
import java.awt.*;
import java.awt.event.*;
import java.util.List;
import javax.swing.*;

final class ProductPanel extends JPanel {
    private final StoreService service;
    private final Session session;
    private final JTextField search = Ui.searchField(24, "Tìm mã, tên hoặc nhóm hàng…");
    private final JComboBox<String> status = new JComboBox<>(new String[]{"Tất cả trạng thái", "Đang bán", "Ngừng kinh doanh"});
    private final JComboBox<String> category = new JComboBox<>(new String[]{"Tất cả nhóm hàng"});
    private final JComboBox<String> stock = new JComboBox<>(new String[]{"Tất cả tồn kho", "Còn hàng", "Sắp hết", "Hết hàng"});
    private List<Product> indexedProducts = List.of();
    private ProductSearch.Index searchIndex;
    private List<Product> visibleProducts = List.of();
    private boolean refreshingFilters;
    private String lastCriteria = "";
    private final Ui.Grid<Product> grid = new Ui.Grid<>(
            new String[]{"Mã SP", "Tên sản phẩm", "Nhóm hàng", "Đơn vị", "Giá bán", "Tồn kho", "Trạng thái"},
            p -> new Object[]{p.id(), p.name(), p.category(), p.unit(), new Ui.Money(p.price()), p.stock(), p.active() ? "Đang bán" : "Ngừng bán"});

    ProductPanel(StoreService service, Session session) {
        super(new BorderLayout(0, 16));
        setOpaque(false);
        this.service = service;
        this.session = session;
        search.setName("productSearch");
        category.setName("productCategoryFilter");
        stock.setName("productStockFilter");
        status.setName("productStatusFilter");
        grid.table.setName("productTable");
        search.setToolTipText("Tìm mã, tên, nhóm hàng hoặc đơn vị; hỗ trợ không dấu và các từ ở bất kỳ thứ tự nào.");
        JPanel toolbar = Ui.panel(new BorderLayout(0, 8));
        JPanel searchRow = Ui.panel(new BorderLayout(10, 0));
        JPanel searchBox = Ui.panel(new BorderLayout(6, 0));
        searchBox.add(search, BorderLayout.CENTER);
        JButton clear = Ui.button("×", false, () -> { search.setText(""); search.requestFocusInWindow(); });
        clear.setName("productSearchClear");
        clear.setToolTipText("Xóa từ khóa (Esc)");
        clear.getAccessibleContext().setAccessibleName("Xóa từ khóa tìm sản phẩm");
        searchBox.add(clear, BorderLayout.EAST);
        searchRow.add(searchBox, BorderLayout.CENTER);
        boolean editable = service.currentUser(session).role().allows(Permission.MANAGE_PRODUCTS);
        JPanel actions = Ui.panel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.add(Ui.button("Làm mới", false, this::refresh));
        if (editable) actions.add(Ui.button("+ Thêm sản phẩm", true, () -> edit(null)));
        searchRow.add(actions, BorderLayout.EAST);
        toolbar.add(searchRow, BorderLayout.NORTH);
        category.setPreferredSize(new Dimension(230, category.getPreferredSize().height));
        status.setPreferredSize(new Dimension(170, status.getPreferredSize().height));
        stock.setPreferredSize(new Dimension(160, stock.getPreferredSize().height));
        JPanel filters = Ui.panel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        filters.add(Ui.label("Lọc theo", 11, Ui.MUTED, true));
        filters.add(category); filters.add(status); filters.add(stock);
        toolbar.add(filters, BorderLayout.SOUTH);
        add(toolbar, BorderLayout.NORTH);
        add(grid, BorderLayout.CENTER);
        if (editable) {
            add(Ui.flow(Ui.button("Sửa sản phẩm", false, () -> edit(grid.selected())),
                    Ui.button("Đổi trạng thái kinh doanh", false, () -> {
                        Product product = grid.selected();
                        if (Ui.confirm(this, (product.active() ? "Ngừng kinh doanh " : "Mở bán lại ") + product.name() + "?")) {
                            service.setProductActive(session, product.id(), !product.active());
                            refresh();
                        }
                    }), Ui.button("Bổ sung hàng mẫu", false, () -> {
                        int added = service.addSampleProducts(session);
                        refresh();
                        Ui.info(this, added == 0 ? "Danh mục đã có đủ các mã hàng mẫu."
                                : "Đã bổ sung " + Ui.number(added) + " sản phẩm mẫu.");
                    })), BorderLayout.SOUTH);
            grid.onDoubleClick(() -> edit(grid.selected()));
        }
        Ui.onChange(search, this::refresh);
        status.addActionListener(e -> Ui.act(this, this::refresh));
        category.addActionListener(e -> { if (!refreshingFilters) Ui.act(this, this::refresh); });
        stock.addActionListener(e -> Ui.act(this, this::refresh));
        search.addActionListener(e -> { refresh(); grid.table.requestFocusInWindow(); });
        bindSearchKey(KeyEvent.VK_ESCAPE, "clearProductSearch", () -> search.setText(""));
        bindSearchKey(KeyEvent.VK_DOWN, "nextProductResult", () -> moveResult(1));
        bindSearchKey(KeyEvent.VK_UP, "previousProductResult", () -> moveResult(-1));
        grid.table.getColumnModel().getColumn(1).setPreferredWidth(240);
        refresh();
    }
    private void refresh() {
        List<Product> current = service.products(session);
        if (searchIndex == null || !indexedProducts.equals(current)) {
            indexedProducts = current;
            searchIndex = new ProductSearch.Index(current);
            String previous = (String) category.getSelectedItem();
            refreshingFilters = true;
            try {
                category.removeAllItems(); category.addItem("Tất cả nhóm hàng");
                current.stream().map(Product::category).distinct().sorted().forEach(category::addItem);
                if (previous != null && current.stream().anyMatch(p -> p.category().equals(previous))) category.setSelectedItem(previous);
            } finally { refreshingFilters = false; }
        }
        String criteria = search.getText() + "\n" + category.getSelectedItem() + "\n" + status.getSelectedIndex() + "\n" + stock.getSelectedIndex();
        boolean changed = !criteria.equals(lastCriteria);
        String selected = changed ? "" : selectedProductId();
        lastCriteria = criteria;
        visibleProducts = searchIndex.search(search.getText()).stream()
                .filter(p -> status.getSelectedIndex() == 0 || p.active() == (status.getSelectedIndex() == 1))
                .filter(p -> category.getSelectedIndex() <= 0 || p.category().equals(category.getSelectedItem()))
                .filter(this::matchesStock).toList();
        if (changed && grid.table.getRowSorter() != null) grid.table.getRowSorter().setSortKeys(List.of());
        grid.setRows(visibleProducts);
        selectResult(selected);
    }

    private boolean matchesStock(Product product) {
        return switch (stock.getSelectedIndex()) {
            case 1 -> product.stock() > 0;
            case 2 -> product.stock() > 0 && product.stock() <= 10;
            case 3 -> product.stock() == 0;
            default -> true;
        };
    }

    private String selectedProductId() {
        int row = grid.table.getSelectedRow();
        return row < 0 ? "" : grid.table.getValueAt(row, 0).toString();
    }

    private void selectResult(String id) {
        for (int row = 0; row < grid.table.getRowCount(); row++) if (grid.table.getValueAt(row, 0).equals(id)) {
            grid.table.setRowSelectionInterval(row, row); return;
        }
        if (grid.table.getRowCount() > 0) grid.table.setRowSelectionInterval(0, 0);
    }

    private void bindSearchKey(int key, String action, Runnable command) {
        search.getInputMap().put(KeyStroke.getKeyStroke(key, 0), action);
        search.getActionMap().put(action, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { command.run(); }
        });
    }

    private void moveResult(int direction) {
        refresh();
        int rows = grid.table.getRowCount();
        if (rows == 0) return;
        int selected = grid.table.getSelectedRow();
        int next = selected < 0 ? (direction > 0 ? 0 : rows - 1) : Math.max(0, Math.min(rows - 1, selected + direction));
        grid.table.setRowSelectionInterval(next, next);
        grid.table.scrollRectToVisible(grid.table.getCellRect(next, 0, true));
        grid.table.requestFocusInWindow();
    }
    private void edit(Product product) {
        boolean creating = product == null;
        JTextField id = Ui.field(creating ? "" : product.id(), 24);
        id.setEditable(creating);
        JTextField name = Ui.field(creating ? "" : product.name(), 24);
        JTextField category = Ui.field(creating ? "Thực phẩm khô" : product.category(), 24);
        JTextField unit = Ui.field(creating ? "Gói" : product.unit(), 24);
        JTextField price = Ui.field(creating ? "0" : Long.toString(product.price()), 24);
        JTextField stock = Ui.field(creating ? "0" : Integer.toString(product.stock()), 24);
        Ui.Form form = new Ui.Form();
        form.addRow("Mã sản phẩm *", id);
        form.addRow("Tên sản phẩm *", name);
        form.addRow("Nhóm hàng *", category);
        form.addRow("Đơn vị tính *", unit);
        form.addRow("Giá bán (đồng, không dấu phân cách) *", price);
        form.addRow("Số lượng tồn kho *", stock);
        if (Ui.edit(this, creating ? "Thêm sản phẩm" : "Sửa sản phẩm", form, () -> service.saveProduct(session,
                new Product(id.getText(), name.getText(), category.getText(), unit.getText(),
                        Ui.parseMoney(price, "Giá bán"), Ui.parseQuantity(stock, "Tồn kho"), true), creating))) refresh();
    }
}
