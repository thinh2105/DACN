package dacn.ui;

import dacn.TestAccounts;

import dacn.data.DataStore;
import dacn.data.DataStore.State;
import dacn.data.InventoryWorkbook;
import dacn.data.StateStore;
import dacn.model.Models.*;
import dacn.service.StoreService;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Runs manual-count controls on the EDT without opening finish/export dialogs. */
public final class MonthlyInventoryUiTest {
    private static int checks;
    private MonthlyInventoryUiTest() { }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("build"));
        Path directory = Files.createTempDirectory(Path.of("build"), "monthly-inventory-ui-");
        try (StoreService bootstrap = TestAccounts.open(directory)) { }
        State fixture;
        try (DataStore store = new DataStore(directory)) { fixture = store.load(); }
        State fullCatalogue = fixture.copy();
        fullCatalogue.inventoryCycles.clear();
        fixture.products.clear(); fixture.invoices.clear(); fixture.drafts.clear(); fixture.promotions.clear();
        fixture.receipts.clear(); fixture.checks.clear(); fixture.inventoryCycles.clear();
        fixture.products.put("INV_A", new Product("INV_A", "Hàng thử A", "Nhóm A", "Hộp", 1_000, 10, true));
        fixture.products.put("INV_B", new Product("INV_B", "Hàng thử B", "Nhóm B", "Gói", 2_500, 4, true));
        fixture.products.put("INV_ZERO", new Product("INV_ZERO", "Hàng ngừng bán hết kho", "Nhóm A", "Cái", 500, 0, false));
        State[] persisted = {fixture.copy()};
        StateStore memory = new StateStore() {
            @Override public State load() { return persisted[0].copy(); }
            @Override public void save(State next) { persisted[0] = next.copy(); }
            @Override public Path directory() { return directory; }
            @Override public String description() { return "Isolated monthly-count UI fixture"; }
            @Override public void close() { }
        };
        try (StoreService service = TestAccounts.open(memory)) {
            Session warehouse = service.login("kho", TestAccounts.password());
            Session manager = service.login("admin", TestAccounts.password());
            SwingUtilities.invokeAndWait(() -> {
                Ui.setup();
                exercise(service, warehouse, manager, persisted);
                csvContract();
                density(fullCatalogue, directory);
                oldMonthCounts(fixture, directory);
            });
        }
        System.out.println("PASS: " + checks + " monthly inventory UI checks (warehouse tab, explicit actuals, "
                + "save-next, global progress, stale recounts, Excel, read-only history, CSV and compact layout).");
    }

    private static void exercise(StoreService service, Session warehouse, Session manager, State[] persisted) {
        AppPanel app = new AppPanel(service, warehouse, () -> { });
        app.navigate("Kho hàng"); app.setSize(1200, 720); layout(app);
        StockPanel stock = all(app, StockPanel.class).get(0);
        check(all(stock, JTabbedPane.class).getFirst().getTabCount() == 2, "stock workspace separates inventory from receipts");
        all(stock, JButton.class).stream().filter(button -> button.getText().equals("Mở kiểm kê")).findFirst().orElseThrow().doClick();
        layout(app);
        InventoryPage inventory = named(app, InventoryPage.class, "inventoryPage");
        check(inventory.getTabCount() == 2 && inventory.getTitleAt(0).equals("Đếm hàng")
                && inventory.getTitleAt(1).equals("Lịch sử kiểm kê"), "dedicated inventory screen exposes counting and history");
        MonthlyInventoryPanel panel = all(inventory, MonthlyInventoryPanel.class).get(0);
        JTable table = named(panel, JTable.class, "monthlyInventoryTable");
        JTextField actual = named(panel, JTextField.class, "inventoryActual");
        JTextField note = named(panel, JTextField.class, "inventoryNote");
        JTextField search = named(panel, JTextField.class, "monthlyInventorySearch");
        JComboBox<?> group = named(panel, JComboBox.class, "monthlyInventoryCategory");
        JComboBox<?> status = named(panel, JComboBox.class, "monthlyInventoryStatus");
        JLabel message = named(panel, JLabel.class, "inventoryMessage");
        JButton start = named(panel, JButton.class, "inventoryStart");
        JButton save = named(panel, JButton.class, "inventorySaveNext");
        JButton finish = named(panel, JButton.class, "inventoryFinish");
        JButton export = named(panel, JButton.class, "inventoryExport");
        check(start.isEnabled() && !finish.isEnabled() && !actual.isEnabled(), "new month can start but cannot finish before a cycle or manual counts");
        check(table.getRowCount() == 3 && progress(panel).equals("0 / 3") && !export.isEnabled()
                && table.getValueAt(row(table, "INV_A"), 2).equals(10)
                && table.getValueAt(row(table, "INV_A"), 3) == null && table.getValueAt(row(table, "INV_A"), 6) == null
                && persisted[0].inventoryCycles.isEmpty(),
                "before opening a cycle the current catalogue is read-only and no counts or cycles are synthesized");
        start.doClick(); layout(app);
        InventoryCycle opened = service.inventoryCycles(warehouse).get(0);
        String cycleId = opened.id();
        check(table.getRowCount() == 3 && table.getValueAt(row(table, "INV_ZERO"), 3) == null,
                "monthly table includes inactive zero-stock products with a blank uncounted actual");
        check(table.getValueAt(row(table, "INV_ZERO"), 4) == null && table.getValueAt(row(table, "INV_ZERO"), 6) == null,
                "uncounted rows leave loss and count date blank");
        check(actual.isEnabled() && actual.getText().isEmpty() && progress(panel).equals("0 / 3"),
                "manual input is blank instead of copying expected stock");
        check(!finish.isEnabled() && export.isEnabled(), "open cycle can export partial counts but cannot finish");
        actual.setText("8"); note.setText("Số chưa lưu của A");
        check(named(panel, JLabel.class, "inventoryDifferencePreview").getText().equals("Thiếu 2"),
                "preview shows the shortage before the operator saves");
        check(!search.isEnabled() && !group.isEnabled() && !status.isEnabled() && !export.isEnabled(),
                "an unsaved manual count disables search, filters and CSV export");
        search.setText("INV_B*7"); search.postActionEvent();
        check(!line(service.inventoryCycle(warehouse, cycleId), "INV_B").counted() && actual.getText().equals("8"),
                "quick count cannot save another product while a manual edit is pending");
        search.setText("INV_B"); group.setSelectedItem("Nhóm B"); status.setSelectedItem("Chưa đếm");
        check(selectedId(table).equals("INV_A") && actual.getText().equals("8")
                && note.getText().equals("Số chưa lưu của A"),
                "attempted filter changes cannot highlight another product while editing A");
        export.doClick();
        check(service.summaryInventoryCycle(warehouse, cycleId).countedProducts() == 0,
                "disabled export does not submit an unsaved manual count");
        search.setText(""); group.setSelectedIndex(0); status.setSelectedIndex(0);
        actual.setText("abc"); actual.postActionEvent();
        check(actual.getText().equals("abc") && service.summaryInventoryCycle(warehouse, cycleId).countedProducts() == 0
                && !message.getText().isBlank(), "invalid manual input is retained and explained without counting a product");
        check(!search.isEnabled() && !group.isEnabled() && !status.isEnabled() && !export.isEnabled()
                && selectedId(table).equals("INV_A"), "failed validation keeps the editor-to-product guard active");
        actual.setText("8"); note.setText("Thiếu hai hộp"); actual.postActionEvent();
        check(line(service.inventoryCycle(warehouse, cycleId), "INV_A").actual() == 8
                && persisted[0].inventoryCycles.get(cycleId).lines().stream().anyMatch(l -> l.productId().equals("INV_A") && l.counted()),
                "Enter persists the actual count through the service");
        check(selectedId(table).equals("INV_B") && actual.getText().isEmpty() && progress(panel).equals("1 / 3"),
                "saving advances to the next uncounted product and leaves its actual blank");
        check(search.isEnabled() && group.isEnabled() && status.isEnabled() && export.isEnabled()
                && !line(service.inventoryCycle(warehouse, cycleId), "INV_B").counted(),
                "successful save restores filters/export and writes only the product that owned the editor");
        actual.setText("7"); note.setText("Dư ba gói"); save.doClick(); layout(app);
        check(selectedId(table).equals("INV_ZERO") && actual.getText().isEmpty() && progress(panel).equals("2 / 3"),
                "save-next advances to a zero-stock product without auto-counting it");
        JViewport viewport = (JViewport) table.getParent();
        check(viewport.getViewRect().contains(table.getCellRect(table.getSelectedRow(), 0, true)),
                "the next selected manual-count row is scrolled into view");
        search.setText("INV_A");
        check(table.getRowCount() == 1 && progress(panel).equals("2 / 3"), "search narrows rows but never narrows global count progress");
        group.setSelectedItem("Nhóm B");
        check(table.getRowCount() == 0 && progress(panel).equals("2 / 3"), "combined filters keep whole-cycle progress when no row is visible");
        search.setText(""); group.setSelectedIndex(0); status.setSelectedItem("Chưa đếm");
        check(table.getRowCount() == 1 && table.getValueAt(0, 0).equals("INV_ZERO") && actual.getText().isEmpty(),
                "uncounted filter isolates the remaining explicit zero count");
        check(!finish.isEnabled(), "two counted products cannot finish a three-product cycle");
        actual.setText("0"); actual.postActionEvent();
        check(service.summaryInventoryCycle(warehouse, cycleId).countedProducts() == 3 && progress(panel).equals("3 / 3"),
                "manual zero is accepted and completes count progress");
        check(table.getRowCount() == 0 && finish.isEnabled(), "finish readiness uses all cycle lines even when the active filter hides counted rows");
        check(service.inventory(warehouse).stream().filter(p -> p.id().equals("INV_A")).findFirst().orElseThrow().stock() == 10,
                "UI saves still leave physical stock unchanged until finishing");
        status.setSelectedIndex(0);
        check(table.getRowCount() == 2 && row(table, "INV_A") >= 0 && row(table, "INV_B") >= 0,
                "a manually counted match disappears from the default list, while discrepancies remain");
        status.setSelectedItem("Khớp");
        check(table.getRowCount() == 1 && selectedId(table).equals("INV_ZERO"),
                "the matching result remains available for review");
        status.setSelectedIndex(0);
        Product product = service.products(manager).stream().filter(p -> p.id().equals("INV_A")).findFirst().orElseThrow();
        service.saveProduct(manager, product.withStock(9), false);
        panel.refresh(); status.setSelectedItem("Cần đếm lại"); layout(app);
        check(table.getRowCount() == 1 && table.getValueAt(0, 0).equals("INV_A") && stale(panel).contains("1"),
                "refresh marks a previously counted stock baseline as stale");
        check(!finish.isEnabled() && actual.getText().isEmpty(), "stale stock blocks finish and requires a blank fresh actual");
        named(panel, JButton.class, "inventoryRecount").doClick();
        check(actual.getText().isEmpty() && named(panel, JLabel.class, "inventoryExpected").getText().contains("9"),
                "recount shows current expected stock without inventing a new manual actual");
        actual.setText("8"); note.setText("Đã đếm lại theo tồn mới"); save.doClick();
        check(line(service.inventoryCycle(warehouse, cycleId), "INV_A").expected() == 9
                && line(service.inventoryCycle(warehouse, cycleId), "INV_A").actual() == 8,
                "recount saves the new expected baseline and actual");
        check(finish.isEnabled() && stale(panel).contains("0"), "valid recount restores completion readiness");
        status.setSelectedIndex(0); layout(app); render(app, "monthly-inventory-open.png");
        for (String name : List.of("inventoryCycleSelector", "monthlyInventorySearch", "monthlyInventoryCategory", "monthlyInventoryStatus",
                "inventoryActual", "inventoryNote", "inventoryStart", "inventorySaveNext", "inventoryFinish", "inventoryExport",
                "inventoryExcelTemplate", "inventoryExcelImport"))
            visible(named(panel, JComponent.class, name), app, name);

        InventoryCycle completed = service.finishInventoryCycle(warehouse, cycleId, true);
        panel.refresh();
        check(table.getValueAt(row(table, "INV_A"), 2).equals(9) && table.getValueAt(row(table, "INV_A"), 3).equals(8)
                && table.getValueAt(row(table, "INV_A"), 4).equals(1) && table.getValueAt(row(table, "INV_A"), 5).equals(0)
                && table.getValueAt(row(table, "INV_A"), 6).equals(line(completed, "INV_A").countedAt()),
                "completed count compares historical stock and actuals and displays a positive loss with its counted date");
        check(table.getValueAt(row(table, "INV_B"), 4).equals(0) && table.getValueAt(row(table, "INV_B"), 5).equals(3),
                "overage is separated from loss");
        check(!actual.isEnabled() && !note.isEnabled() && !save.isEnabled() && !finish.isEnabled() && !start.isEnabled(),
                "completed historical results and this month's start are read-only");
        check(export.isEnabled() && named(panel, JLabel.class, "inventoryReminder").getText().contains("Đã hoàn tất"),
                "completed cycle remains exportable and clears the monthly reminder");
        service.saveProduct(manager, new Product("INV_NEW", "Hàng nhập sau khi hoàn tất", "Nhóm mới", "Cái", 1_000, 2, true), true);
        panel.refresh();
        check(table.getRowCount() == 3 && service.inventoryCycle(warehouse, cycleId).equals(completed),
                "later products do not rewrite the completed historical cycle");

        AppPanel managerApp = new AppPanel(service, manager, () -> { });
        managerApp.navigate("Kiểm kê"); managerApp.setSize(1200, 720); layout(managerApp);
        MonthlyInventoryPanel viewer = all(managerApp, MonthlyInventoryPanel.class).getFirst();
        check(named(viewer, JTable.class, "monthlyInventoryTable").getRowCount() == 3, "manager can view monthly history through the inventory page");
        for (String name : List.of("inventorySaveNext", "inventoryFinish", "inventoryRecount", "inventoryExcelImport"))
            check(!named(viewer, JButton.class, name).isEnabled(), "manager cannot use warehouse write control " + name);
        check(!named(viewer, JTextField.class, "inventoryActual").isEnabled()
                && named(viewer, JButton.class, "inventoryExport").isEnabled(), "manager has read-only actuals with export access");
        named(viewer, JTextField.class, "monthlyInventorySearch").setText("INV_A");
        check(named(viewer, JTable.class, "monthlyInventoryTable").getRowCount() == 1
                && named(viewer, JLabel.class, "inventoryProgress").getText().equals("3 / 3"), "manager filtering preserves global historical progress");
        String csv = MonthlyInventoryPanel.csv(completed);
        check(csv.contains("INV_A") && csv.contains("INV_B") && csv.contains("INV_ZERO"), "CSV includes all cycle lines independently of visible filters");
        render(managerApp, "monthly-inventory-history.png");

        JButton managerStart = named(viewer, JButton.class, "inventoryStart");
        check(managerStart.isEnabled(), "manager can open an extra cycle after the monthly count has closed");
        managerStart.doClick();
        InventoryCycle extra = service.inventoryCycles(manager).getFirst();
        check(!extra.id().equals(cycleId) && !extra.completed() && progress(viewer).equals("0 / 4")
                        && !named(viewer, JTextField.class, "inventoryActual").isEnabled()
                        && !named(viewer, JButton.class, "inventoryFinish").isEnabled(),
                "manager sees the new cycle and the recount controls stay with the warehouse staff");
        managerStart.doClick();
        check(service.inventoryCycles(manager).size() == 2, "the manager button resumes an active cycle without duplicating it");
        panel.refresh();
        check(start.isEnabled() && start.getText().equals("Tiếp tục đếm"), "warehouse staff can reach the scheduled extra count");
        start.doClick();
        check(progress(panel).equals("0 / 4") && actual.isEnabled() && service.inventoryCycle(warehouse, cycleId).equals(completed),
                "warehouse staff can count the extra cycle with closed history preserved");
    }

    private static void csvContract() {
        InventoryCountLine counted = new InventoryCountLine("CSV_A", "=HYPERLINK(\"x\")", "+nhóm", "@đơn vị", 1_000, 2, 1,
                "\tNgười đếm", LocalDateTime.now(), "  =SUM(1;2)\nGhi chú \"hai\"");
        InventoryCountLine uncounted = new InventoryCountLine("CSV_ZERO", "Chưa đếm", "Nhóm", "Cái", 500, 0, null, "", null, "");
        InventoryCycle cycle = new InventoryCycle("CSV", "2026-11", LocalDateTime.now(), null, "Kho", "", List.of(counted, uncounted));
        String csv = MonthlyInventoryPanel.csv(cycle);
        check(csv.startsWith("\uFEFF") && csv.contains("\r\n"), "CSV has UTF-8 BOM text and spreadsheet line endings");
        check(csv.contains("\"'=HYPERLINK(\"\"x\"\")\"") && csv.contains("\"'+nhóm\"") && csv.contains("\"'@đơn vị\""),
                "CSV formula-like product, category and unit text receives an apostrophe prefix");
        check(csv.contains("\"'\tNgười đếm\"") && csv.contains("\"'  =SUM(1;2)\nGhi chú \"\"hai\"\"\""),
                "CSV escapes leading tab, whitespace-prefixed formulas, semicolons, quotes and multiline notes");
        check(csv.contains("500;0;;;;\"\";\"\";\"\""), "CSV leaves uncounted actual, difference and value empty instead of pretending zero was counted");
        check(csv.contains("Ngày kiểm kê;Ghi chú;Thất thoát;Thừa;Tháng báo cáo;Ngày chốt")
                && csv.contains(counted.countedAt().format(Ui.DATE_TIME))
                && csv.contains(";1;0;\"" + YearMonth.now() + "\";\"\""),
                "monthly CSV includes the count date and separates loss from overage");
    }

    private static void density(State initial, Path directory) {
        StateStore memory = new StateStore() {
            private State value = initial.copy();
            @Override public State load() { return value.copy(); }
            @Override public void save(State next) { value = next.copy(); }
            @Override public Path directory() { return directory; }
            @Override public String description() { return "Isolated 500-SKU monthly UI fixture"; }
            @Override public void close() { }
        };
        try (StoreService service = TestAccounts.open(memory)) {
            Session warehouse = service.login("kho", TestAccounts.password());
            AppPanel app = new AppPanel(service, warehouse, () -> { });
            app.navigate("Kiểm kê"); app.setSize(1200, 720); layout(app);
            MonthlyInventoryPanel panel = all(app, MonthlyInventoryPanel.class).getFirst();
            named(panel, JButton.class, "inventoryStart").doClick(); layout(app);
            check(named(panel, JTable.class, "monthlyInventoryTable").getRowCount() == 500
                    && progress(panel).equals("0 / 500"), "full catalogue starts with five hundred explicitly uncounted products");
            check(named(panel, JTextField.class, "inventoryActual").getText().isEmpty(),
                    "dense catalogue does not auto-copy its selected expected stock into actual");
            render(app, "monthly-inventory-500.png");
            JTextField search = named(panel, JTextField.class, "monthlyInventorySearch");
            JTextField actual = named(panel, JTextField.class, "inventoryActual");
            JTable table = named(panel, JTable.class, "monthlyInventoryTable");
            search.setText("sp002"); search.postActionEvent();
            check(table.getRowCount() == 1 && selectedId(table).equals("SP002") && actual.isEnabled(),
                    "typing an exact code and pressing Enter targets its actual field");
            actual.setText("0");
            app.navigate("Kho hàng"); app.navigate("Kiểm kê");
            check(all(app, MonthlyInventoryPanel.class).getFirst() == panel && actual.getText().equals("0") && !search.isEnabled(),
                    "switching pages retains the count currently being entered");
            panel.getActionMap().get("cancelInventoryInput").actionPerformed(new ActionEvent(panel, 0, "escape"));
            check(actual.getText().isBlank() && search.isEnabled() && progress(panel).equals("0 / 500"),
                    "Escape restores the saved value without publishing a count");
            actual.setText("0"); actual.postActionEvent();
            check(progress(panel).equals("1 / 500") && search.isEnabled()
                    && named(panel, JLabel.class, "inventoryMessage").getText().contains("Gõ mã tiếp theo"),
                    "saving an exact code with Enter returns to the lookup for another SKU");

            String cycleId = service.inventoryCycles(warehouse).getFirst().id();
            JLabel message = named(panel, JLabel.class, "inventoryMessage");
            search.setText("sp003 * 12");
            check(table.getRowCount() == 1 && selectedId(table).equals("SP003")
                    && named(panel, JLabel.class, "inventoryDifferencePreview").getText().startsWith("Thực tế 12"),
                    "quick count selects the exact SKU and previews its difference");
            search.postActionEvent();
            check(line(service.inventoryCycle(warehouse, cycleId), "SP003").actual() == 12
                    && progress(panel).equals("2 / 500") && message.getText().contains("Đã lưu SP003")
                    && "SP003".equals(search.getText()) && "SP003".equals(search.getSelectedText()),
                    "Enter saves a quick count and selects the product code for replacement");

            named(panel, JTextField.class, "inventoryNote").setText("Đã đối chiếu kệ");
            actual.postActionEvent();
            search.setText("SP003*0"); search.postActionEvent();
            InventoryCountLine recounted = line(service.inventoryCycle(warehouse, cycleId), "SP003");
            check(recounted.actual() == 0 && recounted.note().equals("Đã đối chiếu kệ") && progress(panel).equals("2 / 500"),
                    "a quick recount replaces the actual quantity and preserves the note");

            search.setText("SP004*1000001"); search.postActionEvent();
            check(!line(service.inventoryCycle(warehouse, cycleId), "SP004").counted() && message.getText().contains("0 đến"),
                    "an out-of-range quick count leaves the product uncounted");
            named(panel, JComboBox.class, "monthlyInventoryStatus").setSelectedItem("Chưa đếm");
            search.setText("SP003*17"); search.postActionEvent();
            check(line(service.inventoryCycle(warehouse, cycleId), "SP003").actual() == 0
                    && message.getText().contains("nằm ngoài bộ lọc"), "quick count respects the visible inventory filter");
            exerciseExcel(service, warehouse, panel, directory, cycleId, table, message);
        } catch (IOException ex) { throw new AssertionError("Cannot open isolated density fixture", ex); }
    }

    private static void exerciseExcel(StoreService service, Session warehouse, MonthlyInventoryPanel panel, Path directory,
                                      String cycleId, JTable table, JLabel message) throws IOException {
        InventoryCycle before = service.inventoryCycle(warehouse, cycleId);
        Path workbook = directory.resolve("excel-counts.xlsx");
        InventoryWorkbook.writeTemplate(workbook, List.of(
                line(before, "SP004"), line(before, "SP005"), line(before, "SP006"), line(before, "SP007")));
        Path sheetPath;
        try (FileSystem excel = FileSystems.newFileSystem(workbook)) {
            sheetPath = excel.getPath("/xl/worksheets/sheet1.xml");
            String filled = Files.readString(sheetPath)
                    .replace("<c r=\"D2\" s=\"3\"/>", "<c r=\"D2\"><v>" + line(before, "SP004").expected() + "</v></c>")
                    .replace("<c r=\"D3\" s=\"3\"/>", "<c r=\"D3\"><v>0</v></c>")
                    .replace("<c r=\"E3\" s=\"3\"/>", "<c r=\"E3\" t=\"inlineStr\"><is><t>Đã kiểm trong kho</t></is></c>")
                    .replace("<c r=\"D4\" s=\"3\"/>", "<c r=\"D4\"><v>25</v></c>");
            Files.writeString(sheetPath, filled);
        }
        List<InventoryWorkbook.Entry> entries = InventoryWorkbook.read(workbook);
        MonthlyInventoryPanel.ImportPreview batch = panel.previewImport(entries);
        check(entries.size() == 3 && batch.matched() == 1 && batch.shortage() == 1 && batch.overage() == 1
                        && service.inventoryCycle(warehouse, cycleId).equals(before),
                "Excel preview ignores blank counts and reports matches and discrepancies before saving");
        try {
            panel.previewImport(List.of(entries.getFirst(), new InventoryWorkbook.Entry(9, "UNKNOWN", 1, "")));
            throw new AssertionError("Unknown SKU was accepted");
        } catch (IllegalArgumentException ex) {
            check(ex.getMessage().contains("Dòng 9") && service.inventoryCycle(warehouse, cycleId).equals(before),
                    "an unknown code reports the Excel row without saving the earlier valid count");
        }
        panel.applyImport(batch);
        InventoryCycle saved = service.inventoryCycle(warehouse, cycleId);
        check(progress(panel).equals("5 / 500") && table.getRowCount() == 499 && message.getText().contains("Đã nhập 3")
                        && line(saved, "SP004").difference() == 0 && line(saved, "SP005").actual() == 0
                        && line(saved, "SP005").note().equals("Đã kiểm trong kho") && !line(saved, "SP007").counted(),
                "Excel persists only filled counts, keeps zero and notes, and hides the matching result");
        Product matched = service.inventory(warehouse).stream().filter(p -> p.id().equals("SP004")).findFirst().orElseThrow();
        Session manager = service.login("admin", TestAccounts.password());
        service.saveProduct(manager, matched.withStock(matched.stock() + 1), false);
        panel.refresh();
        check(table.getValueAt(row(table, "SP004"), 8).equals("Cần đếm lại"),
                "a hidden match returns to the work list when its stock changes");

        try (FileSystem excel = FileSystems.newFileSystem(workbook)) {
            sheetPath = excel.getPath("/xl/worksheets/sheet1.xml");
            Files.writeString(sheetPath, Files.readString(sheetPath).replace("<v>0</v>", "<v>1.5</v>"));
        }
        try {
            InventoryWorkbook.read(workbook);
            throw new AssertionError("Fractional count was accepted");
        } catch (IOException ex) {
            check(ex.getMessage().contains("Dòng 3"), "an invalid quantity identifies the Excel row");
        }
    }

    private static void oldMonthCounts(State initial, Path directory) {
        State old = initial.copy();
        LocalDateTime currentTime = LocalDateTime.now();
        LocalDateTime previousMonth = currentTime.minusMonths(1);
        old.checks.put("PREVIOUS", new StockCheck("PREVIOUS", previousMonth, "INV_A", "Hàng A", 10, 8, "Kho", ""));
        old.checks.put("CURRENT", new StockCheck("CURRENT", currentTime, "INV_B", "Hàng B", 4, 7, "Kho", ""));
        List<InventoryCountLine> lines = old.products.values().stream().map(p -> new InventoryCountLine(p.id(), p.name(), p.category(), p.unit(),
                p.price(), p.stock(), p.stock(), "Kho cũ", previousMonth, "Đã đếm tháng trước")).toList();
        old.inventoryCycles.clear();
        old.inventoryCycles.put("OLD_COUNTED", new InventoryCycle("OLD_COUNTED", java.time.YearMonth.now().minusMonths(1).toString(),
                previousMonth.minusDays(1), null, "Kho cũ", "", lines));
        StateStore memory = new StateStore() {
            @Override public State load() { return old.copy(); }
            @Override public void save(State next) { }
            @Override public Path directory() { return directory; }
            @Override public String description() { return "Isolated old-month UI fixture"; }
            @Override public void close() { }
        };
        try (StoreService service = TestAccounts.open(memory)) {
            Session warehouse = service.login("kho", TestAccounts.password());
            MonthlyInventoryPanel panel = new MonthlyInventoryPanel(service, warehouse);
            check(stale(panel).contains("3") && !named(panel, JButton.class, "inventoryFinish").isEnabled(),
                    "previous-month counted rows require fresh manual recounts before current-month completion");
            check(named(panel, JTextField.class, "inventoryActual").getText().isEmpty(),
                    "old-month count values are not copied into a fresh actual-entry field");
            InventoryPage inventory = new InventoryPage(service, warehouse);
            inventory.setSelectedIndex(1);
            JTable history = named(inventory, JTable.class, "stockCheckHistory");
            JComboBox<?> month = named(inventory, JComboBox.class, "stockCheckMonth");
            check(history.getRowCount() == 1 && history.getValueAt(0, 0).equals("CURRENT")
                    && history.getValueAt(0, 5).equals(0) && history.getValueAt(0, 6).equals(3),
                    "history defaults to this month and shows its overage separately");
            month.setSelectedItem(YearMonth.from(previousMonth));
            check(history.getRowCount() == 1 && history.getValueAt(0, 0).equals("PREVIOUS")
                    && history.getValueAt(0, 1).equals(previousMonth) && history.getValueAt(0, 5).equals(2),
                    "history selects the previous month and displays its date and loss");
            String csv = InventoryHistoryPanel.checksCsv(List.of(old.checks.get("PREVIOUS")));
            check(csv.contains(previousMonth.format(Ui.DATE_TIME)) && csv.contains(";10;8;2;0;-2;")
                    && !csv.contains("CURRENT"), "history CSV contains the chosen records and quantities");
            JButton viewMonthly = all(inventory, JButton.class).stream().filter(button -> button.getText().equals("Xem kiểm kê tháng"))
                    .findFirst().orElseThrow();
            viewMonthly.doClick();
            check(inventory.getSelectedIndex() == 0, "history links directly to the monthly count records");
        } catch (IOException ex) { throw new AssertionError("Cannot open old-month inventory fixture", ex); }
        old.checks.remove("CURRENT");
        try (StoreService service = TestAccounts.open(memory)) {
            Session warehouse = service.login("kho", TestAccounts.password());
            InventoryPage inventory = new InventoryPage(service, warehouse);
            inventory.setSelectedIndex(1);
            JTable history = named(inventory, JTable.class, "stockCheckHistory");
            JComboBox<?> month = named(inventory, JComboBox.class, "stockCheckMonth");
            check(month.getSelectedItem().equals(YearMonth.from(previousMonth)) && history.getRowCount() == 1,
                    "history opens at the latest recorded month when the current month has no records");
        } catch (IOException ex) { throw new AssertionError("Cannot open old-month stock history fixture", ex); }
    }

    private static InventoryCountLine line(InventoryCycle cycle, String id) { return cycle.lines().stream().filter(l -> l.productId().equals(id)).findFirst().orElseThrow(); }
    private static String progress(Component root) { return named(root, JLabel.class, "inventoryProgress").getText(); }
    private static String stale(Component root) { return named(root, JLabel.class, "inventoryStale").getText(); }
    private static int row(JTable table, String id) { for (int row = 0; row < table.getRowCount(); row++) if (table.getValueAt(row, 0).equals(id)) return row; throw new AssertionError("Missing row " + id); }
    private static String selectedId(JTable table) { return table.getSelectedRow() < 0 ? "" : table.getValueAt(table.getSelectedRow(), 0).toString(); }
    private static <T extends Component> T named(Component parent, Class<T> type, String name) { return all(parent, type).stream().filter(c -> name.equals(c.getName())).findFirst().orElseThrow(); }
    private static <T> List<T> all(Component parent, Class<T> type) {
        List<T> found = new ArrayList<>(); if (type.isInstance(parent)) found.add(type.cast(parent));
        if (parent instanceof Container container) for (Component child : container.getComponents()) found.addAll(all(child, type)); return found;
    }
    private static void layout(Container container) { container.doLayout(); for (Component child : container.getComponents()) if (child instanceof Container nested) layout(nested); }
    private static void visible(Component child, Container root, String name) {
        Rectangle rectangle = SwingUtilities.convertRectangle(child, new Rectangle(child.getSize()), root);
        check(rectangle.width > 0 && rectangle.height > 0 && new Rectangle(root.getSize()).contains(rectangle), name + " fits the compact window");
    }
    private static void render(JComponent component, String name) {
        BufferedImage image = new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics(); g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON); component.printAll(g); g.dispose();
        try { Files.createDirectories(Path.of("build", "previews")); ImageIO.write(image, "png", Path.of("build", "previews", name).toFile()); }
        catch (IOException ex) { throw new AssertionError("Cannot write inventory preview", ex); }
    }
    private static void check(boolean condition, String label) { if (!condition) throw new AssertionError(label); checks++; }
}
