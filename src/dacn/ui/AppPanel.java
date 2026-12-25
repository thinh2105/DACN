package dacn.ui;

import dacn.model.Models.*;
import dacn.service.StoreService;
import java.awt.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

public final class AppPanel extends JPanel {
    private final StoreService service;
    private final Session session;
    private final Role role;
    private final JPanel body = Ui.panel(new BorderLayout());
    private final JLabel heading = Ui.label("", 23, Ui.DARK, true);
    private final JLabel subtitle = Ui.label("", 11, Ui.MUTED, false);
    private final Map<String, JButton> menu = new LinkedHashMap<>();
    private SalesPanel salesPanel;
    private InventoryPage inventoryPage;

    public AppPanel(StoreService service, Session session, Runnable onLogout) {
        super(new BorderLayout());
        this.service = service;
        this.session = session;
        Staff user = service.currentUser(session);
        role = user.role();
        JPanel sidebar = new JPanel(new BorderLayout(0, 22));
        sidebar.setBackground(Color.WHITE);
        sidebar.setPreferredSize(new Dimension(225, 0));
        sidebar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 0, 1, Ui.LINE), new EmptyBorder(22, 16, 20, 16)));
        JPanel brand = Ui.panel(new BorderLayout(10, 0));
        JPanel mark = Ui.rounded(new GridBagLayout(), Ui.PALE, 14);
        mark.setPreferredSize(new Dimension(42, 42));
        mark.add(new JLabel(Ui.icon("bag", 26, Ui.GREEN)));
        brand.add(mark, BorderLayout.WEST);
        JPanel brandText = Ui.panel(new BorderLayout(0, 3));
        brandText.add(Ui.label("MiniMart", 21, Ui.GREEN, true), BorderLayout.NORTH);
        brandText.add(Ui.label("Quản lý siêu thị mini", 10, Ui.MUTED, false), BorderLayout.SOUTH);
        brand.add(brandText, BorderLayout.CENTER);
        sidebar.add(brand, BorderLayout.NORTH);
        JPanel navigation = Ui.panel(new GridLayout(0, 1, 0, 5));
        addMenu(navigation, "Tổng quan", null);
        addMenu(navigation, "Bán hàng", Permission.SELL);
        addMenu(navigation, "Ca bán hàng", role.allows(Permission.SELL) ? Permission.SELL : Permission.REPORTS);
        addMenu(navigation, "Sản phẩm", Permission.PRODUCTS);
        addMenu(navigation, "Khuyến mãi", Permission.MANAGE_PRODUCTS);
        addMenu(navigation, "Kho hàng", Permission.INVENTORY);
        addMenu(navigation, "Kiểm kê", Permission.INVENTORY);
        addMenu(navigation, "Nhà cung cấp", Permission.SUPPLIERS);
        addMenu(navigation, "Khách hàng", Permission.CUSTOMERS);
        addMenu(navigation, "Nhân viên", Permission.EMPLOYEES);
        addMenu(navigation, "Hóa đơn", role.allows(Permission.SELL) ? Permission.SELL : Permission.REPORTS);
        addMenu(navigation, "Báo cáo", Permission.REPORTS);
        JPanel navTop = Ui.panel(new BorderLayout());
        navTop.add(navigation, BorderLayout.NORTH);
        sidebar.add(navTop, BorderLayout.CENTER);
        JPanel identity = Ui.rounded(new BorderLayout(0, 10), Ui.BG, 16);
        identity.setBorder(new EmptyBorder(10, 10, 10, 10));
        JPanel profile = Ui.panel(new BorderLayout(9, 0));
        JPanel avatar = Ui.rounded(new GridBagLayout(), Ui.PALE, 12);
        avatar.setPreferredSize(new Dimension(34, 34));
        avatar.add(new JLabel(Ui.icon("users", 20, Ui.GREEN)));
        profile.add(avatar, BorderLayout.WEST);
        JPanel person = Ui.panel(new BorderLayout(0, 3));
        JLabel name = Ui.label(user.name(), 12, Ui.DARK, true);
        name.setToolTipText(user.name());
        person.add(name, BorderLayout.NORTH);
        person.add(Ui.label(role.toString(), 10, Ui.MUTED, false), BorderLayout.SOUTH);
        profile.add(person, BorderLayout.CENTER);
        identity.add(profile, BorderLayout.NORTH);
        JButton logout = Ui.button("Đăng xuất", false, onLogout);
        logout.setIcon(Ui.icon("logout", 15, Ui.MUTED));
        logout.setIconTextGap(8);
        logout.setBorder(new EmptyBorder(7, 10, 7, 10));
        identity.add(logout, BorderLayout.SOUTH);
        sidebar.add(identity, BorderLayout.SOUTH);
        add(sidebar, BorderLayout.WEST);
        JPanel workspace = new JPanel(new BorderLayout());
        workspace.setBackground(Ui.BG);
        JPanel top = new JPanel(new BorderLayout(16, 0));
        top.setBackground(Color.WHITE);
        top.setBorder(new EmptyBorder(14, 24, 13, 24));
        JPanel pageTitle = Ui.panel(new BorderLayout(0, 4));
        pageTitle.add(heading, BorderLayout.NORTH);
        pageTitle.add(subtitle, BorderLayout.SOUTH);
        top.add(pageTitle, BorderLayout.CENTER);
        JLabel date = Ui.badge(LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy", java.util.Locale.forLanguageTag("vi-VN"))),
                Ui.MUTED, Ui.BG);
        date.setIcon(Ui.icon("calendar", 15, Ui.MUTED));
        date.setIconTextGap(8);
        date.setToolTipText(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, dd/MM/yyyy", java.util.Locale.forLanguageTag("vi-VN"))));
        JPanel dateArea = Ui.panel(new GridBagLayout());
        dateArea.add(date);
        top.add(dateArea, BorderLayout.EAST);
        workspace.add(top, BorderLayout.NORTH);
        body.setBorder(new EmptyBorder(20, 24, 18, 24));
        workspace.add(body, BorderLayout.CENTER);
        JLabel footer = Ui.label("MiniMart  •  " + role + "     /     " + service.storageDescription(), 10, Ui.MUTED, false);
        footer.setBorder(new EmptyBorder(0, 25, 10, 20));
        workspace.add(footer, BorderLayout.SOUTH);
        add(workspace, BorderLayout.CENTER);
        navigate("Tổng quan");
    }

    private void addMenu(JPanel parent, String name, Permission permission) {
        if (permission != null && !role.allows(permission)) return;
        JButton button = Ui.button(name, false, () -> navigate(name));
        button.setHorizontalAlignment(SwingConstants.LEFT);
        button.setIcon(Ui.icon(menuIcon(name), 19, Ui.MUTED));
        button.setIconTextGap(12);
        button.setBorder(new EmptyBorder(8, 13, 8, 13));
        button.setPreferredSize(new Dimension(192, 38));
        button.setToolTipText(pageDescription(name));
        menu.put(name, button);
        parent.add(button);
    }

    public void navigate(String page) {
        if (!menu.containsKey(page)) throw new IllegalArgumentException("Bạn không có quyền mở màn hình này.");
        service.currentUser(session);
        JComponent view = switch (page) {
            case "Bán hàng" -> salesView();
            case "Ca bán hàng" -> new ShiftPanel(service, session);
            case "Sản phẩm" -> new ProductPanel(service, session);
            case "Khuyến mãi" -> new PromotionsPanel(service, session);
            case "Kho hàng" -> new StockPanel(service, session, () -> navigate("Kiểm kê"));
            case "Kiểm kê" -> inventoryView();
            case "Nhà cung cấp" -> ContactsPanel.suppliers(service, session);
            case "Khách hàng" -> ContactsPanel.customers(service, session);
            case "Nhân viên" -> ContactsPanel.employees(service, session);
            case "Hóa đơn" -> new ReportsPanel(service, session, false);
            case "Báo cáo" -> new ReportsPanel(service, session, true);
            default -> dashboard();
        };
        menu.forEach((name, button) -> {
            boolean selected = name.equals(page);
            button.setBackground(selected ? Ui.PALE : Color.WHITE);
            button.setForeground(selected ? Ui.GREEN : Ui.MUTED);
            button.setFont(new Font("Segoe UI", selected ? Font.BOLD : Font.PLAIN, 13));
            button.setIcon(Ui.icon(menuIcon(name), 19, selected ? Ui.GREEN : Ui.MUTED));
        });
        heading.setText(page);
        subtitle.setText(pageDescription(page));
        body.removeAll();
        body.add(view, BorderLayout.CENTER);
        body.revalidate();
        body.repaint();
    }

    private SalesPanel salesView() {
        if (salesPanel == null) salesPanel = new SalesPanel(service, session);
        else salesPanel.refreshData();
        return salesPanel;
    }

    private InventoryPage inventoryView() {
        if (inventoryPage == null) inventoryPage = new InventoryPage(service, session);
        else inventoryPage.refresh();
        return inventoryPage;
    }

    private static String menuIcon(String page) {
        return switch (page) {
            case "Bán hàng" -> "cart";
            case "Ca bán hàng" -> "receipt";
            case "Sản phẩm" -> "box";
            case "Khuyến mãi" -> "spark";
            case "Kho hàng" -> "stock";
            case "Kiểm kê" -> "receipt";
            case "Nhà cung cấp" -> "truck";
            case "Khách hàng" -> "users";
            case "Nhân viên" -> "team";
            case "Hóa đơn" -> "receipt";
            case "Báo cáo" -> "chart";
            default -> "overview";
        };
    }

    private static String pageDescription(String page) {
        return switch (page) {
            case "Bán hàng" -> "Tìm sản phẩm, tạo hóa đơn và thanh toán nhanh chóng.";
            case "Ca bán hàng" -> "Đối chiếu tiền tại quầy, hàng nhân viên đã bán và tồn kho cuối ca.";
            case "Sản phẩm" -> "Theo dõi danh mục, giá bán và số lượng tồn kho.";
            case "Khuyến mãi" -> "Thiết lập mua tặng, giảm tiền hoặc giảm phần trăm theo nhóm sản phẩm.";
            case "Kho hàng" -> "Theo dõi hàng tồn và lập phiếu nhập.";
            case "Kiểm kê" -> "Đếm hàng, đối chiếu với tồn hệ thống và tra cứu kết quả.";
            case "Nhà cung cấp" -> "Thông tin đối tác cung ứng của cửa hàng.";
            case "Khách hàng" -> "Quản lý thành viên và thông tin liên hệ.";
            case "Nhân viên" -> "Theo dõi nhân sự, tài khoản và quyền truy cập.";
            case "Hóa đơn" -> "Tra cứu giao dịch và xem chi tiết hóa đơn.";
            case "Báo cáo" -> "Theo dõi doanh thu và hiệu quả bán hàng theo thời gian.";
            default -> "Hoạt động hôm nay và những việc cần ưu tiên.";
        };
    }

    private JPanel dashboard() {
        JPanel panel = Ui.panel(new BorderLayout(0, 20));
        JPanel top = Ui.panel(new BorderLayout(0, 16));
        JPanel welcome = new JPanel(new BorderLayout(18, 0)) {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D canvas = (Graphics2D) graphics.create();
                canvas.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                canvas.setPaint(new GradientPaint(0, 0, Ui.GREEN, getWidth(), getHeight(), new Color(38, 137, 116)));
                canvas.fillRoundRect(0, 0, getWidth(), getHeight(), 24, 24);
                canvas.setClip(new java.awt.geom.RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 24, 24));
                canvas.setColor(new Color(255, 255, 255, 16));
                canvas.fillOval(getWidth() - 210, -82, 240, 240);
                canvas.fillOval(getWidth() - 100, 12, 175, 175);
                canvas.setColor(new Color(255, 255, 255, 25));
                canvas.setStroke(new BasicStroke(1.5f));
                canvas.drawOval(getWidth() - 168, -40, 180, 180);
                canvas.dispose();
            }
        };
        welcome.setOpaque(false);
        welcome.setBorder(new EmptyBorder(18, 22, 18, 22));
        JPanel greeting = Ui.panel(new BorderLayout(0, 8));
        greeting.add(Ui.label("Sẵn sàng cho một ngày hiệu quả.", 22, Color.WHITE, true), BorderLayout.NORTH);
        String welcomeDetail = role.allows(Permission.INVENTORY) && service.monthlyInventoryDue(session)
                ? "Đến kỳ kiểm kê tháng " + java.time.YearMonth.now() + " · Mở mục Kiểm kê để bắt đầu."
                : "Mọi hoạt động của siêu thị, trong một không gian làm việc.";
        greeting.add(Ui.label(welcomeDetail, 12,
                new Color(222, 246, 235), false), BorderLayout.SOUTH);
        welcome.add(greeting, BorderLayout.CENTER);
        JLabel welcomeIcon = new JLabel(Ui.icon("bag", 45, new Color(227, 250, 239)));
        welcomeIcon.setBorder(new EmptyBorder(0, 8, 0, 14));
        welcome.add(welcomeIcon, BorderLayout.EAST);
        top.add(welcome, BorderLayout.NORTH);
        JPanel metrics = Ui.panel(new GridLayout(1, 4, 12, 0));
        boolean reports = role.allows(Permission.REPORTS);
        boolean selling = role.allows(Permission.SELL);
        List<Invoice> today = reports || selling ? service.invoices(session, LocalDate.now(), LocalDate.now()) : List.of();
        if (reports || selling) {
            metrics.add(Ui.metric("DOANH THU HÔM NAY", Ui.money(today.stream().mapToLong(Invoice::total).sum()),
                    selling ? "Các hóa đơn của bạn" : "Hóa đơn đã thanh toán"));
            metrics.add(Ui.metric("HÓA ĐƠN HÔM NAY", Ui.number(today.size()), "Cập nhật theo giao dịch"));
        }
        List<Product> products = role.allows(Permission.PRODUCTS) ? service.products(session) : List.of();
        if (role.allows(Permission.PRODUCTS)) {
            metrics.add(Ui.metric("SẢN PHẨM ĐANG BÁN", Ui.number(products.stream().filter(Product::active).count()), "Trong danh mục hiện tại"));
            if (role.allows(Permission.INVENTORY)) {
                metrics.add(Ui.metric("CẦN BỔ SUNG HÀNG", Ui.number(products.stream().filter(p -> p.active() && p.stock() <= 10).count()), "Số lượng tồn từ 10 trở xuống"));
            } else {
                metrics.add(Ui.metric("KHÁCH HÀNG", Ui.number(service.customers(session).size()), "Thành viên đã đăng ký"));
            }
        }
        if (role == Role.WAREHOUSE) {
            metrics.add(Ui.metric("ĐƠN VỊ TỒN KHO", Ui.number(products.stream().mapToLong(Product::stock).sum()), "Tổng số lượng đang ghi nhận"));
            metrics.add(Ui.metric("PHIẾU NHẬP", Ui.number(service.receipts(session).size()), "Lịch sử đã xác nhận"));
        }
        if (role == Role.ACCOUNTANT) {
            List<Invoice> month = service.invoices(session, LocalDate.now().withDayOfMonth(1), LocalDate.now());
            metrics.add(Ui.metric("DOANH THU THÁNG", Ui.money(month.stream().mapToLong(Invoice::total).sum()), "Từ đầu tháng đến hôm nay"));
            metrics.add(Ui.metric("HÓA ĐƠN THÁNG", Ui.number(month.size()), "Trong kỳ báo cáo hiện tại"));
        }
        top.add(metrics, BorderLayout.CENTER);
        panel.add(top, BorderLayout.NORTH);
        JPanel lower = Ui.white(new BorderLayout(0, 14));
        if (reports || selling) {
            JPanel sectionTitle = Ui.panel(new BorderLayout(12, 0));
            sectionTitle.add(Ui.label("Hoạt động bán hàng gần đây", 16, Ui.DARK, true), BorderLayout.CENTER);
            sectionTitle.add(Ui.badge("30 ngày gần nhất", Ui.GREEN, Ui.PALE), BorderLayout.EAST);
            lower.add(sectionTitle, BorderLayout.NORTH);
            List<Invoice> recent = service.invoices(session, LocalDate.now().minusDays(30), LocalDate.now());
            Ui.Grid<Invoice> grid = new Ui.Grid<>(new String[]{"Mã hóa đơn", "Thời gian", "Khách hàng", "Tổng tiền", "Trạng thái"},
                    i -> new Object[]{i.id(), i.createdAt(), i.customerName(), new Ui.Money(i.total()), "Đã thanh toán"});
            grid.setRows(recent.stream().limit(8).toList());
            grid.onDoubleClick(() -> InvoiceDialog.show(this, grid.selected()));
            lower.add(grid, BorderLayout.CENTER);
            JPanel actions = Ui.flow(Ui.button("Xem tất cả hóa đơn", false, () -> navigate("Hóa đơn")),
                    Ui.button(reports ? "Xem báo cáo doanh thu" : "Bắt đầu bán hàng", true,
                            () -> navigate(reports ? "Báo cáo" : "Bán hàng")));
            if (role == Role.MANAGER) {
                actions.add(Ui.button("Thiết lập VietQR", false, () -> {
                    if (service.currentUser(session).role() != Role.MANAGER)
                        throw new IllegalArgumentException("Cần tài khoản quản lý để thiết lập VietQR.");
                    TransferDialog.configure(this);
                }));
            }
            lower.add(actions, BorderLayout.SOUTH);
        } else {
            JPanel sectionTitle = Ui.panel(new BorderLayout(12, 0));
            sectionTitle.add(Ui.label("Ưu tiên nhập thêm", 16, Ui.DARK, true), BorderLayout.CENTER);
            sectionTitle.add(Ui.badge("Tồn kho từ 10 trở xuống", new Color(147, 87, 37), Ui.PEACH), BorderLayout.EAST);
            lower.add(sectionTitle, BorderLayout.NORTH);
            Ui.Grid<Product> grid = new Ui.Grid<>(new String[]{"Mã", "Sản phẩm", "Nhóm hàng", "Tồn kho", "Đơn vị"},
                    p -> new Object[]{p.id(), p.name(), p.category(), p.stock(), p.unit()});
            grid.setRows(products.stream().filter(p -> p.active() && p.stock() <= 10).toList());
            lower.add(grid, BorderLayout.CENTER);
            lower.add(Ui.flow(Ui.button("Mở quản lý kho", true, () -> navigate("Kho hàng"))), BorderLayout.SOUTH);
        }
        panel.add(lower, BorderLayout.CENTER);
        return panel;
    }
}
