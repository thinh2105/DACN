package dacn.data;

import dacn.data.DataStore.State;
import dacn.model.Models.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;

/** Ánh xạ thực thể sang bảng quan hệ và lưu các thay đổi trong một transaction. */
public final class MySqlDataStore implements StateStore {
    private static final int SCHEMA_VERSION = 6;
    private final DatabaseConfig config;
    private final Path directory;
    private final Connection connection;
    private final String lockName;
    private State persisted;
    private long revision;

    public MySqlDataStore(DatabaseConfig config, Path directory) throws IOException {
        this.config = config;
        this.directory = directory.toAbsolutePath().normalize();
        connection = config.connect();
        lockName = "dacn:" + config.database();
        try {
            try (PreparedStatement statement = connection.prepareStatement("SELECT GET_LOCK(?, 0)")) {
                statement.setString(1, lockName);
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next() || result.getInt(1) != 1) {
                        throw new IOException("Database đang được mở bởi một phiên MiniMart khác. Hãy đóng phiên đó trước.");
                    }
                }
            }
            installSchema();
        } catch (SQLException | IOException ex) {
            try { connection.close(); } catch (SQLException suppressed) { ex.addSuppressed(suppressed); }
            throw new IOException("Không khởi tạo được MySQL: " + ex.getMessage(), ex);
        }
    }

    private void installSchema() throws IOException, SQLException {
        Integer version = schemaVersion();
        // Refuse newer/unknown versions before any CREATE, ALTER or metadata write.
        if (version != null && (version < 1 || version > SCHEMA_VERSION)) {
            throw new IOException("Phiên bản schema MySQL " + version + " không được hỗ trợ (ứng dụng hỗ trợ đến "
                    + SCHEMA_VERSION + "). Không thay đổi cấu trúc dữ liệu.");
        }
        try (InputStream resource = MySqlDataStore.class.getResourceAsStream("schema.sql")) {
            if (resource == null) throw new IOException("Thiếu tài nguyên dacn/data/schema.sql. Biên dịch lại dự án.");
            String script = new String(resource.readAllBytes(), StandardCharsets.UTF_8)
                    .replaceAll("(?m)^\\s*--.*$", "");
            try (Statement statement = connection.createStatement()) {
                for (String sql : script.split(";")) if (!sql.isBlank()) statement.executeUpdate(sql.strip());
            }
        }
        if (version != null && version == 1) {
            migrateLoyaltyPoints();
            version = 2;
        }
        if (version != null && version == 2) {
            migratePromotions();
            version = 3;
        }
        if (version != null && version == 3) {
            migrateInventoryCycles();
            version = 4;
        }
        if (version != null && version == 4) {
            migrateSalesShifts();
            version = 5;
        }
        if (version != null && version == 5) migrateInventoryCyclePeriod();
    }

    private Integer schemaVersion() throws SQLException, IOException {
        try (ResultSet tables = connection.getMetaData().getTables(connection.getCatalog(), null,
                "app_metadata", new String[]{"TABLE"})) {
            boolean found = false;
            while (tables.next()) if (tables.getString("TABLE_NAME").equalsIgnoreCase("app_metadata")) found = true;
            if (!found) return null;
        }
        try (Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("SELECT schema_version FROM app_metadata WHERE id=1")) {
            if (!result.next()) throw new IOException("Thiếu dòng phiên bản app_metadata. Dừng để tránh khởi tạo lại dữ liệu hiện có.");
            return result.getInt(1);
        }
    }

    private void migrateLoyaltyPoints() throws SQLException {
        addColumns("khach_hang", new String[]{"diem_thuong"});
        addColumns("hoa_don", new String[]{"giam_gia", "diem_da_dung", "diem_tich_luy", "diem_sau_giao_dich"});
        addCheck("khach_hang", "ck_kh_diem", "diem_thuong >= 0");
        addCheck("hoa_don", "ck_hd_uu_dai", "giam_gia >= 0 AND diem_da_dung >= 0 AND diem_tich_luy >= 0 AND diem_sau_giao_dich >= 0");
        // MySQL commits ALTER TABLE statements separately. Keep version 1 until all
        // additive changes succeed so an interrupted migration can resume safely.
        execute("UPDATE app_metadata SET schema_version=2 WHERE id=1 AND schema_version=1");
    }

    private void migratePromotions() throws SQLException {
        for (String table : List.of("chi_tiet_hoa_don", "chi_tiet_hoa_don_tam")) {
            Map<String, String> definitions = new LinkedHashMap<>();
            definitions.put("so_luong_tang", "INT NOT NULL DEFAULT 0");
            definitions.put("giam_khuyen_mai", "BIGINT NOT NULL DEFAULT 0");
            definitions.put("ten_khuyen_mai", "VARCHAR(200) NOT NULL DEFAULT ''");
            addColumns(table, definitions);
            addCheck(table, table.equals("chi_tiet_hoa_don") ? "ck_cthd_km" : "ck_cthdt_km",
                    "so_luong_tang BETWEEN 0 AND 1000000 AND giam_khuyen_mai BETWEEN 0 AND (don_gia * (so_luong + so_luong_tang))");
        }
        addColumns("hoa_don", new String[]{"giam_khuyen_mai"});
        addCheck("hoa_don", "ck_hd_km", "giam_khuyen_mai >= 0");
        execute("UPDATE app_metadata SET schema_version=3 WHERE id=1 AND schema_version=2");
    }

    private void addColumns(String table, String[] names) throws SQLException {
        Map<String, String> definitions = new LinkedHashMap<>();
        for (String name : names) definitions.put(name, "BIGINT NOT NULL DEFAULT 0");
        addColumns(table, definitions);
    }

    private void migrateInventoryCycles() throws SQLException {
        // Both new tables have already been created by the idempotent schema script.
        // Only advance the version after the complete script and prior migrations succeed.
        execute("UPDATE app_metadata SET schema_version=4 WHERE id=1 AND schema_version=3");
    }

    private void migrateSalesShifts() throws SQLException {
        // All three additive tables are installed before advancing the version.
        execute("UPDATE app_metadata SET schema_version=5 WHERE id=1 AND schema_version=4");
    }

    private void migrateInventoryCyclePeriod() throws SQLException {
        boolean hasUniquePeriod;
        try (PreparedStatement statement = connection.prepareStatement("SELECT 1 FROM information_schema.STATISTICS "
                + "WHERE TABLE_SCHEMA=? AND TABLE_NAME='dot_kiem_ke' AND INDEX_NAME='uq_dkk_ky'")) {
            statement.setString(1, connection.getCatalog());
            try (ResultSet result = statement.executeQuery()) { hasUniquePeriod = result.next(); }
        }
        if (hasUniquePeriod) execute("ALTER TABLE dot_kiem_ke DROP INDEX uq_dkk_ky");
        execute("UPDATE app_metadata SET schema_version=6 WHERE id=1 AND schema_version=5");
    }

    private void addColumns(String table, Map<String, String> definitions) throws SQLException {
        Set<String> existing = new HashSet<>();
        try (ResultSet columns = connection.getMetaData().getColumns(connection.getCatalog(), null, table, null)) {
            while (columns.next()) if (columns.getString("TABLE_NAME").equalsIgnoreCase(table)) {
                existing.add(columns.getString("COLUMN_NAME").toLowerCase(Locale.ROOT));
            }
        }
        List<String> additions = new ArrayList<>();
        for (var column : definitions.entrySet()) if (!existing.contains(column.getKey())) {
            additions.add("ADD COLUMN `" + column.getKey() + "` " + column.getValue());
        }
        if (!additions.isEmpty()) execute("ALTER TABLE `" + table + "` " + String.join(", ", additions));
    }

    private void addCheck(String table, String name, String condition) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT 1 FROM information_schema.TABLE_CONSTRAINTS "
                + "WHERE CONSTRAINT_SCHEMA=? AND TABLE_NAME=? AND CONSTRAINT_NAME=? AND CONSTRAINT_TYPE='CHECK'")) {
            bind(statement, connection.getCatalog(), table, name);
            try (ResultSet result = statement.executeQuery()) { if (result.next()) return; }
        }
        execute("ALTER TABLE `" + table + "` ADD CONSTRAINT `" + name + "` CHECK (" + condition + ")");
    }

    @Override public Path directory() { return directory; }
    @Override public String description() { return config.label(); }

    @Override public State load() throws IOException {
        try {
            connection.setAutoCommit(false);
            State state = new State();
            boolean initialized;
            try (Statement statement = connection.createStatement();
                    ResultSet result = statement.executeQuery("SELECT * FROM app_metadata WHERE id=1")) {
                if (!result.next() || result.getInt("schema_version") != SCHEMA_VERSION) {
                    throw new IOException("Phiên bản schema MySQL không được hỗ trợ.");
                }
                revision = result.getLong("revision");
                state.sequence = result.getLong("sequence_value");
                initialized = result.getBoolean("initialized");
            }
            if (!initialized) {
                for (String table : List.of("san_pham", "khach_hang", "nha_cung_cap", "nhan_vien",
                        "hoa_don", "hoa_don_tam", "phieu_nhap", "kiem_ke", "khuyen_mai", "dot_kiem_ke", "ca_ban_hang")) {
                    try (Statement statement = connection.createStatement();
                            ResultSet result = statement.executeQuery("SELECT 1 FROM " + table + " LIMIT 1")) {
                        if (result.next()) throw new IOException("Database chưa đánh dấu khởi tạo nhưng đã có dữ liệu trong "
                                + table + ". Dừng để tránh ghi đè; hãy dùng database trống hoặc kiểm tra app_metadata.");
                    }
                }
                connection.commit();
                return null;
            }
            read("san_pham", r -> {
                Product p = new Product(r.getString("ma_san_pham"), r.getString("ten_san_pham"),
                        r.getString("nhom_hang"), r.getString("don_vi"), r.getLong("gia_ban"),
                        r.getInt("so_luong"), r.getBoolean("dang_ban"));
                state.products.put(p.id(), p);
            });
            read("khuyen_mai", r -> {
                Promotion promotion = new Promotion(r.getString("ma_khuyen_mai"), r.getString("ten_khuyen_mai"),
                        r.getString("ma_san_pham"), PromotionType.valueOf(r.getString("loai_khuyen_mai")),
                        r.getInt("so_luong_mua"), r.getInt("so_luong_tang"), r.getLong("gia_tri"),
                        r.getDate("ngay_bat_dau").toLocalDate(), r.getDate("ngay_ket_thuc").toLocalDate(), r.getBoolean("hoat_dong"));
                state.promotions.put(promotion.id(), promotion);
            });
            read("khach_hang", r -> {
                Customer c = new Customer(r.getString("ma_khach_hang"), r.getString("ho_ten"),
                        r.getString("dien_thoai"), r.getString("dia_chi"), r.getLong("diem_thuong"));
                state.customers.put(c.id(), c);
            });
            read("nha_cung_cap", r -> {
                Supplier s = new Supplier(r.getString("ma_nha_cung_cap"), r.getString("ten_nha_cung_cap"),
                        r.getString("dien_thoai"), r.getString("dia_chi"));
                state.suppliers.put(s.id(), s);
            });
            read("nhan_vien", r -> {
                User u = new User(r.getString("ma_nhan_vien"), r.getString("ho_ten"), r.getString("ten_dang_nhap"),
                        r.getString("password_salt"), r.getString("password_hash"),
                        Role.valueOf(r.getString("vai_tro")), r.getBoolean("hoat_dong"));
                state.users.put(u.id(), u);
            });
            Map<String, List<SaleLine>> invoiceLines = saleLines("chi_tiet_hoa_don", "ma_hoa_don");
            read("hoa_don", r -> {
                String id = r.getString("ma_hoa_don");
                Invoice i = new Invoice(id, r.getTimestamp("thoi_gian").toLocalDateTime(),
                        r.getString("ma_nhan_vien"), r.getString("ten_nhan_vien"),
                        empty(r.getString("ma_khach_hang")), r.getString("ten_khach_hang"),
                        invoiceLines.getOrDefault(id, List.of()), PaymentMethod.valueOf(r.getString("phuong_thuc")),
                        r.getLong("tien_khach_dua"), r.getLong("giam_gia"), r.getLong("diem_da_dung"),
                        r.getLong("diem_tich_luy"), r.getLong("diem_sau_giao_dich"));
                long calculatedTotal = Math.subtractExact(Math.subtractExact(i.subtotal(), i.promotionDiscount()), i.discount());
                if (i.lines().isEmpty() || calculatedTotal < 0 || calculatedTotal != r.getLong("tong_tien")
                        || i.promotionDiscount() != r.getLong("giam_khuyen_mai")
                        || i.total() != calculatedTotal) throw new SQLException("Tổng/chi tiết hóa đơn không khớp: " + id);
                state.invoices.put(id, i);
            });
            Map<String, List<SaleLine>> draftLines = saleLines("chi_tiet_hoa_don_tam", "ma_nhan_vien");
            read("hoa_don_tam", r -> {
                String id = r.getString("ma_nhan_vien");
                state.drafts.put(id, new Draft(id, empty(r.getString("ma_khach_hang")), draftLines.getOrDefault(id, List.of())));
            });
            Map<String, List<ReceiptLine>> receiptLines = new HashMap<>();
            readQuery("SELECT * FROM chi_tiet_phieu_nhap ORDER BY ma_phieu_nhap, thu_tu", r ->
                    receiptLines.computeIfAbsent(r.getString("ma_phieu_nhap"), k -> new ArrayList<>()).add(
                            new ReceiptLine(r.getString("ma_san_pham"), r.getString("ten_san_pham"),
                                    r.getInt("so_luong"), r.getLong("gia_nhap"))));
            read("phieu_nhap", r -> {
                String id = r.getString("ma_phieu_nhap");
                GoodsReceipt receipt = new GoodsReceipt(id, r.getTimestamp("thoi_gian").toLocalDateTime(),
                        r.getString("ma_nha_cung_cap"), r.getString("ten_nha_cung_cap"), r.getString("ten_nhan_vien"),
                        receiptLines.getOrDefault(id, List.of()));
                if (receipt.lines().isEmpty() || receipt.total() != r.getLong("tong_tien")) throw new SQLException("Tổng/chi tiết phiếu nhập không khớp: " + id);
                state.receipts.put(id, receipt);
            });
            read("kiem_ke", r -> {
                StockCheck check = new StockCheck(r.getString("ma_kiem_ke"), r.getTimestamp("thoi_gian").toLocalDateTime(),
                        r.getString("ma_san_pham"), r.getString("ten_san_pham"), r.getInt("so_luong_truoc"),
                        r.getInt("so_luong_thuc_te"), r.getString("ten_nhan_vien"), r.getString("ghi_chu"));
                state.checks.put(check.id(), check);
            });
            Map<String, List<InventoryCountLine>> cycleLines = new HashMap<>();
            readQuery("SELECT * FROM chi_tiet_dot_kiem_ke ORDER BY ma_dot_kiem_ke,thu_tu", r -> {
                int counted = r.getInt("so_luong_thuc_te");
                Integer actual = r.wasNull() ? null : counted;
                InventoryCountLine line = new InventoryCountLine(r.getString("ma_san_pham"), r.getString("ten_san_pham"),
                        r.getString("nhom_hang"), r.getString("don_vi"), r.getLong("gia_ban"),
                        r.getInt("so_luong_he_thong"), actual, r.getString("nguoi_kiem_ke"),
                        dateTime(r, "thoi_gian_kiem_ke"), r.getString("ghi_chu"));
                cycleLines.computeIfAbsent(r.getString("ma_dot_kiem_ke"), key -> new ArrayList<>()).add(line);
            });
            read("dot_kiem_ke", r -> {
                String id = r.getString("ma_dot_kiem_ke");
                InventoryCycle cycle = new InventoryCycle(id, r.getString("ky_kiem_ke"),
                        dateTime(r, "thoi_gian_bat_dau"), dateTime(r, "thoi_gian_hoan_tat"),
                        r.getString("nguoi_bat_dau"), r.getString("nguoi_hoan_tat"), cycleLines.getOrDefault(id, List.of()));
                state.inventoryCycles.put(id, cycle);
            });
            Map<String, List<String>> shiftInvoices = new HashMap<>();
            readQuery("SELECT * FROM hoa_don_ca ORDER BY ma_ca,thu_tu", r ->
                    shiftInvoices.computeIfAbsent(r.getString("ma_ca"), key -> new ArrayList<>()).add(r.getString("ma_hoa_don")));
            Map<String, List<ShiftLine>> shiftLines = new HashMap<>();
            readQuery("SELECT * FROM chi_tiet_ca_ban_hang ORDER BY ma_ca,thu_tu", r ->
                    shiftLines.computeIfAbsent(r.getString("ma_ca"), key -> new ArrayList<>()).add(new ShiftLine(
                            r.getString("ma_san_pham"), r.getString("ten_san_pham"), r.getString("nhom_hang"), r.getString("don_vi"),
                            r.getInt("ton_dau_ca"), r.getInt("ton_cuoi_ca"), r.getLong("so_luong_ban"),
                            r.getLong("so_luong_tang"), r.getLong("doanh_thu"))));
            read("ca_ban_hang", r -> {
                String id = r.getString("ma_ca");
                long cash = r.getLong("tien_dem_thuc_te");
                Long actualCash = r.wasNull() ? null : cash;
                SalesShift shift = new SalesShift(id, r.getString("ma_nhan_vien"), r.getString("ten_nhan_vien"),
                        dateTime(r, "thoi_gian_mo"), dateTime(r, "thoi_gian_dong"), r.getLong("tien_dau_ca"), actualCash,
                        r.getString("ghi_chu"), shiftInvoices.getOrDefault(id, List.of()), shiftLines.getOrDefault(id, List.of()));
                state.salesShifts.put(id, shift);
            });
            connection.commit();
            persisted = state.copy();
            return state;
        } catch (SQLException | RuntimeException | IOException ex) {
            rollback(ex);
            throw new IOException("Không đọc được dữ liệu MySQL: " + ex.getMessage(), ex);
        } finally { autoCommit(); }
    }

    @Override public void save(State state) throws IOException {
        State before = persisted == null ? new State() : persisted;
        try {
            connection.setAutoCommit(false);
            try (PreparedStatement statement = connection.prepareStatement("SELECT IS_USED_LOCK(?) = CONNECTION_ID()")) {
                statement.setString(1, lockName);
                try (ResultSet result = statement.executeQuery()) {
                    if (!result.next() || !result.getBoolean(1)) throw new SQLException("Đã mất khóa phiên MySQL. Mở lại ứng dụng.");
                }
            }
            try (Statement statement = connection.createStatement();
                    ResultSet result = statement.executeQuery("SELECT revision FROM app_metadata WHERE id=1 FOR UPDATE")) {
                if (!result.next() || result.getLong(1) != revision) {
                    throw new SQLException("Dữ liệu MySQL đã thay đổi bởi phiên khác. Mở lại ứng dụng để tải lại.");
                }
            }
            sync(before.products, state.products, (p, exists) -> row("san_pham", exists,
                    "ma_san_pham,ten_san_pham,nhom_hang,don_vi,gia_ban,so_luong,dang_ban",
                    p.id(), p.name(), p.category(), p.unit(), p.price(), p.stock(), p.active()));
            sync(before.promotions, state.promotions, (p, exists) -> row("khuyen_mai", exists,
                    "ma_khuyen_mai,ten_khuyen_mai,ma_san_pham,loai_khuyen_mai,so_luong_mua,so_luong_tang,gia_tri,ngay_bat_dau,ngay_ket_thuc,hoat_dong",
                    p.id(), p.name(), p.productId(), p.type().name(), p.buyQuantity(), p.giftQuantity(), p.value(),
                    p.startsOn(), p.endsOn(), p.active()));
            sync(before.customers, state.customers, (c, exists) -> row("khach_hang", exists,
                    "ma_khach_hang,ho_ten,dien_thoai,dia_chi,diem_thuong", c.id(), c.name(), c.phone(), c.address(), c.points()));
            sync(before.suppliers, state.suppliers, (s, exists) -> row("nha_cung_cap", exists,
                    "ma_nha_cung_cap,ten_nha_cung_cap,dien_thoai,dia_chi", s.id(), s.name(), s.phone(), s.address()));
            sync(before.users, state.users, (u, exists) -> row("nhan_vien", exists,
                    "ma_nhan_vien,ho_ten,ten_dang_nhap,password_salt,password_hash,vai_tro,hoat_dong",
                    u.id(), u.name(), u.username(), u.salt(), u.passwordHash(), u.role().name(), u.active()));
            sync(before.invoices, state.invoices, (i, exists) -> {
                row("hoa_don", exists, "ma_hoa_don,thoi_gian,ma_nhan_vien,ten_nhan_vien,ma_khach_hang,ten_khach_hang,phuong_thuc,tien_khach_dua,tong_tien,giam_gia,diem_da_dung,diem_tich_luy,diem_sau_giao_dich,giam_khuyen_mai",
                        i.id(), i.createdAt(), i.employeeId(), i.employeeName(), nullable(i.customerId()), i.customerName(),
                        i.paymentMethod().name(), i.received(), i.total(), i.discount(), i.pointsUsed(), i.pointsEarned(), i.pointsBalanceAfter(), i.promotionDiscount());
                writeSaleLines("chi_tiet_hoa_don", "ma_hoa_don", i.id(), i.lines());
            });
            for (String employeeId : before.drafts.keySet()) if (!state.drafts.containsKey(employeeId)) {
                execute("DELETE FROM hoa_don_tam WHERE ma_nhan_vien=?", employeeId);
            }
            sync(before.drafts, state.drafts, (d, exists) -> {
                row("hoa_don_tam", exists, "ma_nhan_vien,ma_khach_hang", d.employeeId(), nullable(d.customerId()));
                writeSaleLines("chi_tiet_hoa_don_tam", "ma_nhan_vien", d.employeeId(), d.lines());
            });
            sync(before.receipts, state.receipts, (r, exists) -> {
                row("phieu_nhap", exists, "ma_phieu_nhap,thoi_gian,ma_nha_cung_cap,ten_nha_cung_cap,ten_nhan_vien,tong_tien",
                        r.id(), r.createdAt(), r.supplierId(), r.supplierName(), r.employeeName(), r.total());
                execute("DELETE FROM chi_tiet_phieu_nhap WHERE ma_phieu_nhap=?", r.id());
                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO chi_tiet_phieu_nhap (ma_phieu_nhap,thu_tu,ma_san_pham,ten_san_pham,so_luong,gia_nhap) VALUES (?,?,?,?,?,?)")) {
                    int position = 0;
                    for (ReceiptLine line : r.lines()) {
                        bind(statement, r.id(), position++, line.productId(), line.productName(), line.quantity(), line.cost());
                        statement.addBatch();
                    }
                    statement.executeBatch();
                }
            });
            sync(before.checks, state.checks, (c, exists) -> row("kiem_ke", exists,
                    "ma_kiem_ke,thoi_gian,ma_san_pham,ten_san_pham,so_luong_truoc,so_luong_thuc_te,ten_nhan_vien,ghi_chu",
                    c.id(), c.createdAt(), c.productId(), c.productName(), c.before(), c.actual(), c.employeeName(), c.note()));
            sync(before.inventoryCycles, state.inventoryCycles, (cycle, exists) -> {
                InventoryCycle previous = before.inventoryCycles.get(cycle.id());
                if (previous == null || !sameCycleHeader(previous, cycle)) row("dot_kiem_ke", exists,
                            "ma_dot_kiem_ke,ky_kiem_ke,thoi_gian_bat_dau,thoi_gian_hoan_tat,nguoi_bat_dau,nguoi_hoan_tat",
                            cycle.id(), cycle.period(), cycle.startedAt(), cycle.completedAt(), cycle.startedBy(), cycle.completedBy());
                writeInventoryLines(previous, cycle);
            });
            // Closing a prior shift releases the unique active-register marker before opening the next.
            for (boolean closed : new boolean[]{true, false}) sync(before.salesShifts, state.salesShifts, (shift, exists) -> {
                if (shift.closed() != closed) return;
                SalesShift previous = before.salesShifts.get(shift.id());
                if (previous == null || !sameShiftHeader(previous, shift)) row("ca_ban_hang", exists,
                        "ma_ca,ma_nhan_vien,ten_nhan_vien,thoi_gian_mo,thoi_gian_dong,tien_dau_ca,tien_dem_thuc_te,ghi_chu",
                        shift.id(), shift.employeeId(), shift.employeeName(), shift.openedAt(), shift.closedAt(),
                        shift.openingCash(), shift.actualCash(), shift.note());
            });
            sync(before.salesShifts, state.salesShifts, (shift, exists) -> {
                SalesShift previous = before.salesShifts.get(shift.id());
                writeShiftInvoices(previous, shift);
                writeShiftLines(previous, shift);
            });
            execute("UPDATE app_metadata SET sequence_value=?, revision=revision+1, initialized=TRUE WHERE id=1", state.sequence);
            connection.commit();
            revision++;
            persisted = state.copy();
        } catch (SQLException | RuntimeException ex) {
            rollback(ex);
            throw new IOException("Không xác nhận được giao dịch MySQL (mã "
                    + (ex instanceof SQLException sql ? sql.getErrorCode() : "runtime")
                    + "). Nếu mất kết nối khi thanh toán, mở lại ứng dụng và kiểm tra hóa đơn trước khi thử lại.", ex);
        } finally { autoCommit(); }
    }

    private Map<String, List<SaleLine>> saleLines(String table, String parent) throws SQLException {
        Map<String, List<SaleLine>> result = new HashMap<>();
        readQuery("SELECT * FROM " + table + " ORDER BY " + parent + ",thu_tu", r ->
                result.computeIfAbsent(r.getString(parent), k -> new ArrayList<>()).add(new SaleLine(
                        r.getString("ma_san_pham"), r.getString("ten_san_pham"), r.getString("don_vi"),
                        r.getLong("don_gia"), r.getInt("so_luong"), r.getInt("so_luong_tang"),
                        r.getLong("giam_khuyen_mai"), r.getString("ten_khuyen_mai"))));
        return result;
    }
    private void writeSaleLines(String table, String parent, String id, List<SaleLine> lines) throws SQLException {
        execute("DELETE FROM " + table + " WHERE " + parent + "=?", id);
        try (PreparedStatement statement = connection.prepareStatement("INSERT INTO " + table + " (" + parent
                + ",thu_tu,ma_san_pham,ten_san_pham,don_vi,don_gia,so_luong,so_luong_tang,giam_khuyen_mai,ten_khuyen_mai) VALUES (?,?,?,?,?,?,?,?,?,?)")) {
            int position = 0;
            for (SaleLine line : lines) {
                bind(statement, id, position++, line.productId(), line.productName(), line.unit(), line.price(), line.quantity(),
                        line.giftQuantity(), line.promotionDiscount(), line.promotionName());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }
    private static boolean sameShiftHeader(SalesShift previous, SalesShift shift) {
        return Objects.equals(previous.employeeId(), shift.employeeId()) && Objects.equals(previous.employeeName(), shift.employeeName())
                && Objects.equals(previous.openedAt(), shift.openedAt()) && Objects.equals(previous.closedAt(), shift.closedAt())
                && previous.openingCash() == shift.openingCash() && Objects.equals(previous.actualCash(), shift.actualCash())
                && Objects.equals(previous.note(), shift.note());
    }
    private void writeShiftInvoices(SalesShift previous, SalesShift shift) throws SQLException {
        writeShiftRows("hoa_don_ca", "ma_hoa_don", shift.id(), previous == null ? List.of() : previous.invoiceIds(),
                shift.invoiceIds(), Function.identity(), "", id -> new Object[0]);
    }
    private void writeShiftLines(SalesShift previous, SalesShift shift) throws SQLException {
        writeShiftRows("chi_tiet_ca_ban_hang", "ma_san_pham", shift.id(), previous == null ? List.of() : previous.lines(),
                shift.lines(), ShiftLine::productId,
                "ten_san_pham,nhom_hang,don_vi,ton_dau_ca,ton_cuoi_ca,so_luong_ban,so_luong_tang,doanh_thu",
                line -> new Object[]{line.productName(), line.category(), line.unit(), line.openingStock(), line.remainingStock(),
                        line.soldQuantity(), line.giftQuantity(), line.revenue()});
    }
    /** Preserve ordering while writing only changed children; opening stock snapshots are not rewritten at checkout. */
    private <T> void writeShiftRows(String table, String keyColumn, String shiftId, List<T> previous, List<T> current,
                                   Function<T, String> keyOf, String columns, Function<T, Object[]> fields) throws SQLException {
        Map<String, T> old = new HashMap<>();
        Map<String, Integer> positions = new HashMap<>();
        for (int i = 0; i < previous.size(); i++) {
            String key = keyOf.apply(previous.get(i)); old.put(key, previous.get(i)); positions.put(key, i);
        }
        Set<String> ids = new HashSet<>();
        for (T item : current) if (!ids.add(keyOf.apply(item))) throw new SQLException("Trùng dòng trong ca bán hàng: " + shiftId);
        try (PreparedStatement delete = connection.prepareStatement("DELETE FROM " + table + " WHERE ma_ca=? AND " + keyColumn + "=?")) {
            boolean changed = false;
            for (String id : old.keySet()) if (!ids.contains(id)) {
                bind(delete, shiftId, id); delete.addBatch(); changed = true;
            }
            if (changed) delete.executeBatch();
        }
        int offset = Math.addExact(Math.addExact(previous.size(), current.size()), 1);
        try (PreparedStatement move = connection.prepareStatement("UPDATE " + table + " SET thu_tu=? WHERE ma_ca=? AND " + keyColumn + "=?")) {
            boolean changed = false;
            for (int i = 0; i < current.size(); i++) {
                String id = keyOf.apply(current.get(i)); Integer prior = positions.get(id);
                if (prior != null && prior != i) {
                    bind(move, Math.addExact(offset, prior), shiftId, id); move.addBatch(); changed = true;
                }
            }
            if (changed) move.executeBatch();
        }
        String[] names = columns.isEmpty() ? new String[0] : columns.split(",");
        String suffix = columns.isEmpty() ? "" : "," + columns;
        String assignments = Arrays.stream(names).map(name -> "," + name + "=?").collect(java.util.stream.Collectors.joining());
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO " + table + " (ma_ca," + keyColumn + ",thu_tu" + suffix
                    + ") VALUES (" + String.join(",", Collections.nCopies(3 + names.length, "?")) + ")");
                PreparedStatement update = connection.prepareStatement("UPDATE " + table + " SET thu_tu=?" + assignments
                    + " WHERE ma_ca=? AND " + keyColumn + "=?")) {
            boolean inserts = false, updates = false;
            for (int i = 0; i < current.size(); i++) {
                T item = current.get(i); String id = keyOf.apply(item); Object[] values = fields.apply(item);
                if (!old.containsKey(id)) {
                    Object[] parameters = new Object[values.length + 3];
                    parameters[0] = shiftId; parameters[1] = id; parameters[2] = i;
                    System.arraycopy(values, 0, parameters, 3, values.length);
                    bind(insert, parameters); insert.addBatch(); inserts = true;
                } else if (!Objects.equals(old.get(id), item) || positions.get(id) != i) {
                    Object[] parameters = new Object[values.length + 3];
                    parameters[0] = i; System.arraycopy(values, 0, parameters, 1, values.length);
                    parameters[parameters.length - 2] = shiftId; parameters[parameters.length - 1] = id;
                    bind(update, parameters); update.addBatch(); updates = true;
                }
            }
            if (updates) update.executeBatch();
            if (inserts) insert.executeBatch();
        }
    }
    private static boolean sameCycleHeader(InventoryCycle previous, InventoryCycle cycle) {
        return Objects.equals(previous.period(), cycle.period()) && Objects.equals(previous.startedAt(), cycle.startedAt())
                && Objects.equals(previous.completedAt(), cycle.completedAt()) && Objects.equals(previous.startedBy(), cycle.startedBy())
                && Objects.equals(previous.completedBy(), cycle.completedBy());
    }
    private void writeInventoryLines(InventoryCycle previous, InventoryCycle cycle) throws SQLException {
        Map<String, InventoryCountLine> oldLines = new HashMap<>();
        Map<String, Integer> oldPositions = new HashMap<>();
        if (previous != null) for (int i = 0; i < previous.lines().size(); i++) {
            InventoryCountLine line = previous.lines().get(i);
            oldLines.put(line.productId(), line); oldPositions.put(line.productId(), i);
        }
        Set<String> newIds = new HashSet<>();
        for (InventoryCountLine line : cycle.lines()) if (!newIds.add(line.productId())) {
            throw new SQLException("Trùng sản phẩm trong đợt kiểm kê: " + line.productId());
        }
        try (PreparedStatement delete = connection.prepareStatement(
                "DELETE FROM chi_tiet_dot_kiem_ke WHERE ma_dot_kiem_ke=? AND ma_san_pham=?")) {
            boolean any = false;
            for (String id : oldLines.keySet()) if (!newIds.contains(id)) {
                bind(delete, cycle.id(), id); delete.addBatch(); any = true;
            }
            if (any) delete.executeBatch();
        }
        // Free old ordinal positions before a reorder, without touching unchanged rows.
        // The temporary positions are above both lists and remain nonnegative.
        int offset = Math.addExact(Math.addExact(oldLines.size(), cycle.lines().size()), 1);
        try (PreparedStatement move = connection.prepareStatement(
                "UPDATE chi_tiet_dot_kiem_ke SET thu_tu=? WHERE ma_dot_kiem_ke=? AND ma_san_pham=?")) {
            boolean any = false;
            for (int i = 0; i < cycle.lines().size(); i++) {
                String id = cycle.lines().get(i).productId();
                Integer oldPosition = oldPositions.get(id);
                if (oldPosition != null && oldPosition != i) {
                    bind(move, Math.addExact(offset, oldPosition), cycle.id(), id); move.addBatch(); any = true;
                }
            }
            if (any) move.executeBatch();
        }
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO chi_tiet_dot_kiem_ke "
                    + "(ma_dot_kiem_ke,ma_san_pham,thu_tu,ten_san_pham,nhom_hang,don_vi,gia_ban,so_luong_he_thong,"
                    + "so_luong_thuc_te,nguoi_kiem_ke,thoi_gian_kiem_ke,ghi_chu) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)");
                PreparedStatement update = connection.prepareStatement("UPDATE chi_tiet_dot_kiem_ke SET thu_tu=?,ten_san_pham=?,"
                    + "nhom_hang=?,don_vi=?,gia_ban=?,so_luong_he_thong=?,so_luong_thuc_te=?,nguoi_kiem_ke=?,"
                    + "thoi_gian_kiem_ke=?,ghi_chu=? WHERE ma_dot_kiem_ke=? AND ma_san_pham=?")) {
            boolean inserts = false, updates = false;
            for (int i = 0; i < cycle.lines().size(); i++) {
                InventoryCountLine line = cycle.lines().get(i);
                InventoryCountLine old = oldLines.get(line.productId());
                if (old == null) {
                    bind(insert, cycle.id(), line.productId(), i, line.productName(), line.category(), line.unit(), line.price(),
                            line.expected(), line.actual(), line.countedBy(), line.countedAt(), line.note());
                    insert.addBatch(); inserts = true;
                } else if (!old.equals(line) || oldPositions.get(line.productId()) != i) {
                    bind(update, i, line.productName(), line.category(), line.unit(), line.price(), line.expected(), line.actual(),
                            line.countedBy(), line.countedAt(), line.note(), cycle.id(), line.productId());
                    update.addBatch(); updates = true;
                }
            }
            if (updates) update.executeBatch();
            if (inserts) insert.executeBatch();
        }
    }
    private <T> void sync(Map<String, T> before, Map<String, T> after, Writer<T> writer) throws SQLException {
        for (var entry : after.entrySet()) if (!Objects.equals(before.get(entry.getKey()), entry.getValue())) {
            writer.write(entry.getValue(), before.containsKey(entry.getKey()));
        }
    }
    private void row(String table, boolean exists, String columns, Object... values) throws SQLException {
        String[] names = columns.split(",");
        if (!exists) {
            execute("INSERT INTO " + table + " (" + columns + ") VALUES ("
                    + String.join(",", Collections.nCopies(values.length, "?")) + ")", values);
        } else {
            List<String> assignments = new ArrayList<>();
            for (int i = 1; i < names.length; i++) assignments.add(names[i] + "=?");
            Object[] parameters = new Object[values.length];
            System.arraycopy(values, 1, parameters, 0, values.length - 1);
            parameters[values.length - 1] = values[0];
            execute("UPDATE " + table + " SET " + String.join(",", assignments) + " WHERE " + names[0] + "=?", parameters);
        }
    }
    private void execute(String sql, Object... parameters) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, parameters);
            statement.executeUpdate();
        }
    }
    private static void bind(PreparedStatement statement, Object... values) throws SQLException {
        for (int i = 0; i < values.length; i++) statement.setObject(i + 1, values[i]);
    }
    private void read(String table, Reader reader) throws SQLException { readQuery("SELECT * FROM " + table, reader); }
    private void readQuery(String sql, Reader reader) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            while (result.next()) reader.read(result);
        }
    }
    private void rollback(Exception original) {
        try { connection.rollback(); } catch (SQLException ex) { original.addSuppressed(ex); }
    }
    private void autoCommit() throws IOException {
        try { connection.setAutoCommit(true); }
        catch (SQLException ex) { throw new IOException("Mất kết nối MySQL. Mở lại ứng dụng để kiểm tra dữ liệu đã lưu.", ex); }
    }
    private static String empty(String value) { return value == null ? "" : value; }
    private static LocalDateTime dateTime(ResultSet rows, String column) throws SQLException {
        Timestamp value = rows.getTimestamp(column);
        return value == null ? null : value.toLocalDateTime();
    }
    private static String nullable(String value) { return value == null || value.isEmpty() ? null : value; }
    @FunctionalInterface private interface Reader { void read(ResultSet result) throws SQLException; }
    @FunctionalInterface private interface Writer<T> { void write(T value, boolean exists) throws SQLException; }

    @Override public void close() throws IOException {
        try {
            if (connection.isClosed()) return;
            try (PreparedStatement statement = connection.prepareStatement("SELECT RELEASE_LOCK(?)")) {
                statement.setString(1, lockName);
                statement.executeQuery().close();
            } finally { connection.close(); }
        } catch (SQLException ex) { throw new IOException("Không đóng được kết nối MySQL.", ex); }
    }
}
