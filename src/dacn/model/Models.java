package dacn.model;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

public final class Models {
    private Models() { }

    public static final class Loyalty {
        public static final long EARN_EVERY = 10_000;
        public static final long POINT_VALUE = 100;
        private Loyalty() { }
    }

    public enum Permission {
        PRODUCTS, MANAGE_PRODUCTS, SELL, CUSTOMERS, REGISTER_CUSTOMER,
        INVENTORY, OPEN_INVENTORY_CYCLE, MANAGE_STOCK, SUPPLIERS, EMPLOYEES, REPORTS
    }

    public enum Role {
        MANAGER("Quản lý", Set.of(Permission.PRODUCTS, Permission.MANAGE_PRODUCTS,
                Permission.CUSTOMERS, Permission.INVENTORY, Permission.OPEN_INVENTORY_CYCLE, Permission.SUPPLIERS,
                Permission.EMPLOYEES, Permission.REPORTS)),
        CASHIER("Nhân viên bán hàng", Set.of(Permission.PRODUCTS, Permission.SELL,
                Permission.CUSTOMERS, Permission.REGISTER_CUSTOMER)),
        WAREHOUSE("Nhân viên kho", Set.of(Permission.PRODUCTS, Permission.INVENTORY,
                Permission.OPEN_INVENTORY_CYCLE, Permission.MANAGE_STOCK, Permission.SUPPLIERS)),
        ACCOUNTANT("Kế toán", Set.of(Permission.REPORTS));

        private final String label;
        private final Set<Permission> permissions;
        Role(String label, Set<Permission> permissions) {
            this.label = label;
            this.permissions = permissions;
        }
        public boolean allows(Permission permission) { return permissions.contains(permission); }
        @Override public String toString() { return label; }
    }

    public enum PaymentMethod {
        CASH("Tiền mặt"), TRANSFER("Chuyển khoản"), CARD("Thẻ (mô phỏng)");
        private final String label;
        PaymentMethod(String label) { this.label = label; }
        /** CARD remains readable on invoices recorded before card checkout was removed. */
        public static List<PaymentMethod> checkoutOptions() { return List.of(CASH, TRANSFER); }
        @Override public String toString() { return label; }
    }

    public enum PromotionType {
        BUY_X_GET_Y("Mua X tặng Y"), AMOUNT_OFF("Giảm tiền theo nhóm"), PERCENT_OFF("Giảm % theo nhóm");
        private final String label;
        PromotionType(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }
    public record Promotion(String id, String name, String productId, PromotionType type,
                            int buyQuantity, int giftQuantity, long value,
                            LocalDate startsOn, LocalDate endsOn, boolean active) implements Serializable {
        public Promotion withActive(boolean enabled) {
            return new Promotion(id, name, productId, type, buyQuantity, giftQuantity, value, startsOn, endsOn, enabled);
        }
        public boolean appliesOn(LocalDate date) {
            return active && !date.isBefore(startsOn) && !date.isAfter(endsOn);
        }
        @Override public String toString() { return id + " · " + name; }
    }

    public record Product(String id, String name, String category, String unit,
                          long price, int stock, boolean active) implements Serializable {
        public Product withStock(int value) {
            return new Product(id, name, category, unit, price, value, active);
        }
        public Product withActive(boolean value) {
            return new Product(id, name, category, unit, price, stock, value);
        }
        @Override public String toString() { return id + " · " + name; }
    }
    public record Customer(String id, String name, String phone, String address, long points)
            implements Serializable {
        public Customer {
            if (points < 0) throw new IllegalArgumentException("Điểm thưởng không được âm.");
        }
        public Customer(String id, String name, String phone, String address) { this(id, name, phone, address, 0); }
        public Customer withPoints(long value) { return new Customer(id, name, phone, address, value); }
        @Override public String toString() { return id + " · " + name + " · " + phone; }
    }
    public record Supplier(String id, String name, String phone, String address)
            implements Serializable {
        @Override public String toString() { return id + " · " + name; }
    }
    public record User(String id, String name, String username, String salt,
                       String passwordHash, Role role, boolean active) implements Serializable { }
    public record Staff(String id, String name, String username, Role role, boolean active) {
        public static Staff from(User user) {
            return new Staff(user.id(), user.name(), user.username(), user.role(), user.active());
        }
    }
    public record Session(String token) { }
    public record SaleLine(String productId, String productName, String unit,
                           long price, int quantity, int giftQuantity, long promotionDiscount,
                           String promotionName) implements Serializable {
        public SaleLine {
            promotionName = promotionName == null ? "" : promotionName;
            if (giftQuantity < 0 || promotionDiscount < 0
                    || promotionDiscount > Math.multiplyExact(price, Math.addExact(quantity, giftQuantity))) {
                throw new IllegalArgumentException("Số lượng tặng hoặc giảm khuyến mãi không hợp lệ.");
            }
        }
        public SaleLine(String productId, String productName, String unit, long price, int quantity) {
            this(productId, productName, unit, price, quantity, 0, 0, "");
        }
        public int deliveredQuantity() { return Math.addExact(quantity, giftQuantity); }
        public long grossTotal() { return Math.multiplyExact(price, deliveredQuantity()); }
        private long giftListValue() { return Math.multiplyExact(price, giftQuantity); }
        public long giftCredit() { return Math.min(giftListValue(), promotionDiscount); }
        public long giftCharge() { return Math.subtractExact(giftListValue(), giftCredit()); }
        public long priceDiscount() { return Math.subtractExact(promotionDiscount, giftCredit()); }
        /** Amount for this line after its saved promotion snapshot. */
        public long total() { return Math.subtractExact(grossTotal(), promotionDiscount); }
    }
    public record Draft(String employeeId, String customerId, List<SaleLine> lines)
            implements Serializable {
        public Draft { lines = List.copyOf(lines); }
        /** Goods total after all promotional reductions, before member points. */
        public long total() { return Math.subtractExact(subtotal(), promotionDiscount()); }
        public long subtotal() { return gross(lines); }
        public long promotionDiscount() { return promotionSum(lines); }
    }
    public record Invoice(String id, LocalDateTime createdAt, String employeeId,
                          String employeeName, String customerId, String customerName,
                          List<SaleLine> lines, PaymentMethod paymentMethod, long received,
                          long discount, long pointsUsed, long pointsEarned, long pointsBalanceAfter)
            implements Serializable {
        public Invoice {
            lines = List.copyOf(lines);
            if (discount < 0 || discount > sum(lines) || pointsUsed < 0 || pointsEarned < 0 || pointsBalanceAfter < 0) {
                throw new IllegalArgumentException("Thông tin giảm giá hoặc điểm thưởng của hóa đơn không hợp lệ.");
            }
        }
        /** Old invoices and serialized records retain their original totals with zero loyalty adjustments. */
        public Invoice(String id, LocalDateTime createdAt, String employeeId, String employeeName,
                String customerId, String customerName, List<SaleLine> lines, PaymentMethod paymentMethod, long received) {
            this(id, createdAt, employeeId, employeeName, customerId, customerName, lines, paymentMethod, received, 0, 0, 0, 0);
        }
        public long subtotal() { return gross(lines); }
        public long promotionDiscount() { return promotionSum(lines); }
        public long giftCredit() { return lines.stream().mapToLong(SaleLine::giftCredit).reduce(0, Math::addExact); }
        public long merchandiseSubtotal() { return Math.subtractExact(subtotal(), giftCredit()); }
        public long priceDiscount() { return Math.subtractExact(promotionDiscount(), giftCredit()); }
        /** Final payable amount: gross goods − promotion discount − redeemed points. */
        public long total() { return Math.subtractExact(Math.subtractExact(subtotal(), promotionDiscount()), discount); }
        public long change() { return received - total(); }
    }
    public record CheckoutQuote(long subtotal, long discount, long total, long pointsUsed,
                                long pointsEarned, long pointsBefore, long pointsAfter,
                                long promotionDiscount, List<SaleLine> lines) {
        public CheckoutQuote { lines = List.copyOf(lines); }
        public CheckoutQuote(long subtotal, long discount, long total, long pointsUsed, long pointsEarned,
                long pointsBefore, long pointsAfter) {
            this(subtotal, discount, total, pointsUsed, pointsEarned, pointsBefore, pointsAfter, 0, List.of());
        }
        public long amountBeforePoints() { return subtotal - promotionDiscount; }
    }
    public record ReceiptLine(String productId, String productName, int quantity, long cost)
            implements Serializable {
        public long total() { return Math.multiplyExact(cost, quantity); }
        @Override public String toString() {
            return productId + " · " + productName + " / " + quantity + " × " + cost + " đ";
        }
    }
    public record GoodsReceipt(String id, LocalDateTime createdAt, String supplierId,
                               String supplierName, String employeeName, List<ReceiptLine> lines)
            implements Serializable {
        public GoodsReceipt { lines = List.copyOf(lines); }
        public long total() {
            long total = 0;
            for (ReceiptLine line : lines) total = Math.addExact(total, line.total());
            return total;
        }
    }
    public record StockCheck(String id, LocalDateTime createdAt, String productId,
                             String productName, int before, int actual, String employeeName,
                             String note) implements Serializable {
        public int difference() { return actual - before; }
        public int shortageUnits() { return Math.max(0, -difference()); }
        public int overageUnits() { return Math.max(0, difference()); }
    }
    public record InventoryCountLine(String productId, String productName, String category, String unit,
                                     long price, int expected, Integer actual, String countedBy,
                                     LocalDateTime countedAt, String note) implements Serializable {
        public InventoryCountLine {
            countedBy = countedBy == null ? "" : countedBy;
            note = note == null ? "" : note;
            if (price < 0 || expected < 0 || actual != null && actual < 0)
                throw new IllegalArgumentException("Số lượng kiểm kê hoặc đơn giá không hợp lệ.");
        }
        public static InventoryCountLine uncounted(Product product) {
            return new InventoryCountLine(product.id(), product.name(), product.category(), product.unit(),
                    product.price(), product.stock(), null, "", null, "");
        }
        public boolean counted() { return actual != null; }
        public int difference() { return actual == null ? 0 : Math.subtractExact(actual, expected); }
        public int shortageUnits() { return Math.max(0, -difference()); }
        public int overageUnits() { return Math.max(0, difference()); }
        public long valueDifference() { return Math.multiplyExact((long) difference(), price); }
    }
    public record InventoryCycle(String id, String period, LocalDateTime startedAt, LocalDateTime completedAt,
                                 String startedBy, String completedBy, List<InventoryCountLine> lines)
            implements Serializable {
        public InventoryCycle {
            completedBy = completedBy == null ? "" : completedBy;
            lines = List.copyOf(lines);
        }
        public boolean completed() { return completedAt != null; }
        @Override public String toString() { return period + " · " + id + (completed() ? " · Đã hoàn tất" : " · Đang kiểm kê"); }
    }
    public record InventorySummary(int totalProducts, int countedProducts, int changedProducts,
                                   long shortageUnits, long overageUnits, long shortageValue, long overageValue) { }
    public record ShiftLine(String productId, String productName, String category, String unit,
                            int openingStock, int remainingStock, long soldQuantity, long giftQuantity,
                            long revenue) implements Serializable {
        public ShiftLine {
            if (openingStock < 0 || remainingStock < 0 || soldQuantity < 0 || giftQuantity < 0 || revenue < 0)
                throw new IllegalArgumentException("Số lượng hoặc doanh thu trong ca không hợp lệ.");
        }
        public long deliveredQuantity() { return Math.addExact(soldQuantity, giftQuantity); }
    }
    public record SalesShift(String id, String employeeId, String employeeName, LocalDateTime openedAt,
                             LocalDateTime closedAt, long openingCash, Long actualCash, String note,
                             List<String> invoiceIds, List<ShiftLine> lines) implements Serializable {
        public SalesShift {
            invoiceIds = List.copyOf(invoiceIds);
            lines = List.copyOf(lines);
            note = note == null ? "" : note;
            if (openingCash < 0 || actualCash != null && actualCash < 0)
                throw new IllegalArgumentException("Tiền trong ca không được âm.");
        }
        public boolean closed() { return closedAt != null; }
        @Override public String toString() {
            return id + " · " + employeeName + (closed() ? " · Đã chốt" : " · Đang bán");
        }
    }
    public record ShiftSummary(int invoiceCount, long soldQuantity, long giftQuantity, long cashSales,
                               long transferSales, long cardSales, long totalRevenue, long expectedCash,
                               Long actualCash, Long cashDifference) {
        public long deliveredQuantity() { return Math.addExact(soldQuantity, giftQuantity); }
    }
    public record ShiftReportRow(SalesShift shift, ShiftSummary summary) { }
    public record ShiftOverview(List<ShiftReportRow> rows, ShiftReportRow drawer) {
        public ShiftOverview { rows = List.copyOf(rows); }
    }
    public record BestSeller(String productId, String productName, long quantity, long revenue) { }

    private static long sum(List<SaleLine> lines) {
        long total = 0;
        for (SaleLine line : lines) total = Math.addExact(total, line.total());
        return total;
    }
    private static long gross(List<SaleLine> lines) {
        long total = 0;
        for (SaleLine line : lines) total = Math.addExact(total, line.grossTotal());
        return total;
    }
    private static long promotionSum(List<SaleLine> lines) {
        long total = 0;
        for (SaleLine line : lines) total = Math.addExact(total, line.promotionDiscount());
        return total;
    }
}
