package dacn.ui;

import dacn.model.Models.Session;
import dacn.service.StoreService;
import javax.swing.JTabbedPane;

final class InventoryPage extends JTabbedPane {
    private final MonthlyInventoryPanel counting;
    private final InventoryHistoryPanel history;

    InventoryPage(StoreService service, Session session) {
        setName("inventoryPage");
        counting = new MonthlyInventoryPanel(service, session);
        history = new InventoryHistoryPanel(service, session, () -> setSelectedComponent(counting));
        addTab("Đếm hàng", counting);
        addTab("Lịch sử kiểm kê", history);
        addChangeListener(event -> refresh());
    }

    void refresh() {
        if (getSelectedComponent() == counting) counting.refresh();
        else if (getSelectedComponent() == history) history.refresh();
    }
}
