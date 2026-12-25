package dacn.ui;

import dacn.model.Models.*;
import dacn.service.StoreService;
import java.awt.BorderLayout;
import java.awt.Component;
import java.util.Arrays;
import javax.swing.*;
import javax.swing.table.TableCellRenderer;

final class ContactsPanel {
    private ContactsPanel() { }

    static JPanel customers(StoreService service, Session session) {
        JPanel panel = Ui.panel(new BorderLayout(0, 16));
        JTextField search = Ui.searchField(28, "Tìm mã, tên hoặc số điện thoại…");
        search.setToolTipText("Mã, tên hoặc số điện thoại khách hàng");
        Ui.Grid<Customer> grid = new Ui.Grid<>(new String[]{"Mã KH", "Họ tên", "Số điện thoại", "Địa chỉ", "Điểm thưởng"},
                c -> new Object[]{c.id(), c.name(), c.phone(), c.address(), c.points()});
        TableCellRenderer numberRenderer = grid.table.getDefaultRenderer(Number.class);
        grid.table.getColumnModel().getColumn(4).setCellRenderer((table, value, selected, focus, row, column) -> {
            Component cell = numberRenderer.getTableCellRendererComponent(table, value, selected, focus, row, column);
            if (cell instanceof JLabel label && value instanceof Number number) label.setText(Ui.number(number.longValue()));
            return cell;
        });
        grid.table.getColumnModel().getColumn(1).setPreferredWidth(200);
        grid.table.getColumnModel().getColumn(4).setPreferredWidth(110);
        Runnable refresh = () -> grid.setRows(service.customers(session).stream()
                .filter(c -> Ui.matches(search.getText(), c.id(), c.name(), c.phone())).toList());
        JPanel toolbar = Ui.panel(new BorderLayout());
        toolbar.add(Ui.flow(search, Ui.button("Tra cứu", false, refresh)), BorderLayout.WEST);
        if (service.currentUser(session).role().allows(Permission.REGISTER_CUSTOMER)) {
            toolbar.add(Ui.button("+ Đăng ký thành viên", true, () -> {
                JTextField name = Ui.field("", 25);
                JTextField phone = Ui.field("", 25);
                JTextField address = Ui.field("", 25);
                Ui.Form form = new Ui.Form();
                form.addRow("Họ tên *", name);
                form.addRow("Số điện thoại (không trùng) *", phone);
                form.addRow("Địa chỉ", address);
                if (Ui.edit(panel, "Đăng ký thành viên", form,
                        () -> service.registerCustomer(session, name.getText(), phone.getText(), address.getText()))) refresh.run();
            }), BorderLayout.EAST);
        }
        panel.add(toolbar, BorderLayout.NORTH);
        panel.add(grid, BorderLayout.CENTER);
        panel.add(Ui.label("Tích 1 điểm mỗi " + Ui.number(Loyalty.EARN_EVERY) + "đ thực trả · Đổi 1 điểm giảm "
                + Ui.number(Loyalty.POINT_VALUE) + "đ · Điểm mới dùng ở hóa đơn sau.", 11, Ui.MUTED, false), BorderLayout.SOUTH);
        Ui.onChange(search, refresh);
        refresh.run();
        return panel;
    }

    static JPanel suppliers(StoreService service, Session session) {
        JPanel panel = Ui.panel(new BorderLayout(0, 16));
        JTextField search = Ui.searchField(25, "Tìm nhà cung cấp…");
        search.setToolTipText("Tìm theo mã, tên, số điện thoại hoặc địa chỉ nhà cung cấp");
        Ui.Grid<Supplier> grid = new Ui.Grid<>(new String[]{"Mã NCC", "Nhà cung cấp", "Điện thoại", "Địa chỉ"},
                s -> new Object[]{s.id(), s.name(), s.phone(), s.address()});
        grid.table.getColumnModel().getColumn(1).setPreferredWidth(340);
        Runnable refresh = () -> grid.setRows(service.suppliers(session).stream()
                .filter(s -> Ui.matches(search.getText(), s.id(), s.name(), s.phone(), s.address())).toList());
        JPanel toolbar = Ui.panel(new BorderLayout());
        toolbar.add(Ui.flow(search, Ui.button("Làm mới", false, refresh)), BorderLayout.WEST);
        toolbar.add(Ui.button("+ Thêm nhà cung cấp", true, () -> {
            if (supplierForm(panel, service, session, null)) refresh.run();
        }), BorderLayout.EAST);
        Runnable edit = () -> { if (supplierForm(panel, service, session, grid.selected())) refresh.run(); };
        panel.add(toolbar, BorderLayout.NORTH);
        panel.add(grid, BorderLayout.CENTER);
        panel.add(Ui.flow(Ui.button("Sửa nhà cung cấp", false, edit),
                Ui.button("Bổ sung nhà cung cấp mẫu", false, () -> {
                    int added = service.addSampleSuppliers(session);
                    if (search.getText().isEmpty()) refresh.run(); else search.setText("");
                    Ui.info(panel, added > 0 ? "Đã thêm " + Ui.number(added) + " nhà cung cấp mẫu."
                            : "Danh sách đã có đủ nhà cung cấp mẫu.");
                })), BorderLayout.SOUTH);
        grid.onDoubleClick(edit);
        Ui.onChange(search, refresh);
        refresh.run();
        return panel;
    }

    private static boolean supplierForm(JPanel owner, StoreService service, Session session, Supplier supplier) {
        boolean creating = supplier == null;
        JTextField id = Ui.field(creating ? "" : supplier.id(), 25);
        id.setEditable(creating);
        JTextField name = Ui.field(creating ? "" : supplier.name(), 25);
        JTextField phone = Ui.field(creating ? "" : supplier.phone(), 25);
        JTextField address = Ui.field(creating ? "" : supplier.address(), 25);
        Ui.Form form = new Ui.Form();
        form.addRow("Mã nhà cung cấp *", id);
        form.addRow("Tên nhà cung cấp *", name);
        form.addRow("Số điện thoại *", phone);
        form.addRow("Địa chỉ *", address);
        return Ui.edit(owner, creating ? "Thêm nhà cung cấp" : "Sửa nhà cung cấp", form,
                () -> service.saveSupplier(session, new Supplier(id.getText(), name.getText(), phone.getText(), address.getText()), creating));
    }

    static JPanel employees(StoreService service, Session session) {
        JPanel panel = Ui.panel(new BorderLayout(0, 16));
        JTextField search = Ui.searchField(25, "Tìm nhân viên…");
        search.setToolTipText("Tìm theo mã, họ tên hoặc tài khoản");
        Ui.Grid<Staff> grid = new Ui.Grid<>(new String[]{"Mã NV", "Họ tên", "Tài khoản", "Vai trò", "Trạng thái"},
                u -> new Object[]{u.id(), u.name(), u.username(), u.role(), u.active() ? "Hoạt động" : "Đã khóa"});
        Runnable refresh = () -> grid.setRows(service.employees(session).stream()
                .filter(u -> Ui.matches(search.getText(), u.id(), u.name(), u.username())).toList());
        JPanel toolbar = Ui.panel(new BorderLayout());
        toolbar.add(Ui.flow(search, Ui.button("Làm mới", false, refresh)), BorderLayout.WEST);
        toolbar.add(Ui.button("+ Thêm nhân viên", true, () -> {
            if (employeeForm(panel, service, session, null)) refresh.run();
        }), BorderLayout.EAST);
        Runnable edit = () -> { if (employeeForm(panel, service, session, grid.selected())) refresh.run(); };
        panel.add(toolbar, BorderLayout.NORTH);
        panel.add(grid, BorderLayout.CENTER);
        panel.add(Ui.flow(Ui.button("Sửa nhân viên", false, edit), Ui.button("Khóa / mở tài khoản", false, () -> {
            Staff user = grid.selected();
            if (Ui.confirm(panel, (user.active() ? "Khóa" : "Mở khóa") + " tài khoản " + user.username() + "?")) {
                service.saveEmployee(session, user.id(), user.name(), user.username(), new char[0], user.role(), !user.active());
                refresh.run();
            }
        })), BorderLayout.SOUTH);
        grid.onDoubleClick(edit);
        Ui.onChange(search, refresh);
        refresh.run();
        return panel;
    }

    private static boolean employeeForm(JPanel owner, StoreService service, Session session, Staff employee) {
        boolean creating = employee == null;
        JTextField name = Ui.field(creating ? "" : employee.name(), 24);
        JTextField username = Ui.field(creating ? "" : employee.username(), 24);
        JPasswordField password = Ui.password();
        JComboBox<Role> role = new JComboBox<>(Role.values());
        role.setSelectedItem(creating ? Role.CASHIER : employee.role());
        JCheckBox active = new JCheckBox("Tài khoản đang hoạt động", creating || employee.active());
        active.setOpaque(false);
        Ui.Form form = new Ui.Form();
        form.addRow("Họ tên *", name);
        form.addRow("Tên đăng nhập *", username);
        form.addRow(creating ? "Mật khẩu (tối thiểu 6 ký tự) *" : "Mật khẩu mới (để trống nếu giữ nguyên)", password);
        form.addRow("Vai trò *", role);
        form.addRow("Trạng thái", active);
        try {
            return Ui.edit(owner, creating ? "Thêm nhân viên" : "Sửa nhân viên", form, () -> {
                char[] secret = password.getPassword();
                try {
                    service.saveEmployee(session, creating ? null : employee.id(), name.getText(),
                            username.getText(), secret, (Role) role.getSelectedItem(), active.isSelected());
                } finally { Arrays.fill(secret, '\0'); }
            });
        } finally { password.setText(""); }
    }
}
