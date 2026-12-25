package dacn.ui;

import dacn.TestAccounts;

import dacn.data.DataStore;
import dacn.data.DataStore.State;
import dacn.data.StateStore;
import dacn.model.Models.*;
import dacn.service.StoreService;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import javax.swing.plaf.basic.BasicHTML;

/** Checks user actions that a static screenshot cannot detect. Uses isolated data. */
public final class UiRegressionTest {
    private static int checks;
    private static int failures;

    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory(Path.of("build"), "ui-regression-");
        try (StoreService seed = TestAccounts.open(directory)) { }
        State state;
        try (DataStore file = new DataStore(directory)) { state = file.load(); }
        state.invoices.clear();
        SaleLine line = new SaleLine("SP001", "Sữa", "Hộp", 8000, 1);
        for (var entry : List.of(
                new Object[]{"JAN31", LocalDateTime.of(2026, 1, 31, 10, 0)},
                new Object[]{"FEB01", LocalDateTime.of(2026, 2, 1, 9, 0)})) {
            String id = (String) entry[0];
            state.invoices.put(id, new Invoice(id, (LocalDateTime) entry[1], "NV002", "Thu ngân", "", "Khách lẻ",
                    List.of(line), PaymentMethod.CASH, 8000));
        }
        State prepared = state;
        StateStore memory = new StateStore() {
            @Override public State load() { return prepared.copy(); }
            @Override public void save(State updated) { }
            @Override public Path directory() { return directory; }
            @Override public String description() { return "UI regression data"; }
            @Override public void close() { }
        };
        try (StoreService service = TestAccounts.open(memory)) {
            Session manager = service.login("admin", TestAccounts.password());
            Session cashier = service.login("banhang", TestAccounts.password());
            Session warehouse = service.login("kho", TestAccounts.password());
            service.addToDraft(cashier, "SP001", 1);
            SwingUtilities.invokeAndWait(() -> {
                Ui.setup();
                invoiceSorting(service, manager);
                salesNavigation(service, cashier);
                stockSelection(service, warehouse);
                literalProductName();
            });
        }
        if (failures > 0) throw new AssertionError(failures + " UI regressions failed out of " + checks + " checks.");
        System.out.println("PASS: " + checks + " UI interaction checks (date sorting, sale form, inventory selection, literal names).");
    }

    private static void invoiceSorting(StoreService service, Session manager) {
        ReportsPanel reports = new ReportsPanel(service, manager, false);
        List<JTextField> dates = findAll(reports, JTextField.class);
        dates.get(0).setText("2026-01-01");
        dates.get(1).setText("2026-02-28");
        button(reports, "Áp dụng").doClick();
        JTable table = findAll(reports, JTable.class).get(0);
        table.getRowSorter().toggleSortOrder(1);
        check(table.getValueAt(0, 0).equals("JAN31"), "timestamps sort chronologically across months");
        Component cell = table.prepareRenderer(table.getCellRenderer(0, 1), 0, 1);
        check(cell instanceof JLabel label && label.getText().matches("\\d{2}/\\d{2}/\\d{4} \\d{2}:\\d{2}"),
                "timestamp display retains Vietnamese date format");
        table.getRowSorter().toggleSortOrder(1);
        check(table.getValueAt(0, 0).equals("FEB01"), "descending timestamp sort");
    }

    private static void salesNavigation(StoreService service, Session cashier) {
        AppPanel app = new AppPanel(service, cashier, () -> { });
        app.navigate("Bán hàng");
        SalesPanel before = findAll(app, SalesPanel.class).get(0);
        JComboBox<?> customer = customerCombo(before);
        customer.setSelectedIndex(1);
        String customerId = ((Customer) customer.getSelectedItem()).id();
        JTextField received = findAll(before, JTextField.class).stream().filter(f -> f.getColumns() == 14).findFirst().orElseThrow();
        received.setText("50000");
        JComboBox<?> payment = findAll(before, JComboBox.class).stream()
                .filter(c -> c.getItemAt(0) instanceof PaymentMethod).findFirst().orElseThrow();
        check(payment.getItemCount() == 2 && payment.getItemAt(0) == PaymentMethod.CASH
                && payment.getItemAt(1) == PaymentMethod.TRANSFER, "new sales offer only cash and transfer");
        payment.setSelectedItem(PaymentMethod.TRANSFER);
        app.navigate("Khách hàng");
        service.registerCustomer(cashier, "Khách vừa đăng ký", "0000090011", "");
        app.navigate("Bán hàng");
        SalesPanel after = findAll(app, SalesPanel.class).get(0);
        Object selected = customerCombo(after).getSelectedItem();
        check(selected instanceof Customer member && member.id().equals(customerId), "selected member survives navigation");
        check(findAll(after, JTextField.class).stream().filter(f -> f.getColumns() == 14).findFirst().orElseThrow().getText().equals("50000"),
                "cash received survives navigation");
        check(findAll(after, JComboBox.class).stream().filter(c -> c.getItemAt(0) instanceof PaymentMethod)
                .findFirst().orElseThrow().getSelectedItem() == PaymentMethod.TRANSFER, "payment method survives navigation");
        check(customerCombo(after).getItemCount() == service.customers(cashier).size() + 1, "returning to sales reloads new members");
        check(service.draft(cashier).lines().size() == 1, "navigation retains current draft lines");
    }

    private static void stockSelection(StoreService service, Session warehouse) {
        StockPanel panel = new StockPanel(service, warehouse, () -> { });
        JButton checkButton = button(panel, "Kiểm kê sản phẩm đã chọn");
        JTabbedPane tabs = findAll(panel, JTabbedPane.class).get(0);
        check(!checkButton.isEnabled(), "stock check disabled without a selected product");
        JTable table = findAll(tabs.getComponentAt(0), JTable.class).get(0);
        table.setRowSelectionInterval(0, 0);
        check(checkButton.isEnabled(), "stock check enabled for selected product");
        tabs.setSelectedIndex(1);
        check(!checkButton.isEnabled(), "receipt tab cannot act on a hidden stock selection");
        tabs.setSelectedIndex(0);
        check(checkButton.isEnabled(), "returning to stock restores valid selection");
    }

    private static void literalProductName() {
        Ui.Grid<String> grid = new Ui.Grid<>(new String[]{"Tên"}, value -> new Object[]{value});
        grid.setRows(List.of("<html><b>Tên sản phẩm</b></html>"));
        Component rendered = grid.table.prepareRenderer(grid.table.getCellRenderer(0, 0), 0, 0);
        check(rendered instanceof JComponent cell && cell.getClientProperty(BasicHTML.propertyKey) == null,
                "product names render as literal text, not HTML");
    }

    private static JComboBox<?> customerCombo(Component parent) {
        return findAll(parent, JComboBox.class).stream().filter(c -> c.getItemCount() > 1 && c.getItemAt(1) instanceof Customer)
                .findFirst().orElseThrow();
    }
    private static JButton button(Component parent, String title) {
        return findAll(parent, JButton.class).stream().filter(b -> b.getText().equals(title)).findFirst().orElseThrow();
    }
    private static <T> List<T> findAll(Component parent, Class<T> type) {
        List<T> result = new ArrayList<>();
        if (type.isInstance(parent)) result.add(type.cast(parent));
        if (parent instanceof Container container) for (Component child : container.getComponents()) result.addAll(findAll(child, type));
        return result;
    }
    private static void check(boolean condition, String label) {
        checks++;
        if (!condition) { failures++; System.err.println("FAIL: " + label); }
    }
}
