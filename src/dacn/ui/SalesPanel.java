package dacn.ui;

import dacn.model.Models.*;
import dacn.payment.VietQr.Account;
import dacn.service.StoreService;
import dacn.service.ProductSearch;
import java.awt.*;
import java.awt.event.*;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.time.LocalDate;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.TableCellRenderer;

final class SalesPanel extends JPanel {
    private record TransferAttempt(String customerId, Account account, CheckoutQuote quote, String reference) { }
    private final StoreService service;
    private final Session session;
    private final JTextField search = Ui.searchField(21, "Tên hoặc mã sản phẩm…");
    private final JTextField quantity = Ui.field("1", 4);
    private final JTextField cartQuantity = Ui.field("", 3);
    private final JTextField received = Ui.field("0", 14);
    private final JTextField pointsToUse = Ui.field("0", 7);
    private final JComboBox<String> category = new JComboBox<>(new String[]{"Tất cả nhóm hàng"});
    private final JComboBox<String> stock = new JComboBox<>(new String[]{"Tất cả tồn kho", "Còn hàng", "Sắp hết", "Hết hàng"});
    private final JComboBox<Object> customer = new JComboBox<>();
    private final JComboBox<PaymentMethod> payment = new JComboBox<>(PaymentMethod.checkoutOptions().toArray(PaymentMethod[]::new));
    private final JCheckBox failPayment = new JCheckBox("Mô phỏng chuyển khoản thất bại");
    private final JLabel total = Ui.label("0 đ", 28, Ui.GREEN, true);
    private final JLabel memberBalance = Ui.label("Khách lẻ · Không tích / đổi điểm", 11, Ui.MUTED, false);
    private final JLabel loyaltyBalance = Ui.label("Chọn khách thành viên để tích và đổi điểm.", 11, Ui.MUTED, false);
    private final JLabel loyaltySummary = Ui.label("Tiền hàng: 0 đ · Giảm điểm: 0 đ", 11, Ui.DARK, true);
    private final JLabel promotionSummary = Ui.label("Chưa có ưu đãi trong giỏ", 11, Ui.GREEN, true);
    private final JLabel loyaltyEarned = Ui.label("Khách lẻ không tích điểm.", 11, Ui.MUTED, false);
    private final JLabel validation = new JLabel(" ") {
        @Override public Dimension getPreferredSize() { return new Dimension(10, super.getPreferredSize().height); }
    };
    private final JButton maximumPoints = Ui.button("Dùng tối đa", false, this::useMaximumPoints);
    private final JButton pay = Ui.button("Thanh toán & xem hóa đơn  →", true, this::pay);
    private final JButton cartDecrease = Ui.button("−", false, () -> adjustCartQuantity(-1));
    private final JButton cartIncrease = Ui.button("+", false, () -> adjustCartQuantity(1));
    private final JButton removeCartLine = Ui.button("Xóa dòng", false, this::removeSelectedLine);
    private CheckoutQuote quote;
    private TransferAttempt transferAttempt;
    private boolean reloadingCustomers;
    private boolean updatingInputs;
    private boolean receivedManuallyEdited;
    private String selectedCustomerId = "";
    private String editedProductId = "";
    private boolean syncingCart;
    private boolean syncingCartEditor;
    private boolean cartQuantityDirty;
    private String quantityProblem = "";
    private String addProblem = "";
    private long displayedTotal = -1;
    private List<SaleLine> displayedLines = List.of();
    private final Map<String, String> promotionDescriptions = new LinkedHashMap<>();
    private List<Product> indexedProducts = List.of();
    private List<Promotion> indexedPromotions = List.of();
    private ProductSearch.Index searchIndex;
    private List<Product> visibleProducts = List.of();
    private LocalDate promotionDate;
    private boolean refreshingFilters;
    private String lastSearchCriteria = "";
    private final Ui.Grid<Product> products = new Ui.Grid<>(new String[]{"Mã", "Sản phẩm", "Giá bán", "Còn"},
            p -> new Object[]{p.id(), p.name(), new Ui.Money(p.price()), p.stock()});
    private final Ui.Grid<SaleLine> cart = new Ui.Grid<>(new String[]{"Sản phẩm", "SL", "Đơn giá", "Thành tiền"},
            l -> new Object[]{l.productName(), l.quantity(), new Ui.Money(l.price()), new Ui.Money(l.total())});

    SalesPanel(StoreService service, Session session) {
        super(new BorderLayout(14, 0));
        setOpaque(false);
        this.service = service;
        this.session = session;
        loyaltyBalance.setName("loyaltyBalance");
        loyaltySummary.setName("loyaltyPreview");
        promotionSummary.setName("promotionPreview");
        loyaltyEarned.setName("loyaltyEarned");
        validation.setName("loyaltyError");
        total.setName("checkoutTotal");
        search.setName("productSearch");
        category.setName("salesCategoryFilter");
        stock.setName("salesStockFilter");
        products.table.setName("salesProducts");
        quantity.setName("addQuantity");
        cartQuantity.setName("cartQuantity");
        cartDecrease.setName("cartDecrease");
        cartIncrease.setName("cartIncrease");
        cart.count.setName("quantityError");
        JPanel catalogue = Ui.panel(new BorderLayout(0, 12));
        JPanel find = Ui.panel(new BorderLayout(0, 8));
        JPanel caption = Ui.panel(new BorderLayout());
        JLabel titleLabel = Ui.label("Chọn sản phẩm", 17, Ui.DARK, true);
        titleLabel.setIcon(Ui.icon("bag", 20, Ui.GREEN)); titleLabel.setIconTextGap(8);
        caption.add(titleLabel, BorderLayout.WEST);
        caption.add(Ui.badge("Nhập nhanh: SP001*5", Ui.GREEN, Ui.PALE), BorderLayout.EAST);
        find.add(caption, BorderLayout.NORTH);
        search.setToolTipText("Tìm nhiều từ không dấu theo bất kỳ thứ tự nào; nhập SP001*5 rồi Enter để thêm nhanh.");
        JPanel searchBox = Ui.panel(new BorderLayout(0, 5));
        JPanel searchEntry = Ui.panel(new BorderLayout(6, 0));
        searchEntry.add(search, BorderLayout.CENTER);
        JButton clearSearch = Ui.button("×", false, () -> { search.setText(""); search.requestFocusInWindow(); });
        clearSearch.setName("productSearchClear");
        clearSearch.setToolTipText("Xóa từ khóa (Esc)");
        clearSearch.getAccessibleContext().setAccessibleName("Xóa từ khóa tìm sản phẩm");
        searchEntry.add(clearSearch, BorderLayout.EAST);
        searchBox.add(searchEntry, BorderLayout.CENTER);
        JPanel filters = Ui.panel(new GridLayout(1, 2, 8, 0));
        filters.add(category); filters.add(stock);
        searchBox.add(filters, BorderLayout.SOUTH);
        find.add(searchBox, BorderLayout.CENTER);
        catalogue.add(find, BorderLayout.NORTH);
        catalogue.add(products, BorderLayout.CENTER);
        JPanel catalogueBottom = Ui.panel(new BorderLayout(0, 8));
        catalogueBottom.add(Ui.flow(Ui.label("Số lượng mua", 12, Ui.MUTED, false), quantity,
                Ui.button("+ Thêm vào hóa đơn", true, this::addItem)), BorderLayout.NORTH);
        catalogueBottom.add(loyaltyPanel(), BorderLayout.CENTER);
        catalogue.add(catalogueBottom, BorderLayout.SOUTH);
        products.table.getColumnModel().getColumn(1).setPreferredWidth(220);
        installNameRenderer(products.table, true);
        products.onDoubleClick(this::addItem);
        JPanel bill = Ui.white(new BorderLayout(0, 10));
        bill.setBorder(new EmptyBorder(14, 16, 14, 16));
        bill.setPreferredSize(new Dimension(420, 0));
        JPanel title = Ui.panel(new BorderLayout(0, 8));
        JLabel billTitle = Ui.label("Hóa đơn hiện tại", 18, Ui.DARK, true);
        billTitle.setIcon(Ui.icon("receipt", 20, Ui.GREEN)); billTitle.setIconTextGap(8);
        title.add(billTitle, BorderLayout.NORTH);
        JPanel member = Ui.panel(new BorderLayout(8, 0));
        customer.addItem("Khách lẻ");
        service.customers(session).forEach(customer::addItem);
        member.add(customer, BorderLayout.CENTER);
        member.add(Ui.button("Tải lại", false, this::reloadCustomers), BorderLayout.EAST);
        title.add(member, BorderLayout.CENTER);
        memberBalance.setToolTipText("Đăng ký thành viên tại mục Khách hàng; điểm vừa tích chỉ được dùng ở hóa đơn sau.");
        title.add(memberBalance, BorderLayout.SOUTH);
        bill.add(title, BorderLayout.NORTH);
        bill.add(cart, BorderLayout.CENTER);
        cart.table.putClientProperty("minimart.compact", Boolean.TRUE);
        cart.setBorder(new EmptyBorder(8, 6, 8, 6));
        cart.table.getColumnModel().getColumn(0).setPreferredWidth(145);
        cart.table.getColumnModel().getColumn(1).setPreferredWidth(34);
        cart.table.getColumnModel().getColumn(1).setMinWidth(32);
        cart.table.getColumnModel().getColumn(2).setPreferredWidth(80);
        cart.table.getColumnModel().getColumn(3).setPreferredWidth(90);
        cart.table.getTableHeader().setToolTipText("Chọn dòng rồi dùng − / + hoặc nhập SL bên dưới và nhấn Enter. SL là số mua, chưa tính quà tặng.");
        installNameRenderer(cart.table, false);
        cartQuantity.setHorizontalAlignment(JTextField.CENTER);
        cartQuantity.setToolTipText("Số lượng mua của dòng đã chọn; Enter để cập nhật, nhập 0 để xóa dòng.");
        cartQuantity.getAccessibleContext().setAccessibleName("Số lượng mua của dòng đã chọn");
        cartDecrease.setToolTipText("Giảm 1 sản phẩm của dòng đã chọn");
        cartIncrease.setToolTipText("Tăng 1 sản phẩm của dòng đã chọn");
        for (JButton button : new JButton[]{cartDecrease, cartIncrease}) {
            button.setBackground(Ui.PALE);
            button.setForeground(Ui.GREEN);
            button.setBorder(new EmptyBorder(8, 9, 8, 9));
            button.setPreferredSize(new Dimension(32, cartQuantity.getPreferredSize().height));
        }
        removeCartLine.setBorder(new EmptyBorder(8, 9, 8, 9));
        JPanel checkout = Ui.panel(new BorderLayout(0, 8));
        JButton cancel = Ui.button("Hủy hóa đơn", false, () -> {
            if (Ui.confirm(this, "Hủy hóa đơn tạm hiện tại?")) {
                service.discardDraft(session);
                resetPaymentInputs();
                resetCartEditor();
                refresh();
            }
        });
        cancel.setBorder(new EmptyBorder(8, 9, 8, 9));
        JPanel cartActions = Ui.flow(cartDecrease, cartQuantity, cartIncrease, removeCartLine, cancel);
        cartActions.setLayout(new FlowLayout(FlowLayout.LEFT, 6, 0));
        checkout.add(cartActions, BorderLayout.NORTH);
        JPanel details = Ui.panel(new BorderLayout(0, 8));
        JPanel summary = Ui.rounded(new BorderLayout(8, 0), Ui.PALE, 14);
        summary.setBorder(new EmptyBorder(10, 12, 10, 12));
        summary.add(Ui.label("Tổng thanh toán", 12, Ui.GREEN, true), BorderLayout.WEST);
        total.setFont(new Font("Segoe UI", Font.BOLD, 25));
        summary.add(total, BorderLayout.EAST);
        details.add(summary, BorderLayout.NORTH);
        JPanel inputs = Ui.panel(new GridLayout(1, 2, 10, 0));
        JPanel method = Ui.panel(new BorderLayout(0, 5));
        JLabel methodLabel = Ui.label("Phương thức", 11, Ui.MUTED, true);
        methodLabel.setLabelFor(payment);
        method.add(methodLabel, BorderLayout.NORTH); method.add(payment, BorderLayout.CENTER);
        JPanel cashInput = Ui.panel(new BorderLayout(0, 5));
        JLabel cashLabel = Ui.label("Tiền khách đưa (đồng)", 11, Ui.MUTED, true);
        cashLabel.setLabelFor(received);
        cashInput.add(cashLabel, BorderLayout.NORTH); cashInput.add(received, BorderLayout.CENTER);
        inputs.add(method); inputs.add(cashInput);
        details.add(inputs, BorderLayout.CENTER);
        failPayment.setOpaque(false);
        failPayment.setForeground(Ui.MUTED);
        failPayment.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        details.add(failPayment, BorderLayout.SOUTH);
        checkout.add(details, BorderLayout.CENTER);
        pay.setBorder(new EmptyBorder(11, 10, 11, 10));
        checkout.add(pay, BorderLayout.SOUTH);
        bill.add(checkout, BorderLayout.SOUTH);
        add(catalogue, BorderLayout.CENTER);
        add(bill, BorderLayout.EAST);
        Ui.onChange(search, () -> { addProblem = ""; refreshProducts(); updateValidation(); });
        category.addActionListener(event -> { if (!refreshingFilters) { addProblem = ""; refreshProducts(); updateValidation(); } });
        stock.addActionListener(event -> { addProblem = ""; refreshProducts(); updateValidation(); });
        bindProductSearchKey(KeyEvent.VK_ESCAPE, "clearProductSearch", () -> search.setText(""));
        bindProductSearchKey(KeyEvent.VK_DOWN, "nextProductResult", () -> moveProductResult(1));
        bindProductSearchKey(KeyEvent.VK_UP, "previousProductResult", () -> moveProductResult(-1));
        Ui.onChange(quantity, () -> { addProblem = ""; updateValidation(); });
        Ui.onChange(cartQuantity, this::cartQuantityChanged);
        cartQuantity.addActionListener(event -> commitCartQuantity());
        cartQuantity.addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent event) {
                if (!syncingCart && cartQuantityDirty) commitCartQuantity();
            }
        });
        cart.table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting() && !syncingCart) cartSelectionChanged();
        });
        installQuantityKeys();
        pointsToUse.setName("pointsToUse");
        received.setName("received");
        Ui.onChange(pointsToUse, () -> { if (!updatingInputs) refreshQuote(); });
        Ui.onChange(received, () -> {
            if (!updatingInputs) {
                receivedManuallyEdited = true;
                updateValidation();
            }
        });
        customer.addActionListener(e -> { if (!reloadingCustomers) memberChanged(); });
        search.addActionListener(e -> addItem());
        products.table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "addVisibleProduct");
        products.table.getActionMap().put("addVisibleProduct", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { addItem(); }
        });
        payment.addActionListener(e -> Ui.act(this, this::paymentChanged));
        failPayment.setEnabled(false);
        refresh();
    }

    private void paymentChanged() {
        Object method = payment.getSelectedItem();
        boolean withQr = method == PaymentMethod.TRANSFER && TransferDialog.configuredAccount().isPresent();
        received.setEnabled(method == PaymentMethod.CASH);
        failPayment.setEnabled(method == PaymentMethod.TRANSFER && !withQr);
        String label = withQr ? "Tạo mã VietQR  →" : method == PaymentMethod.TRANSFER
                ? "Mô phỏng chuyển khoản  →" : "Thanh toán & xem hóa đơn  →";
        pay.setText(label);
        updateValidation();
    }

    private JPanel loyaltyPanel() {
        JPanel panel = Ui.white(new BorderLayout(0, 7));
        panel.setBorder(new EmptyBorder(12, 14, 10, 14));
        JPanel heading = Ui.panel(new BorderLayout(0, 4));
        JLabel title = Ui.label("Ưu đãi & điểm thành viên", 14, Ui.GREEN, true);
        title.setIcon(Ui.icon("spark", 17, Ui.GREEN));
        title.setIconTextGap(7);
        heading.add(title, BorderLayout.NORTH);
        heading.add(loyaltyBalance, BorderLayout.SOUTH);
        panel.add(heading, BorderLayout.NORTH);
        JPanel redeem = Ui.panel(new BorderLayout(10, 0));
        JLabel redeemLabel = Ui.label("Điểm muốn dùng", 11, Ui.MUTED, true);
        redeemLabel.setLabelFor(pointsToUse);
        redeem.add(redeemLabel, BorderLayout.WEST);
        redeem.add(pointsToUse, BorderLayout.CENTER);
        maximumPoints.setBorder(new EmptyBorder(8, 10, 8, 10));
        redeem.add(maximumPoints, BorderLayout.EAST);
        pointsToUse.setToolTipText("Nhập số điểm nguyên từ 0; 1 điểm giảm " + Ui.number(Loyalty.POINT_VALUE) + " đồng.");
        panel.add(redeem, BorderLayout.CENTER);
        JPanel summary = Ui.panel(new GridLayout(0, 1, 0, 3));
        summary.add(loyaltySummary);
        summary.add(promotionSummary);
        summary.add(loyaltyEarned);
        JLabel policy = Ui.label(Ui.number(Loyalty.EARN_EVERY) + "đ thực trả = 1 điểm · 1 điểm = "
                + Ui.number(Loyalty.POINT_VALUE) + "đ giảm", 10, Ui.MUTED, false);
        policy.setToolTipText("Tích điểm theo số tiền thực trả sau khi giảm; điểm vừa tích chỉ dùng cho hóa đơn sau.");
        summary.add(policy);
        validation.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        validation.setForeground(Ui.ORANGE);
        summary.add(validation);
        panel.add(summary, BorderLayout.SOUTH);
        return panel;
    }

    private String customerId() {
        return customer.getSelectedItem() instanceof Customer member ? member.id() : "";
    }

    private void memberChanged() {
        String nextId = customerId();
        if (!nextId.equals(selectedCustomerId)) {
            selectedCustomerId = nextId;
            setPoints("0");
        }
        refreshQuote();
    }

    private void reloadCustomers() {
        String previousId = customerId();
        reloadingCustomers = true;
        try {
            customer.removeAllItems();
            customer.addItem("Khách lẻ");
            for (Customer member : service.customers(session)) {
                customer.addItem(member);
                if (member.id().equals(previousId)) customer.setSelectedItem(member);
            }
        } finally { reloadingCustomers = false; }
        memberChanged();
    }
    void refreshData() {
        reloadCustomers();
        refresh();
    }
    private void refreshProducts() {
        List<Product> current = service.products(session);
        boolean productsChanged = searchIndex == null || !indexedProducts.equals(current);
        if (productsChanged) {
            indexedProducts = current;
            searchIndex = new ProductSearch.Index(current);
            String previous = (String) category.getSelectedItem();
            refreshingFilters = true;
            try {
                category.removeAllItems(); category.addItem("Tất cả nhóm hàng");
                current.stream().filter(Product::active).map(Product::category).distinct().sorted().forEach(category::addItem);
                if (previous != null && current.stream().anyMatch(p -> p.active() && p.category().equals(previous))) category.setSelectedItem(previous);
            } finally { refreshingFilters = false; }
        }
        List<Promotion> currentPromotions = service.promotions(session);
        LocalDate today = LocalDate.now();
        if (productsChanged || !indexedPromotions.equals(currentPromotions) || !today.equals(promotionDate)) {
            indexedPromotions = currentPromotions;
            promotionDate = today;
            promotionDescriptions.clear();
            for (Product product : current) if (product.active())
                promotionDescriptions.put(product.id(), service.promotionDescription(session, product.id()));
        }
        String query = search.getText().strip();
        if (query.contains("*")) query = query.substring(0, query.indexOf('*')).strip();
        String criteria = query + "\n" + category.getSelectedItem() + "\n" + stock.getSelectedIndex();
        boolean changed = !criteria.equals(lastSearchCriteria);
        String selectedId = !changed && products.table.getSelectedRow() >= 0
                ? products.table.getValueAt(products.table.getSelectedRow(), 0).toString() : "";
        lastSearchCriteria = criteria;
        visibleProducts = searchIndex.search(query).stream().filter(Product::active)
                .filter(product -> category.getSelectedIndex() <= 0 || product.category().equals(category.getSelectedItem()))
                .filter(this::matchesProductStock).toList();
        if (changed && products.table.getRowSorter() != null) products.table.getRowSorter().setSortKeys(List.of());
        products.setRows(visibleProducts);
        selectProductResult(selectedId);
    }

    private boolean matchesProductStock(Product product) {
        return switch (stock.getSelectedIndex()) {
            case 1 -> product.stock() > 0;
            case 2 -> product.stock() > 0 && product.stock() <= 10;
            case 3 -> product.stock() == 0;
            default -> true;
        };
    }

    private void selectProductResult(String productId) {
        for (int row = 0; row < products.table.getRowCount(); row++) if (products.table.getValueAt(row, 0).equals(productId)) {
            products.table.setRowSelectionInterval(row, row); return;
        }
        if (products.table.getRowCount() > 0) products.table.setRowSelectionInterval(0, 0);
    }

    private void bindProductSearchKey(int key, String name, Runnable command) {
        search.getInputMap().put(KeyStroke.getKeyStroke(key, 0), name);
        search.getActionMap().put(name, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { command.run(); }
        });
    }

    private void moveProductResult(int direction) {
        refreshProducts();
        int rows = products.table.getRowCount();
        if (rows == 0) return;
        int selected = products.table.getSelectedRow();
        int next = selected < 0 ? (direction > 0 ? 0 : rows - 1) : Math.max(0, Math.min(rows - 1, selected + direction));
        products.table.setRowSelectionInterval(next, next);
        products.table.scrollRectToVisible(products.table.getCellRect(next, 0, true));
        products.table.requestFocusInWindow();
    }
    private void refresh() {
        refreshProducts();
        Draft draft = service.draft(session);
        updateCart(draft.lines());
        refreshQuote();
    }

    private void updateCart(List<SaleLine> lines) {
        if (!displayedLines.equals(lines)) {
            String selectedId = selectedCartId();
            syncingCart = true;
            try {
                displayedLines = List.copyOf(lines);
                cart.setRows(lines);
                selectCartLine(selectedId);
            } finally { syncingCart = false; }
        }
        syncCartEditor();
        updateCartFooter();
    }

    private void updateCartFooter() {
        String problem = !quantityProblem.isBlank() ? quantityProblem : addProblem;
        if (!problem.isBlank()) {
            cart.count.setText(problem);
            cart.count.setForeground(Ui.ORANGE);
            cart.count.setToolTipText(problem);
            return;
        }
        List<SaleLine> lines = displayedLines;
        long gifts = lines.stream().mapToLong(SaleLine::giftQuantity).sum();
        cart.count.setForeground(Ui.MUTED);
        if (lines.isEmpty()) cart.count.setText("Chưa có sản phẩm trong hóa đơn.");
        else cart.count.setText(Ui.number(lines.size()) + " dòng sản phẩm" + (gifts > 0 ? " · Tặng " + Ui.number(gifts) + " sản phẩm" : ""));
        cart.count.setToolTipText(cart.count.getText());
    }

    private SaleLine selectedCartLine() {
        int row = cart.table.getSelectedRow();
        if (row < 0) return null;
        int modelRow = cart.table.convertRowIndexToModel(row);
        return modelRow >= 0 && modelRow < displayedLines.size() ? displayedLines.get(modelRow) : null;
    }

    private String selectedCartId() {
        SaleLine line = selectedCartLine();
        return line == null ? "" : line.productId();
    }

    private void selectCartLine(String productId) {
        for (int i = 0; i < displayedLines.size(); i++) if (displayedLines.get(i).productId().equals(productId)) {
            int row = cart.table.convertRowIndexToView(i);
            if (row >= 0) cart.table.setRowSelectionInterval(row, row);
            return;
        }
        cart.table.clearSelection();
    }

    private void cartSelectionChanged() {
        String next = selectedCartId();
        if (!next.equals(editedProductId) && cartQuantityDirty && !commitCartQuantity()) {
            syncingCart = true;
            try { selectCartLine(editedProductId); }
            finally { syncingCart = false; }
            return;
        }
        syncCartEditor();
        updateValidation();
    }

    private void syncCartEditor() {
        SaleLine selected = selectedCartLine();
        boolean enabled = selected != null;
        cartQuantity.setEnabled(enabled);
        cartDecrease.setEnabled(enabled);
        cartIncrease.setEnabled(enabled);
        removeCartLine.setEnabled(enabled);
        if (selected != null && selected.productId().equals(editedProductId) && cartQuantityDirty) return;
        syncingCartEditor = true;
        try {
            editedProductId = selected == null ? "" : selected.productId();
            cartQuantity.setText(selected == null ? "" : Integer.toString(selected.quantity()));
            cartQuantityDirty = false;
            quantityProblem = "";
        } finally { syncingCartEditor = false; }
    }

    private void resetCartEditor() {
        syncingCart = true;
        try { cart.table.clearSelection(); }
        finally { syncingCart = false; }
        editedProductId = "";
        cartQuantityDirty = false;
        quantityProblem = "";
        addProblem = "";
        syncCartEditor();
    }

    private int parseCartQuantity() {
        String text = cartQuantity.getText().strip();
        if (!text.matches("[0-9]{1,7}")) throw new IllegalArgumentException("Số lượng: nhập số nguyên từ 0 đến " + Ui.number(StoreService.MAX_STOCK) + ".");
        int value = Integer.parseInt(text);
        if (value > StoreService.MAX_STOCK) throw new IllegalArgumentException("Số lượng vượt " + Ui.number(StoreService.MAX_STOCK) + ".");
        return value;
    }

    private void cartQuantityChanged() {
        if (syncingCartEditor || editedProductId.isEmpty()) return;
        SaleLine selected = selectedCartLine();
        cartQuantityDirty = selected == null || !cartQuantity.getText().equals(Integer.toString(selected.quantity()));
        quantityProblem = "";
        if (cartQuantityDirty) {
            try { parseCartQuantity(); quantityProblem = "Nhấn Enter để cập nhật số lượng."; }
            catch (IllegalArgumentException ex) { quantityProblem = ex.getMessage(); }
        }
        updateCartFooter();
        updateValidation();
    }

    private boolean commitCartQuantity() {
        if (!cartQuantityDirty) return true;
        if (editedProductId.isEmpty()) return false;
        try {
            service.setDraftQuantity(session, editedProductId, parseCartQuantity());
            cartQuantityDirty = false;
            quantityProblem = "";
            refresh();
            return true;
        } catch (IllegalArgumentException | IllegalStateException | ArithmeticException ex) {
            quantityProblem = ex.getMessage();
            updateCartFooter();
            showValidation(quantityProblem);
            pay.setEnabled(false);
            return false;
        }
    }

    private void adjustCartQuantity(int change) {
        if (editedProductId.isEmpty()) return;
        try {
            int current = parseCartQuantity();
            int next = Math.max(0, Math.addExact(current, change));
            cartQuantity.setText(Integer.toString(next));
            cartQuantityDirty = true;
            commitCartQuantity();
        } catch (IllegalArgumentException | ArithmeticException ex) {
            quantityProblem = ex.getMessage();
            updateCartFooter();
            showValidation(quantityProblem);
            pay.setEnabled(false);
        }
    }

    private void removeSelectedLine() {
        SaleLine line = selectedCartLine();
        if (line == null) return;
        try {
            service.setDraftQuantity(session, line.productId(), 0);
            resetCartEditor();
            refresh();
        } catch (IllegalArgumentException | IllegalStateException ex) {
            quantityProblem = ex.getMessage(); updateCartFooter(); showValidation(quantityProblem); pay.setEnabled(false);
        }
    }

    private void installQuantityKeys() {
        for (KeyStroke key : new KeyStroke[]{KeyStroke.getKeyStroke('+'), KeyStroke.getKeyStroke(KeyEvent.VK_ADD, 0)})
            cart.table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(key, "cartIncrease");
        for (KeyStroke key : new KeyStroke[]{KeyStroke.getKeyStroke('-'), KeyStroke.getKeyStroke(KeyEvent.VK_SUBTRACT, 0)})
            cart.table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(key, "cartDecrease");
        cart.table.getActionMap().put("cartIncrease", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { adjustCartQuantity(1); }
        });
        cart.table.getActionMap().put("cartDecrease", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { adjustCartQuantity(-1); }
        });
    }

    private void installNameRenderer(JTable table, boolean catalogue) {
        TableCellRenderer base = table.getDefaultRenderer(Object.class);
        JPanel cell = new JPanel(new BorderLayout(0, 1));
        cell.setBorder(new EmptyBorder(3, 6, 3, 6));
        JLabel name = Ui.label("", 12, Ui.DARK, false);
        JLabel detail = Ui.label("", 10, Ui.GREEN, false);
        name.putClientProperty("html.disable", Boolean.TRUE);
        detail.putClientProperty("html.disable", Boolean.TRUE);
        cell.add(name, BorderLayout.CENTER);
        cell.add(detail, BorderLayout.SOUTH);
        table.getColumnModel().getColumn(catalogue ? 1 : 0).setCellRenderer((source, value, selected, focus, row, column) -> {
            Component standard = base.getTableCellRendererComponent(source, value, selected, focus, row, column);
            cell.setBackground(standard.getBackground());
            name.setForeground(standard.getForeground());
            name.setText(value == null ? "" : value.toString());
            String extra = "";
            String tooltip = "Sản phẩm: " + name.getText();
            if (catalogue) {
                String code = source.getValueAt(row, 0).toString();
                extra = promotionDescriptions.getOrDefault(code, "");
                if (extra == null) extra = "";
                if (!extra.isBlank()) tooltip += " · " + extra;
            } else {
                int modelRow = source.convertRowIndexToModel(row);
                if (modelRow >= 0 && modelRow < displayedLines.size()) {
                    SaleLine line = displayedLines.get(modelRow);
                    if (line.giftQuantity() > 0) extra = "Tặng " + line.giftQuantity() + " · " + Ui.money(line.giftCharge());
                    else if (line.priceDiscount() > 0) extra = "Ưu đãi -" + Ui.money(line.priceDiscount());
                    else if (line.promotionName() != null && !line.promotionName().isBlank()) extra = "Chưa đủ nhóm ưu đãi";
                    tooltip += " · Mua " + line.quantity() + " · Tặng " + line.giftQuantity() + " · Giao " + line.deliveredQuantity();
                    if (!line.promotionName().isBlank()) tooltip += " · " + line.promotionName();
                    if (line.giftQuantity() > 0) tooltip += " · Tiền quà " + Ui.money(line.giftCharge());
                    if (line.priceDiscount() > 0) tooltip += " · Giảm trực tiếp " + Ui.money(line.priceDiscount());
                }
            }
            detail.setText(extra);
            detail.setVisible(!extra.isBlank());
            cell.setToolTipText(tooltip);
            cell.getAccessibleContext().setAccessibleName(tooltip);
            // JTable's renderer pane does not validate nested components during headless printing.
            // Layout here also keeps both text lines visible on the first normal repaint.
            cell.setSize(source.getColumnModel().getColumn(column).getWidth(), source.getRowHeight(row));
            cell.doLayout();
            return cell;
        });
    }

    private void setPoints(String value) {
        updatingInputs = true;
        try { pointsToUse.setText(value); }
        finally { updatingInputs = false; }
    }

    private long parsePoints() {
        String value = pointsToUse.getText().strip();
        if (!value.matches("[0-9]{1,19}")) throw new IllegalArgumentException("Điểm sử dụng: nhập số nguyên từ 0.");
        try { return Long.parseLong(value); }
        catch (NumberFormatException ex) { throw new IllegalArgumentException("Số điểm sử dụng quá lớn."); }
    }

    private void useMaximumPoints() {
        Customer member = selectedMember();
        if (member == null) return;
        CheckoutQuote withoutPoints = service.quoteCheckout(session, customerId(), 0);
        setPoints(Long.toString(Math.min(withoutPoints.pointsBefore(), withoutPoints.total() / Loyalty.POINT_VALUE)));
        refreshQuote();
    }

    private void refreshQuote() {
        Draft draft = service.draft(session);
        Customer member = selectedMember();
        boolean registered = member != null;
        pointsToUse.setEnabled(registered);
        maximumPoints.setEnabled(registered && member.points() > 0 && !draft.lines().isEmpty());
        memberBalance.setText(registered ? "Điểm hiện có: " + Ui.number(member.points()) + " · Đổi điểm ở khung bên trái"
                : "Khách lẻ · Không tích / đổi điểm");
        loyaltyBalance.setText(registered ? "Hiện có " + Ui.number(member.points()) + " điểm · Chỉ dùng điểm đã tích trước."
                : "Chọn khách thành viên để tích và đổi điểm.");
        try {
            quote = service.quoteCheckout(session, customerId(), parsePoints());
            updateCart(quote.lines());
            total.setText(Ui.money(quote.total()));
            updatePromotionPreview(quote.lines(), quote.subtotal(), quote.promotionDiscount(), "Giảm điểm: " + Ui.money(quote.discount()));
            loyaltyEarned.setText(registered ? "Dự kiến tích +" + Ui.number(quote.pointsEarned()) + " điểm · Sau thanh toán: "
                    + Ui.number(quote.pointsAfter()) + " điểm" : "Khách lẻ không tích điểm.");
            if (!receivedManuallyEdited && displayedTotal != quote.total()) {
                updatingInputs = true;
                try { received.setText(Long.toString(quote.total())); }
                finally { updatingInputs = false; }
            }
            displayedTotal = quote.total();
            updateValidation();
        } catch (IllegalArgumentException | ArithmeticException ex) {
            quote = null;
            total.setText("—");
            updatePromotionPreview(draft.lines(), draft.subtotal(), draft.promotionDiscount(), "Chưa áp dụng điểm");
            loyaltyEarned.setText("Kiểm tra số điểm trước khi thanh toán.");
            showValidation(ex.getMessage());
            pay.setEnabled(false);
            updateValidation();
        }
    }

    private void updatePromotionPreview(List<SaleLine> lines, long subtotal, long promotionDiscount, String pointsSummary) {
        long giftCredit = lines.stream().mapToLong(SaleLine::giftCredit).sum();
        long gifts = lines.stream().mapToLong(SaleLine::giftQuantity).sum();
        long priceDiscount = promotionDiscount - giftCredit;
        loyaltySummary.setText("Tiền hàng: " + Ui.money(subtotal - giftCredit) + " · " + pointsSummary);
        String gift = gifts > 0 ? "Tặng " + Ui.number(gifts) + " SP (trị giá " + Ui.money(giftCredit) + ")" : "";
        String direct = priceDiscount > 0 ? "Giảm trực tiếp: -" + Ui.money(priceDiscount) : "";
        String preview = direct.isEmpty() || gift.isEmpty() ? direct + gift : direct + " · " + gift;
        promotionSummary.setText(preview.isEmpty() ? "Chưa có ưu đãi trong giỏ" : preview);
    }

    private void updateValidation() {
        String inputProblem = !quantityProblem.isBlank() ? quantityProblem : addProblem;
        if (!inputProblem.isBlank() || cartQuantityDirty) {
            showValidation(inputProblem.isBlank() ? "Nhấn Enter để cập nhật số lượng." : inputProblem);
            pay.setEnabled(false);
            updateCartFooter();
            return;
        }
        if (quote == null) { pay.setEnabled(false); return; }
        if (service.draft(session).lines().isEmpty()) {
            showValidation("Thêm sản phẩm để bắt đầu thanh toán.");
            pay.setEnabled(false);
            return;
        }
        if (payment.getSelectedItem() == PaymentMethod.CASH) {
            try {
                long amount = Ui.parseMoney(received, "Tiền khách đưa");
                if (amount > StoreService.MAX_TOTAL) throw new IllegalArgumentException("Tiền khách đưa vượt giới hạn cho phép.");
                if (amount < quote.total())
                    throw new IllegalArgumentException("Tiền khách đưa chưa đủ " + Ui.money(quote.total()) + ".");
            } catch (IllegalArgumentException ex) {
                showValidation(ex.getMessage());
                pay.setEnabled(false);
                return;
            }
        }
        validation.setForeground(Ui.GREEN);
        validation.setText("Sẵn sàng thanh toán · Điểm mới dùng ở hóa đơn sau.");
        validation.setToolTipText(validation.getText());
        pay.setEnabled(true);
    }

    private void showValidation(String message) {
        validation.setForeground(Ui.ORANGE);
        validation.setText(message);
        validation.setToolTipText(message);
    }

    private Customer selectedMember() {
        String id = customerId();
        return id.isEmpty() ? null : service.customers(session).stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
    }

    private void resetPaymentInputs() {
        transferAttempt = null;
        setPoints("0");
        receivedManuallyEdited = false;
        displayedTotal = -1;
    }
    private void addItem() {
        if (!commitCartQuantity()) return;
        try {
            refreshProducts();
            String text = search.getText().strip();
            String code = text;
            int amount;
            boolean shorthand = text.contains("*");
            if (shorthand) {
                String[] parts = text.split("\\*", -1);
                if (parts.length != 2 || parts[0].isBlank() || !parts[1].strip().matches("[0-9]{1,7}"))
                    throw new IllegalArgumentException("Nhập dạng SP001*5 để thêm 5 sản phẩm.");
                code = parts[0].strip();
                amount = Integer.parseInt(parts[1].strip());
                if (amount < 1 || amount > StoreService.MAX_STOCK)
                    throw new IllegalArgumentException("Số lượng thêm phải từ 1 đến " + Ui.number(StoreService.MAX_STOCK) + ".");
            } else amount = Ui.parseQuantity(quantity, "Số lượng");
            String lookup = code;
            List<Product> exact = service.products(session).stream().filter(p -> p.id().equalsIgnoreCase(lookup)).toList();
            if (shorthand && exact.isEmpty()) throw new IllegalArgumentException("Không tìm thấy mã sản phẩm: " + code + ".");
            if (!exact.isEmpty() && visibleProducts.stream().noneMatch(product -> product.id().equals(exact.get(0).id())))
                throw new IllegalArgumentException("Sản phẩm đang bị lọc hoặc đã ngừng bán. Đổi bộ lọc để thêm sản phẩm này.");
            if (visibleProducts.isEmpty()) throw new IllegalArgumentException("Không có sản phẩm phù hợp với từ khóa và bộ lọc.");
            Product selected = shorthand ? exact.get(0) : products.selected();
            service.addToDraft(session, selected.id(), amount);
            addProblem = "";
            refresh();
            syncingCart = true;
            try { selectCartLine(selected.id()); }
            finally { syncingCart = false; }
            syncCartEditor();
            updateValidation();
            search.requestFocusInWindow();
            search.selectAll();
        } catch (IllegalArgumentException | IllegalStateException | ArithmeticException ex) {
            addProblem = ex.getMessage();
            updateCartFooter();
            showValidation(addProblem);
            pay.setEnabled(false);
        }
    }
    private void pay() {
        if (!commitCartQuantity()) return;
        if (!addProblem.isBlank()) { showValidation(addProblem); return; }
        Draft draft = service.draft(session);
        if (draft.lines().isEmpty()) throw new IllegalArgumentException("Hãy thêm sản phẩm vào hóa đơn.");
        String member = customerId();
        CheckoutQuote current = service.quoteCheckout(session, member, parsePoints());
        PaymentMethod method = (PaymentMethod) payment.getSelectedItem();
        long amount = method == PaymentMethod.CASH ? Ui.parseMoney(received, "Tiền khách đưa") : current.total();
        Account account = method == PaymentMethod.TRANSFER ? TransferDialog.configuredAccount().orElse(null) : null;
        if (!ensureShift()) return;
        Invoice invoice;
        if (account != null) {
            CheckoutQuote transfer = service.quoteTransferInShift(session, member, current.pointsUsed());
            if (!confirmTransfer(member, account, transfer)) return;
            invoice = service.checkoutConfirmedTransfer(session, member, transfer);
        } else {
            String methodLabel = method == PaymentMethod.TRANSFER ? "chuyển khoản mô phỏng" : method.toString();
            String confirmation = "Xác nhận thanh toán " + Ui.money(current.total()) + " bằng " + methodLabel + "?";
            if (current.pointsUsed() > 0) {
                confirmation += "\nDùng " + Ui.number(current.pointsUsed()) + " điểm, giảm " + Ui.money(current.discount()) + ".";
            }
            if (method == PaymentMethod.TRANSFER) {
                confirmation += "\nĐể dùng mã QR thật, quản lý mở Tổng quan → Thiết lập VietQR.";
            }
            if (!Ui.confirm(this, confirmation)) return;
            invoice = service.checkoutInShift(session, member, method, amount, !failPayment.isSelected(), current.pointsUsed());
        }
        resetPaymentInputs();
        resetCartEditor();
        reloadCustomers();
        customer.setSelectedIndex(0);
        refresh();
        InvoiceDialog.show(this, invoice);
    }

    private boolean confirmTransfer(String member, Account account, CheckoutQuote transfer) {
        if (transfer.total() == 0) return Ui.confirm(this, "Tổng thanh toán là 0 đ. Chốt hóa đơn?");
        if (transferAttempt == null || !transferAttempt.customerId().equals(member)
                || !transferAttempt.account().equals(account) || !transferAttempt.quote().equals(transfer)) {
            String reference = "MM" + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                    .toUpperCase(java.util.Locale.ROOT);
            transferAttempt = new TransferAttempt(member, account, transfer, reference);
        }
        return TransferDialog.confirm(this, account, transfer.total(), transferAttempt.reference());
    }

    private boolean ensureShift() {
        if (service.activeShift(session) != null) return true;
        JTextField opening = Ui.field("0", 16);
        opening.setName("saleShiftOpeningCash");
        Ui.Form form = new Ui.Form();
        form.addRow("Nhập tiền mặt có sẵn tại quầy trước khi bán hàng", Ui.label("Chỉ tính tiền mặt có tại quầy.", 12, Ui.MUTED, false));
        form.addRow("Tiền mặt đầu ca (đồng) *", opening);
        return Ui.edit(this, "Mở ca bán hàng", form, () -> service.openShift(session, Ui.parseMoney(opening, "Tiền mặt đầu ca")));
    }
}
