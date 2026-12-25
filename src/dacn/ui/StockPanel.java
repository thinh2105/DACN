package dacn.ui;

import dacn.model.Models.*;
import dacn.service.StoreService;
import dacn.service.ProductSearch;
import java.awt.*;
import java.util.List;
import javax.swing.*;

final class StockPanel extends JPanel {
    private final StoreService service;
    private final Session session;
    private final JTabbedPane tabs = new JTabbedPane();
    private JButton checkButton;
    private JPanel stockActions;
    private List<Product> indexedProducts = List.of();
    private ProductSearch.Index searchIndex;
    private final JTextField search = Ui.searchField(24, "Tìm sản phẩm trong kho…");
    private final JComboBox<String> filter = new JComboBox<>(new String[]{"Tất cả tồn kho", "Sắp hết (1–10)", "Hết hàng"});
    private final Ui.Grid<Product> products = new Ui.Grid<>(
            new String[]{"Mã SP", "Sản phẩm", "Nhóm hàng", "Đơn vị", "Tồn kho", "Tình trạng"},
            p -> new Object[]{p.id(), p.name(), p.category(), p.unit(), p.stock(),
                !p.active() ? "Ngừng bán" : p.stock() == 0 ? "Hết hàng" : p.stock() <= 10 ? "Sắp hết" : "Còn hàng"});
    private final Ui.Grid<GoodsReceipt> receipts = new Ui.Grid<>(
            new String[]{"Mã phiếu", "Thời gian", "Nhà cung cấp", "Người nhập", "Giá trị nhập"},
            r -> new Object[]{r.id(), r.createdAt(), r.supplierName(), r.employeeName(), new Ui.Money(r.total())});
    StockPanel(StoreService service, Session session, Runnable openInventory) {
        super(new BorderLayout(0, 16));
        setOpaque(false);
        this.service = service;
        this.session = session;
        search.setName("stockSearch");
        search.setToolTipText("Tìm mã, tên, nhóm hàng hoặc đơn vị; hỗ trợ không dấu và các từ ở bất kỳ thứ tự nào.");
        JPanel toolbar = Ui.panel(new BorderLayout());
        toolbar.add(Ui.flow(search, filter, Ui.button("Làm mới", false, this::refresh),
                Ui.button("Mở kiểm kê", false, openInventory)), BorderLayout.WEST);
        if (service.currentUser(session).role().allows(Permission.MANAGE_STOCK)) {
            toolbar.add(Ui.button("+ Lập phiếu nhập", true, this::receive), BorderLayout.EAST);
            checkButton = Ui.button("Kiểm kê sản phẩm đã chọn", false, this::check);
            checkButton.setEnabled(false);
            stockActions = Ui.flow(checkButton);
            add(stockActions, BorderLayout.SOUTH);
        }
        add(toolbar, BorderLayout.NORTH);
        tabs.addTab("Tồn kho", products);
        tabs.addTab("Lịch sử nhập hàng", receipts);
        add(tabs, BorderLayout.CENTER);
        tabs.addChangeListener(e -> {
            if (stockActions != null) stockActions.setVisible(tabs.getSelectedIndex() == 0);
            updateCheckAvailability();
            revalidate(); repaint();
        });
        products.table.getSelectionModel().addListSelectionListener(e -> updateCheckAvailability());
        receipts.onDoubleClick(() -> {
            GoodsReceipt receipt = receipts.selected();
            StringBuilder text = new StringBuilder(receipt.id() + " · " + receipt.supplierName() + "\n\n");
            receipt.lines().forEach(l -> text.append(l).append('\n'));
            text.append("\nTổng giá trị: ").append(Ui.money(receipt.total()));
            Ui.info(this, text.toString());
        });
        Ui.onChange(search, this::refreshProducts);
        filter.addActionListener(e -> Ui.act(this, this::refreshProducts));
        refresh();
    }
    private void updateCheckAvailability() {
        if (checkButton != null) checkButton.setEnabled(tabs.getSelectedIndex() == 0 && products.table.getSelectedRow() >= 0);
    }
    private void refresh() {
        refreshProducts();
        receipts.setRows(service.receipts(session));
    }
    private void refreshProducts() {
        List<Product> current = service.inventory(session);
        if (searchIndex == null || !indexedProducts.equals(current)) {
            indexedProducts = current;
            searchIndex = new ProductSearch.Index(current);
        }
        products.setRows(searchIndex.search(search.getText()).stream()
                .filter(p -> filter.getSelectedIndex() == 0 || filter.getSelectedIndex() == 1 && p.stock() > 0 && p.stock() <= 10
                        || filter.getSelectedIndex() == 2 && p.stock() == 0).toList());
        updateCheckAvailability();
    }
    private void receive() {
        if (GoodsReceiptPanel.show(this, service, session)) refresh();
    }
    private void check() {
        if (tabs.getSelectedIndex() != 0) throw new IllegalArgumentException("Mở tab Tồn kho và chọn sản phẩm cần kiểm kê.");
        Product product = products.selected();
        JTextField actual = Ui.field("", 24);
        JTextField note = Ui.field("Kiểm kê định kỳ", 24);
        Ui.Form form = new Ui.Form();
        form.addRow("Sản phẩm", Ui.label(product.name(), 14, Ui.DARK, true));
        form.addRow("Tồn kho hệ thống", Ui.label(Integer.toString(product.stock()), 16, Ui.GREEN, true));
        form.addRow("Số lượng thực tế *", actual);
        form.addRow("Ghi chú / lý do điều chỉnh *", note);
        if (Ui.edit(this, "Kiểm kê kho", form, () -> {
            int value = Ui.parseQuantity(actual, "Số lượng thực tế");
            int difference = value - product.stock();
            boolean confirmed = value == product.stock() || Ui.confirm(this,
                    "Tồn hệ thống: " + Ui.number(product.stock()) + " " + product.unit()
                            + "\nThực tế: " + Ui.number(value) + " " + product.unit()
                            + "\n" + (difference < 0 ? "Thất thoát: " : "Thừa: ")
                            + Ui.number(Math.abs(difference)) + " " + product.unit()
                            + "\nCập nhật tồn kho theo số lượng thực tế?");
            if (!confirmed) throw new IllegalArgumentException("Chưa xác nhận điều chỉnh. Bạn có thể kiểm tra lại hoặc chọn Hủy.");
            service.checkStock(session, product.id(), product.stock(), value, note.getText(), confirmed);
        })) refresh();
    }
}
