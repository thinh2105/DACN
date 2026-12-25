package dacn.service;

import dacn.data.DataStore;
import dacn.data.DataStore.State;
import dacn.data.StateStore;
import dacn.data.SampleProducts;
import dacn.data.SamplePromotions;
import dacn.data.SampleSuppliers;
import dacn.model.Models.*;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;
import java.util.function.Function;

public final class StoreService implements AutoCloseable {
    public static final long MAX_PRICE = 1_000_000_000L;
    public static final int MAX_STOCK = 1_000_000;
    public static final long MAX_TOTAL = 9_000_000_000_000_000L;
    private final StateStore store;
    private final Map<String, String> sessions = new HashMap<>();
    private State state;

    public StoreService(Path directory) throws IOException {
        this(new DataStore(directory));
    }

    @FunctionalInterface
    public interface InitialPassword {
        char[] read(String username) throws IOException;
    }

    public StoreService(StateStore store) throws IOException {
        this(store, username -> {
            var console = System.console();
            if (console == null) throw new IOException("Hãy mở ứng dụng để đặt mật khẩu cho các tài khoản mới.");
            return console.readPassword("Đặt mật khẩu cho %s (12–128 ký tự): ", username);
        });
    }

    public StoreService(StateStore store, InitialPassword initialPassword) throws IOException {
        this.store = store;
        try {
            state = store.load();
            if (state == null) {
                state = seed(initialPassword);
                store.save(state);
            }
        } catch (IOException | RuntimeException ex) {
            store.close();
            throw ex;
        }
    }

    public Path dataDirectory() { return store.directory(); }
    public String storageDescription() { return store.description(); }

    public synchronized Session login(String username, char[] password) {
        String normalized = text(username, "Tên đăng nhập").toLowerCase(Locale.ROOT);
        User user = state.users.values().stream().filter(u -> u.username().equals(normalized))
                .findFirst().orElse(null);
        if (user == null || !Passwords.matches(password, user.salt(), user.passwordHash())) {
            throw error("Tên đăng nhập hoặc mật khẩu không đúng.");
        }
        if (!user.active()) throw error("Tài khoản đã bị khóa. Vui lòng liên hệ quản lý.");
        String token = UUID.randomUUID().toString();
        sessions.put(token, user.id());
        return new Session(token);
    }

    public synchronized Staff currentUser(Session session) { return Staff.from(user(session)); }

    public synchronized void logout(Session session, boolean discardDraft) {
        User user = user(session);
        if (state.drafts.containsKey(user.id())) {
            if (!discardDraft) throw error("Bạn còn hóa đơn chưa thanh toán.");
            commit(next -> { next.drafts.remove(user.id()); return null; });
        }
        sessions.remove(session.token());
    }

    public synchronized List<Product> products(Session session) {
        require(session, Permission.PRODUCTS);
        return List.copyOf(state.products.values());
    }
    public synchronized List<Product> inventory(Session session) {
        require(session, Permission.INVENTORY);
        return List.copyOf(state.products.values());
    }

    public synchronized List<Promotion> promotions(Session session) {
        require(session, Permission.PRODUCTS);
        return List.copyOf(state.promotions.values());
    }

    public synchronized String promotionDescription(Session session, String productId) {
        require(session, Permission.PRODUCTS);
        Promotion offer = activePromotion(productId, LocalDate.now());
        if (offer == null) return "";
        return switch (offer.type()) {
            case BUY_X_GET_Y -> "Mua " + offer.buyQuantity() + " tặng " + offer.giftQuantity();
            case AMOUNT_OFF -> "Mua " + offer.buyQuantity() + " giảm "
                    + java.text.NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(offer.value()) + "đ";
            case PERCENT_OFF -> "Mua " + offer.buyQuantity() + " giảm " + offer.value() + "%";
        };
    }

    public synchronized void savePromotion(Session session, Promotion input, boolean creating) {
        require(session, Permission.MANAGE_PRODUCTS);
        if (input == null) throw error("Vui lòng nhập thông tin khuyến mãi.");
        String id = code(input.id());
        if (creating && state.promotions.containsKey(id)) throw error("Mã khuyến mãi đã tồn tại.");
        if (!creating && !state.promotions.containsKey(id)) throw error("Không tìm thấy khuyến mãi.");
        String productId = code(input.productId());
        product(productId);
        if (input.type() == null) throw error("Vui lòng chọn hình thức khuyến mãi.");
        quantity(input.buyQuantity(), false);
        if (input.startsOn() == null || input.endsOn() == null || input.startsOn().isAfter(input.endsOn())) {
            throw error("Ngày bắt đầu và kết thúc khuyến mãi không hợp lệ.");
        }
        if (input.startsOn().getYear() < 1000 || input.endsOn().getYear() > 9999) {
            throw error("Ngày khuyến mãi phải nằm trong các năm 1000 đến 9999.");
        }
        if (input.type() == PromotionType.BUY_X_GET_Y) {
            quantity(input.giftQuantity(), false);
            if (input.value() != 0) throw error("Khuyến mãi tặng hàng không nhập số tiền giảm.");
        } else {
            if (input.giftQuantity() != 0) throw error("Khuyến mãi giảm giá không nhập số lượng tặng.");
            if (input.value() < 1 || input.value() > (input.type() == PromotionType.PERCENT_OFF ? 100 : MAX_TOTAL)) {
                throw error(input.type() == PromotionType.PERCENT_OFF ? "Tỷ lệ giảm phải từ 1 đến 100%." : "Số tiền giảm không hợp lệ.");
            }
        }
        Promotion validated = new Promotion(id, text(input.name(), "Tên khuyến mãi"), productId, input.type(),
                input.buyQuantity(), input.giftQuantity(), input.value(), input.startsOn(), input.endsOn(), input.active());
        validatePromotionOverlap(validated);
        commit(next -> { next.promotions.put(id, validated); return null; });
    }

    public synchronized int addSamplePromotions(Session session) {
        require(session, Permission.MANAGE_PRODUCTS);
        List<Promotion> additions = SamplePromotions.missing(state.products.values(), state.promotions.values(), LocalDate.now());
        if (additions.isEmpty()) return 0;
        return commit(next -> {
            for (Promotion promotion : additions) next.promotions.put(promotion.id(), promotion);
            return additions.size();
        });
    }

    public synchronized void setPromotionActive(Session session, String id, boolean active) {
        require(session, Permission.MANAGE_PRODUCTS);
        Promotion offer = state.promotions.get(id);
        if (offer == null) throw error("Không tìm thấy khuyến mãi.");
        savePromotion(session, offer.withActive(active), false);
    }

    private void validatePromotionOverlap(Promotion offer) {
        if (offer.active() && state.promotions.values().stream().anyMatch(existing -> existing.active()
                && !existing.id().equals(offer.id()) && existing.productId().equals(offer.productId())
                && !existing.endsOn().isBefore(offer.startsOn()) && !offer.endsOn().isBefore(existing.startsOn()))) {
            throw error("Sản phẩm đã có khuyến mãi đang bật trong khoảng ngày này. Tắt chương trình cũ hoặc chọn ngày khác.");
        }
    }

    private Promotion activePromotion(String productId, LocalDate date) {
        return state.promotions.values().stream().filter(offer -> offer.productId().equals(productId) && offer.appliesOn(date))
                .findFirst().orElse(null);
    }

    private SaleLine applyPromotion(SaleLine input, LocalDate date) {
        Promotion offer = activePromotion(input.productId(), date);
        if (offer == null) return new SaleLine(input.productId(), input.productName(), input.unit(), input.price(), input.quantity());
        int groups = input.quantity() / offer.buyQuantity();
        if (groups == 0) return new SaleLine(input.productId(), input.productName(), input.unit(), input.price(), input.quantity());
        int gifts = 0;
        long discount;
        if (offer.type() == PromotionType.BUY_X_GET_Y) {
            long giftCount = Math.multiplyExact((long) groups, offer.giftQuantity());
            if (giftCount + input.quantity() > MAX_STOCK) throw error("Tổng số lượng mua và tặng vượt giới hạn tồn kho.");
            gifts = (int) giftCount;
            discount = Math.multiplyExact(input.price(), gifts);
        } else {
            long groupPrice = Math.multiplyExact(input.price(), offer.buyQuantity());
            long perGroup = offer.type() == PromotionType.AMOUNT_OFF ? Math.min(offer.value(), groupPrice)
                    : BigInteger.valueOf(groupPrice).multiply(BigInteger.valueOf(offer.value())).divide(BigInteger.valueOf(100)).longValueExact();
            discount = Math.multiplyExact(perGroup, groups);
        }
        return new SaleLine(input.productId(), input.productName(), input.unit(), input.price(), input.quantity(),
                gifts, discount, offer.name());
    }
    public synchronized List<Customer> customers(Session session) {
        require(session, Permission.CUSTOMERS);
        return List.copyOf(state.customers.values());
    }
    public synchronized List<Supplier> suppliers(Session session) {
        require(session, Permission.SUPPLIERS);
        return List.copyOf(state.suppliers.values());
    }

    public synchronized int addSampleSuppliers(Session session) {
        require(session, Permission.SUPPLIERS);
        List<Supplier> missing = SampleSuppliers.missing(state.suppliers.values());
        if (missing.isEmpty()) return 0;
        return commit(next -> {
            for (Supplier supplier : missing) next.suppliers.put(supplier.id(), supplier);
            return missing.size();
        });
    }
    public synchronized List<Staff> employees(Session session) {
        require(session, Permission.EMPLOYEES);
        return state.users.values().stream().map(Staff::from).toList();
    }

    public synchronized void saveProduct(Session session, Product product, boolean creating) {
        User actor = require(session, Permission.MANAGE_PRODUCTS);
        String id = code(product.id());
        Product previous = state.products.get(id);
        if (creating && previous != null) throw error("Mã sản phẩm đã tồn tại.");
        if (!creating && previous == null) throw error("Không tìm thấy sản phẩm.");
        money(product.price());
        quantity(product.stock(), true);
        Product validated = new Product(id, text(product.name(), "Tên sản phẩm"),
                text(product.category(), "Nhóm hàng"), text(product.unit(), "Đơn vị"),
                product.price(), product.stock(), previous == null || previous.active());
        commit(next -> {
            next.products.put(id, validated);
            if (previous != null && previous.stock() != validated.stock()) {
                String checkId = next.nextId("KK");
                next.checks.put(checkId, new StockCheck(checkId, LocalDateTime.now(), id,
                        validated.name(), previous.stock(), validated.stock(), actor.name(),
                        "Quản lý cập nhật số lượng sản phẩm"));
            }
            return null;
        });
    }

    public synchronized int addSampleProducts(Session session) {
        require(session, Permission.MANAGE_PRODUCTS);
        Set<String> existing = new HashSet<>();
        state.products.keySet().forEach(id -> existing.add(id.toUpperCase(Locale.ROOT)));
        List<Product> missing = SampleProducts.additional().stream()
                .filter(product -> !existing.contains(product.id())).toList();
        if (missing.isEmpty()) return 0;
        return commit(next -> {
            for (Product product : missing) next.products.put(product.id(), product);
            return missing.size();
        });
    }

    public synchronized void setProductActive(Session session, String id, boolean active) {
        require(session, Permission.MANAGE_PRODUCTS);
        Product product = product(id);
        if (!active && state.drafts.values().stream().flatMap(d -> d.lines().stream())
                .anyMatch(line -> line.productId().equals(id))) {
            throw error("Sản phẩm đang có hóa đơn chưa thanh toán. Hoàn tất hoặc hủy hóa đơn trước.");
        }
        commit(next -> { next.products.put(id, product.withActive(active)); return null; });
    }

    public synchronized Customer registerCustomer(Session session, String name, String phone, String address) {
        require(session, Permission.REGISTER_CUSTOMER);
        String validatedName = text(name, "Họ tên");
        String validatedPhone = phone(phone);
        if (state.customers.values().stream().anyMatch(c -> c.phone().equals(validatedPhone))) {
            throw error("Số điện thoại đã đăng ký thành viên.");
        }
        String validatedAddress = optional(address);
        return commit(next -> {
            String id = next.nextId("KH");
            Customer customer = new Customer(id, validatedName, validatedPhone, validatedAddress);
            next.customers.put(id, customer);
            return customer;
        });
    }

    public synchronized void saveSupplier(Session session, Supplier supplier, boolean creating) {
        require(session, Permission.SUPPLIERS);
        String id = code(supplier.id());
        if (creating && state.suppliers.containsKey(id)) throw error("Mã nhà cung cấp đã tồn tại.");
        if (!creating && !state.suppliers.containsKey(id)) throw error("Không tìm thấy nhà cung cấp.");
        Supplier validated = new Supplier(id, text(supplier.name(), "Tên nhà cung cấp"),
                phone(supplier.phone()), text(supplier.address(), "Địa chỉ"));
        commit(next -> { next.suppliers.put(id, validated); return null; });
    }

    public synchronized void saveEmployee(Session session, String id, String name, String username,
                                          char[] password, Role role, boolean active) {
        User actor = require(session, Permission.EMPLOYEES);
        String validatedName = text(name, "Họ tên");
        String login = text(username, "Tên đăng nhập").toLowerCase(Locale.ROOT);
        if (!login.matches("[a-z0-9_.]{3,40}")) {
            throw error("Tên đăng nhập gồm 3–40 chữ không dấu, số, dấu chấm hoặc gạch dưới.");
        }
        if (role == null) throw error("Vui lòng chọn vai trò.");
        User previous = id == null ? null : state.users.get(id);
        if (id != null && previous == null) throw error("Không tìm thấy nhân viên.");
        if (state.users.values().stream().anyMatch(u -> u.username().equals(login) && !u.id().equals(id))) {
            throw error("Tên đăng nhập đã tồn tại.");
        }
        if ((previous == null || password.length > 0) && password.length < 6) {
            throw error("Mật khẩu phải có ít nhất 6 ký tự.");
        }
        if (password.length > 128) throw error("Mật khẩu tối đa 128 ký tự.");
        if (previous != null) {
            if (actor.id().equals(id) && (!active || role != actor.role())) {
                throw error("Không thể tự khóa tài khoản hoặc tự đổi vai trò đang sử dụng.");
            }
            if (previous.role() == Role.MANAGER && previous.active()
                    && (!active || role != Role.MANAGER)
                    && state.users.values().stream().filter(u -> u.active() && u.role() == Role.MANAGER).count() <= 1) {
                throw error("Cần giữ ít nhất một tài khoản quản lý hoạt động.");
            }
            if ((!active || role != Role.CASHIER) && state.drafts.containsKey(id)) {
                throw error("Nhân viên còn hóa đơn tạm. Hãy hoàn tất hoặc hủy hóa đơn trước.");
            }
            if ((!active || role != Role.CASHIER) && state.salesShifts.values().stream()
                    .anyMatch(shift -> !shift.closed() && shift.employeeId().equals(id))) {
                throw error("Nhân viên còn ca bán hàng chưa chốt. Hãy chốt ca trước khi khóa hoặc đổi vai trò.");
            }
        }
        String salt = password.length == 0 ? previous.salt() : Passwords.salt();
        String hash = password.length == 0 ? previous.passwordHash() : Passwords.hash(password, salt);
        commit(next -> {
            String userId = id == null ? next.nextId("NV") : id;
            next.users.put(userId, new User(userId, validatedName, login, salt, hash, role, active));
            return null;
        });
    }

    public synchronized Draft draft(Session session) {
        User user = require(session, Permission.SELL);
        return pricedDraft(user, false);
    }

    private Draft pricedDraft(User user, boolean strict) {
        Draft stored = state.drafts.getOrDefault(user.id(), new Draft(user.id(), "", List.of()));
        LocalDate date = LocalDate.now();
        List<SaleLine> lines = new ArrayList<>();
        for (SaleLine line : stored.lines()) {
            try { lines.add(applyPromotion(line, date)); }
            catch (IllegalArgumentException | ArithmeticException ex) {
                if (strict) throw ex;
                // Keep an existing cart reachable so it can be edited or cancelled;
                // the strict payment quote reports the invalid promotion and blocks payment.
                lines.add(new SaleLine(line.productId(), line.productName(), line.unit(), line.price(), line.quantity()));
            }
        }
        return new Draft(stored.employeeId(), stored.customerId(), lines);
    }

    public synchronized void addToDraft(Session session, String productId, int amount) {
        User user = require(session, Permission.SELL);
        quantity(amount, false);
        Product product = product(productId);
        if (!product.active()) throw error("Sản phẩm đã ngừng kinh doanh.");
        Draft draft = draft(session);
        List<SaleLine> lines = new ArrayList<>(draft.lines());
        int index = -1;
        for (int i = 0; i < lines.size(); i++) if (lines.get(i).productId().equals(productId)) index = i;
        int newQuantity = amount + (index < 0 ? 0 : lines.get(index).quantity());
        if (newQuantity > product.stock()) throw error("Không đủ hàng. Tồn kho: " + product.stock() + ".");
        long price = index < 0 ? product.price() : lines.get(index).price();
        SaleLine line = applyPromotion(new SaleLine(productId, product.name(), product.unit(), price, newQuantity), LocalDate.now());
        if (line.deliveredQuantity() > product.stock()) throw error("Không đủ hàng để tặng kèm. Cần " + line.deliveredQuantity()
                + " sản phẩm cả mua và tặng; tồn kho: " + product.stock() + ".");
        if (index < 0) lines.add(line); else lines.set(index, line);
        Draft updated = new Draft(user.id(), draft.customerId(), lines);
        if (updated.subtotal() > MAX_TOTAL) throw error("Tổng hóa đơn vượt giới hạn cho phép.");
        commit(next -> { next.drafts.put(user.id(), updated); return null; });
    }

    public synchronized void removeFromDraft(Session session, String productId) {
        User user = require(session, Permission.SELL);
        Draft draft = draft(session);
        List<SaleLine> lines = draft.lines().stream().filter(l -> !l.productId().equals(productId)).toList();
        commit(next -> {
            if (lines.isEmpty()) next.drafts.remove(user.id());
            else next.drafts.put(user.id(), new Draft(user.id(), draft.customerId(), lines));
            return null;
        });
    }

    /** Sets the paid quantity; promotional gifts are recalculated separately. Zero removes the row. */
    public synchronized void setDraftQuantity(Session session, String productId, int amount) {
        User actor = require(session, Permission.SELL);
        quantity(amount, true);
        Draft stored = state.drafts.get(actor.id());
        SaleLine previous = stored == null ? null : stored.lines().stream()
                .filter(line -> line.productId().equals(productId)).findFirst().orElse(null);
        if (previous == null) throw error("Sản phẩm chưa có trong hóa đơn. Vui lòng chọn một dòng trong giỏ hàng.");
        List<SaleLine> lines = new ArrayList<>(stored.lines());
        int index = lines.indexOf(previous);
        if (amount == 0) {
            lines.remove(index);
        } else {
            Product current = product(productId);
            if (!current.active()) throw error("Sản phẩm đã ngừng kinh doanh.");
            SaleLine updated = applyPromotion(new SaleLine(previous.productId(), previous.productName(), previous.unit(),
                    previous.price(), amount), LocalDate.now());
            if (updated.deliveredQuantity() > current.stock()) {
                throw error("Không đủ hàng. Cần " + updated.deliveredQuantity()
                        + " sản phẩm cả mua và tặng; tồn kho: " + current.stock() + ".");
            }
            if (previous.equals(updated)) return;
            lines.set(index, updated);
        }
        Draft updated = new Draft(stored.employeeId(), stored.customerId(), lines);
        if (updated.subtotal() > MAX_TOTAL) throw error("Tổng hóa đơn vượt giới hạn cho phép.");
        commit(next -> {
            if (lines.isEmpty()) next.drafts.remove(actor.id());
            else next.drafts.put(actor.id(), updated);
            return null;
        });
    }

    public synchronized void discardDraft(Session session) {
        User user = require(session, Permission.SELL);
        commit(next -> { next.drafts.remove(user.id()); return null; });
    }


    public synchronized CheckoutQuote quoteCheckout(Session session, String customerId, long pointsToUse) {
        User actor = require(session, Permission.SELL);
        String memberId = customerId == null ? "" : customerId;
        Customer customer = memberId.isEmpty() ? null : state.customers.get(memberId);
        if (!memberId.isEmpty() && customer == null) throw error("Không tìm thấy khách hàng.");
        if (pointsToUse < 0) throw error("Số điểm sử dụng không được âm.");
        if (customer == null && pointsToUse != 0) throw error("Chỉ khách hàng đã đăng ký thành viên mới được dùng điểm thưởng.");
        long before = customer == null ? 0 : customer.points();
        if (pointsToUse > before) throw error("Không đủ điểm thưởng. Điểm hiện có: " + before + ".");
        Draft currentDraft = pricedDraft(actor, true);
        long subtotal = currentDraft.subtotal();
        if (subtotal > MAX_TOTAL) throw error("Tổng tiền hàng sau khi thêm quà vượt giới hạn cho phép.");
        long beforePoints = currentDraft.total();
        if (pointsToUse > beforePoints / Loyalty.POINT_VALUE) throw error("Điểm đổi không được vượt quá giá trị hóa đơn sau khuyến mãi.");
        long discount = Math.multiplyExact(pointsToUse, Loyalty.POINT_VALUE);
        long total = beforePoints - discount;
        long earned = customer == null ? 0 : total / Loyalty.EARN_EVERY;
        long remaining = before - pointsToUse;
        if (Long.MAX_VALUE - remaining < earned) throw error("Điểm thưởng vượt giới hạn lưu trữ.");
        return new CheckoutQuote(subtotal, discount, total, pointsToUse, earned, before, remaining + earned,
                currentDraft.promotionDiscount(), currentDraft.lines());
    }

    public synchronized Invoice checkout(Session session, String customerId, PaymentMethod method,
                                          long received, boolean gatewayApproved) {
        return checkout(session, customerId, method, received, gatewayApproved, 0);
    }

    public synchronized Invoice checkout(Session session, String customerId, PaymentMethod method,
                                          long received, boolean gatewayApproved, long pointsToUse) {
        return checkout(session, customerId, method, received, gatewayApproved, pointsToUse, null);
    }

    private Invoice checkout(Session session, String customerId, PaymentMethod method,
                             long received, boolean gatewayApproved, long pointsToUse, CheckoutQuote confirmedTransfer) {
        User user = require(session, Permission.SELL);
        SalesShift shift = currentRegisterShift();
        if (shift != null && !shift.employeeId().equals(user.id()))
            throw error("Quầy đang trong ca của " + shift.employeeName() + ". Cần chốt ca đó trước khi đổi nhân viên.");
        Draft draft = draft(session);
        if (draft.lines().isEmpty()) throw error("Hóa đơn đang trống.");
        if (method == null) throw error("Vui lòng chọn phương thức thanh toán.");
        if (!PaymentMethod.checkoutOptions().contains(method)) {
            throw error("Hãy chọn Tiền mặt hoặc Chuyển khoản để thanh toán hóa đơn mới.");
        }
        String memberId = customerId == null ? "" : customerId;
        Customer customer = memberId.isEmpty() ? null : state.customers.get(memberId);
        CheckoutQuote quote = quoteCheckout(session, memberId, pointsToUse);
        if (confirmedTransfer != null && !confirmedTransfer.equals(quote)) {
            throw error("Hóa đơn đã thay đổi sau khi tạo mã. Đối chiếu giao dịch trong tài khoản trước khi tiếp tục.");
        }
        if (method != PaymentMethod.CASH && !gatewayApproved) {
            throw error("Thanh toán mô phỏng thất bại. Hóa đơn được giữ lại; hãy thử lại hoặc đổi phương thức.");
        }
        long paid = method == PaymentMethod.CASH ? received : quote.total();
        if (paid < quote.total()) throw error("Tiền khách đưa chưa đủ thanh toán.");
        if (paid > MAX_TOTAL) throw error("Tiền khách đưa vượt giới hạn cho phép.");
        validateCheckoutStockAndShift(quote, shift, method);
        return commit(next -> {
            for (SaleLine line : quote.lines()) {
                Product current = next.products.get(line.productId());
                next.products.put(current.id(), current.withStock(current.stock() - line.deliveredQuantity()));
            }
            String id = next.nextId("HD");
            Invoice invoice = new Invoice(id, LocalDateTime.now(), user.id(), user.name(), memberId,
                    customer == null ? "Khách lẻ" : customer.name(), quote.lines(), method, paid,
                    quote.discount(), quote.pointsUsed(), quote.pointsEarned(), quote.pointsAfter());
            if (customer != null) next.customers.put(memberId, customer.withPoints(quote.pointsAfter()));
            next.invoices.put(id, invoice);
            next.drafts.remove(user.id());
            if (shift != null) {
                List<String> invoiceIds = new ArrayList<>(shift.invoiceIds());
                invoiceIds.add(id);
                next.salesShifts.put(shift.id(), new SalesShift(shift.id(), shift.employeeId(), shift.employeeName(),
                        shift.openedAt(), null, shift.openingCash(), null, shift.note(), invoiceIds, shift.lines()));
            }
            return invoice;
        });
    }

    /** App checkout requires an explicitly opened shift; old callers can retain unassigned historical sales. */
    public synchronized Invoice checkoutInShift(Session session, String customerId, PaymentMethod method,
                                                 long received, boolean gatewayApproved, long pointsToUse) {
        requireSalesShift(session);
        return checkout(session, customerId, method, received, gatewayApproved, pointsToUse);
    }

    public synchronized CheckoutQuote quoteTransferInShift(Session session, String customerId, long pointsToUse) {
        SalesShift shift = requireSalesShift(session);
        CheckoutQuote quote = quoteCheckout(session, customerId, pointsToUse);
        if (quote.lines().isEmpty()) throw error("Hóa đơn đang trống.");
        validateCheckoutStockAndShift(quote, shift, PaymentMethod.TRANSFER);
        return quote;
    }

    public synchronized Invoice checkoutConfirmedTransfer(Session session, String customerId, CheckoutQuote confirmed) {
        requireSalesShift(session);
        return checkout(session, customerId, PaymentMethod.TRANSFER, confirmed.total(), true, confirmed.pointsUsed(), confirmed);
    }

    private SalesShift requireSalesShift(Session session) {
        User user = require(session, Permission.SELL);
        SalesShift shift = currentRegisterShift();
        if (shift == null) throw error("Hãy mở ca và nhập tiền đầu ca trước khi thanh toán.");
        if (!shift.employeeId().equals(user.id()))
            throw error("Quầy đang trong ca của " + shift.employeeName() + ". Cần chốt ca trước khi đổi nhân viên.");
        return shift;
    }

    private void validateCheckoutStockAndShift(CheckoutQuote quote, SalesShift shift, PaymentMethod method) {
        if (shift != null) {
            ShiftSummary summary = shiftSummary(shift);
            shiftMoney(Math.addExact(summary.totalRevenue(), quote.total()), "Doanh thu ca");
            if (method == PaymentMethod.CASH) {
                shiftMoney(Math.addExact(summary.expectedCash(), quote.total()), "Tiền quầy dự kiến");
            }
        }
        for (SaleLine line : quote.lines()) {
            Product current = product(line.productId());
            if (!current.active() || current.stock() < line.deliveredQuantity()) {
                throw error(current.name() + ": tồn kho không đủ hoặc đã ngừng bán. Vui lòng kiểm tra lại.");
            }
        }
    }

    public synchronized Invoice checkoutInShift(Session session, String customerId, PaymentMethod method,
                                                 long received, boolean gatewayApproved) {
        return checkoutInShift(session, customerId, method, received, gatewayApproved, 0);
    }

    public synchronized GoodsReceipt receiveGoods(Session session, String supplierId, List<ReceiptLine> input) {
        User user = require(session, Permission.MANAGE_STOCK);
        Supplier supplier = state.suppliers.get(supplierId);
        if (supplier == null) throw error("Vui lòng chọn nhà cung cấp hợp lệ.");
        if (input == null || input.isEmpty()) throw error("Phiếu nhập cần có ít nhất một sản phẩm.");
        List<ReceiptLine> lines = new ArrayList<>();
        Map<String, Integer> additions = new HashMap<>();
        for (ReceiptLine line : input) {
            Product product = product(line.productId());
            if (!product.active()) throw error(product.name() + " đã ngừng kinh doanh.");
            quantity(line.quantity(), false);
            money(line.cost());
            int total = additions.getOrDefault(product.id(), 0) + line.quantity();
            if ((long) product.stock() + total > MAX_STOCK) throw error("Tồn kho vượt " + MAX_STOCK + ".");
            additions.put(product.id(), total);
            lines.add(new ReceiptLine(product.id(), product.name(), line.quantity(), line.cost()));
        }
        return commit(next -> {
            additions.forEach((id, amount) -> {
                Product product = next.products.get(id);
                next.products.put(id, product.withStock(product.stock() + amount));
            });
            String id = next.nextId("PN");
            GoodsReceipt receipt = new GoodsReceipt(id, LocalDateTime.now(), supplierId,
                    supplier.name(), user.name(), lines);
            next.receipts.put(id, receipt);
            return receipt;
        });
    }

    public synchronized StockCheck checkStock(Session session, String productId, int expectedBefore,
                                              int actual, String note, boolean confirmed) {
        User user = require(session, Permission.MANAGE_STOCK);
        Product product = product(productId);
        quantity(actual, true);
        if (product.stock() != expectedBefore) throw error("Tồn kho vừa thay đổi. Mở lại phiếu kiểm kê.");
        if (product.stock() != actual && !confirmed) throw error("Cần xác nhận chênh lệch trước khi cập nhật.");
        String reason = text(note, "Ghi chú kiểm kê");
        return commit(next -> {
            String id = next.nextId("KK");
            StockCheck check = new StockCheck(id, LocalDateTime.now(), productId, product.name(),
                    product.stock(), actual, user.name(), reason);
            next.checks.put(id, check);
            next.products.put(productId, product.withStock(actual));
            return check;
        });
    }

    public synchronized List<GoodsReceipt> receipts(Session session) {
        require(session, Permission.INVENTORY);
        return state.receipts.values().stream().sorted(Comparator.comparing(GoodsReceipt::createdAt).reversed()).toList();
    }
    public synchronized List<StockCheck> stockChecks(Session session) {
        require(session, Permission.INVENTORY);
        return state.checks.values().stream().sorted(Comparator.comparing(StockCheck::createdAt).reversed()).toList();
    }

    public synchronized List<InventoryCycle> inventoryCycles(Session session) {
        require(session, Permission.INVENTORY);
        return state.inventoryCycles.values().stream().sorted(Comparator.comparing(InventoryCycle::startedAt).reversed())
                .map(this::inventoryView).toList();
    }

    public synchronized InventoryCycle inventoryCycle(Session session, String id) {
        require(session, Permission.INVENTORY);
        return inventoryView(storedInventoryCycle(id));
    }

    public synchronized boolean monthlyInventoryDue(Session session) {
        require(session, Permission.INVENTORY);
        return !inventoryCompletedThisMonth();
    }

    private boolean inventoryCompletedThisMonth() {
        YearMonth now = YearMonth.now();
        return state.inventoryCycles.values().stream().anyMatch(cycle -> cycle.completed()
                && YearMonth.from(cycle.completedAt()).equals(now));
    }

    private InventoryCycle storedInventoryCycle(String id) {
        InventoryCycle cycle = state.inventoryCycles.get(id);
        if (cycle == null) throw error("Không tìm thấy đợt kiểm kê.");
        return cycle;
    }

    private InventoryCycle inventoryView(InventoryCycle cycle) {
        if (cycle.completed()) return cycle;
        Map<String, InventoryCountLine> rows = new LinkedHashMap<>();
        for (InventoryCountLine line : cycle.lines()) rows.put(line.productId(), line);
        for (Product product : state.products.values()) {
            InventoryCountLine line = rows.get(product.id());
            if (line == null) rows.put(product.id(), InventoryCountLine.uncounted(product));
            else if (!line.counted() && line.expected() != product.stock()) {
                rows.put(product.id(), new InventoryCountLine(line.productId(), line.productName(), line.category(), line.unit(),
                        line.price(), product.stock(), null, "", null, line.note()));
            }
        }
        return new InventoryCycle(cycle.id(), cycle.period(), cycle.startedAt(), cycle.completedAt(),
                cycle.startedBy(), cycle.completedBy(), List.copyOf(rows.values()));
    }

    private Optional<InventoryCycle> openInventoryCycle() {
        return state.inventoryCycles.values().stream().filter(cycle -> !cycle.completed()).findFirst();
    }

    private boolean canOpenAdditionalCycle(User actor) {
        if (actor.role() == Role.MANAGER) return true;
        String period = YearMonth.now().toString();
        return !inventoryCompletedThisMonth()
                && state.inventoryCycles.values().stream().noneMatch(cycle -> cycle.period().equals(period));
    }

    public synchronized boolean canStartInventoryCycle(Session session) {
        User actor = user(session);
        return actor.role().allows(Permission.OPEN_INVENTORY_CYCLE)
                && (openInventoryCycle().isPresent() || (!state.products.isEmpty() && canOpenAdditionalCycle(actor)));
    }

    public synchronized InventoryCycle startInventoryCycle(Session session) {
        User actor = require(session, Permission.OPEN_INVENTORY_CYCLE);
        Optional<InventoryCycle> open = openInventoryCycle();
        if (open.isPresent()) return inventoryView(open.get());
        if (!canOpenAdditionalCycle(actor)) throw error("Tháng này đã có đợt kiểm kê. Quản lý có thể mở thêm đợt.");
        if (state.products.isEmpty()) throw error("Danh mục sản phẩm đang trống.");
        String period = YearMonth.now().toString();
        return commit(next -> {
            String id = next.nextId("DK");
            InventoryCycle cycle = new InventoryCycle(id, period, LocalDateTime.now(), null, actor.name(), "",
                    next.products.values().stream().map(InventoryCountLine::uncounted).toList());
            next.inventoryCycles.put(id, cycle);
            return cycle;
        });
    }

    public synchronized InventoryCycle recordInventoryCount(Session session, String cycleId, String productId,
                                                              int expected, int actual, String note) {
        return recordInventoryCounts(session, cycleId, Map.of(productId, new InventoryCountInput(expected, actual, note == null ? "" : note)));
    }

    public record InventoryCountInput(int expected, int actual, String note) { }

    public synchronized InventoryCycle recordInventoryCounts(Session session, String cycleId,
                                                             Map<String, InventoryCountInput> counts) {
        User actor = require(session, Permission.MANAGE_STOCK);
        InventoryCycle stored = storedInventoryCycle(cycleId);
        if (stored.completed()) throw error("Đợt kiểm kê đã hoàn tất, không thể sửa kết quả.");
        if (counts.isEmpty()) throw error("Chưa có số đếm để lưu.");
        Map<String, InventoryCountInput> pending = new HashMap<>(Map.copyOf(counts));
        InventoryCycle view = inventoryView(stored);
        LocalDateTime countedAt = LocalDateTime.now();
        List<InventoryCountLine> lines = new ArrayList<>(view.lines().size());
        for (InventoryCountLine line : view.lines()) {
            String id = line.productId();
            InventoryCountInput input = pending.remove(id);
            if (input == null) {
                lines.add(line);
                continue;
            }
            quantity(input.expected(), true);
            quantity(input.actual(), true);
            if (product(id).stock() != input.expected())
                throw error("Tồn kho đã thay đổi. Làm mới và đếm lại sản phẩm " + id + ".");
            String reason = input.note() == null ? line.note() : optional(input.note());
            lines.add(new InventoryCountLine(id, line.productName(), line.category(), line.unit(), line.price(),
                    input.expected(), input.actual(), actor.name(), countedAt, reason));
        }
        if (!pending.isEmpty()) throw error("Sản phẩm không thuộc đợt kiểm kê: " + pending.keySet().iterator().next() + ".");
        InventoryCycle updated = new InventoryCycle(view.id(), view.period(), view.startedAt(), null, view.startedBy(), "", lines);
        return commit(next -> { next.inventoryCycles.put(cycleId, updated); return updated; });
    }

    public synchronized InventorySummary summaryInventoryCycle(Session session, String id) {
        InventoryCycle cycle = inventoryCycle(session, id);
        int counted = 0, changed = 0;
        long shortage = 0, overage = 0, shortageValue = 0, overageValue = 0;
        for (InventoryCountLine line : cycle.lines()) if (line.counted()) {
            counted++;
            int difference = line.difference();
            if (difference != 0) changed++;
            if (difference < 0) {
                shortage = Math.addExact(shortage, -(long) difference);
                shortageValue = Math.addExact(shortageValue, -line.valueDifference());
            } else {
                overage = Math.addExact(overage, difference);
                overageValue = Math.addExact(overageValue, line.valueDifference());
            }
        }
        return new InventorySummary(cycle.lines().size(), counted, changed, shortage, overage, shortageValue, overageValue);
    }

    public synchronized InventoryCycle finishInventoryCycle(Session session, String id, boolean confirmedAdjustments) {
        User actor = require(session, Permission.MANAGE_STOCK);
        InventoryCycle stored = storedInventoryCycle(id);
        if (stored.completed()) throw error("Đợt kiểm kê đã hoàn tất.");
        InventoryCycle view = inventoryView(stored);
        if (view.lines().stream().anyMatch(line -> !line.counted())) throw error("Phải đếm và nhập số thực tế cho tất cả mặt hàng trước khi hoàn tất.");
        for (InventoryCountLine line : view.lines()) {
            if (line.countedAt() == null || !YearMonth.from(line.countedAt()).equals(YearMonth.now()))
                throw error("Số đếm của " + line.productId() + " thuộc tháng trước. Vui lòng đếm lại trong tháng này.");
            if (product(line.productId()).stock() != line.expected())
                throw error("Tồn kho đã thay đổi cho " + line.productId() + ". Vui lòng đếm lại mặt hàng này.");
        }
        boolean differences = view.lines().stream().anyMatch(line -> line.difference() != 0);
        if (differences && !confirmedAdjustments) throw error("Cần xác nhận chênh lệch trước khi cập nhật tồn kho.");
        LocalDateTime completedAt = LocalDateTime.now();
        return commit(next -> {
            for (InventoryCountLine line : view.lines()) if (line.difference() != 0) {
                Product current = next.products.get(line.productId());
                next.products.put(current.id(), current.withStock(line.actual()));
                String checkId = next.nextId("KK");
                next.checks.put(checkId, new StockCheck(checkId, completedAt, line.productId(), line.productName(),
                        line.expected(), line.actual(), actor.name(), "Kiểm kê tháng " + view.period() + " / " + id));
            }
            InventoryCycle completed = new InventoryCycle(view.id(), view.period(), view.startedAt(), completedAt,
                    view.startedBy(), actor.name(), view.lines());
            next.inventoryCycles.put(id, completed);
            return completed;
        });
    }

    private User shiftReader(Session session) {
        User actor = user(session);
        if (!actor.role().allows(Permission.SELL) && !actor.role().allows(Permission.REPORTS))
            throw error("Bạn không có quyền xem ca bán hàng.");
        return actor;
    }

    private SalesShift currentRegisterShift() {
        return state.salesShifts.values().stream().filter(shift -> !shift.closed()).findFirst().orElse(null);
    }

    private SalesShift storedShift(Session session, String id) {
        User actor = shiftReader(session);
        SalesShift shift = state.salesShifts.get(id);
        if (shift == null) throw error("Không tìm thấy ca bán hàng.");
        if (!actor.role().allows(Permission.REPORTS) && !shift.employeeId().equals(actor.id()))
            throw error("Bạn chỉ được xem ca bán hàng của mình.");
        return shift;
    }

    public synchronized List<SalesShift> salesShifts(Session session) {
        User actor = shiftReader(session);
        return state.salesShifts.values().stream()
                .filter(shift -> actor.role().allows(Permission.REPORTS) || shift.employeeId().equals(actor.id()))
                .sorted(Comparator.comparing(SalesShift::openedAt).reversed()).map(this::shiftView).toList();
    }

    public synchronized SalesShift activeShift(Session session) {
        User actor = shiftReader(session);
        SalesShift shift = currentRegisterShift();
        return shift != null && shift.employeeId().equals(actor.id()) ? shiftView(shift) : null;
    }

    public synchronized SalesShift salesShift(Session session, String id) {
        return shiftView(storedShift(session, id));
    }

    private ShiftLine openingShiftLine(Product product) {
        return new ShiftLine(product.id(), product.name(), product.category(), product.unit(), product.stock(),
                product.stock(), 0, 0, 0);
    }

    public synchronized SalesShift openShift(Session session, long openingCash) {
        User actor = require(session, Permission.SELL);
        shiftMoney(openingCash, "Tiền đầu ca");
        SalesShift active = currentRegisterShift();
        if (active != null) throw error("Quầy đang có ca chưa chốt của " + active.employeeName() + ". Hãy tiếp tục hoặc chốt ca đó trước.");
        return commit(next -> {
            String id = next.nextId("CA");
            SalesShift shift = new SalesShift(id, actor.id(), actor.name(), LocalDateTime.now(), null,
                    openingCash, null, "", List.of(), next.products.values().stream().map(this::openingShiftLine).toList());
            next.salesShifts.put(id, shift);
            return shift;
        });
    }

    private SalesShift shiftView(SalesShift shift) {
        if (shift.closed()) return shift;
        Map<String, ShiftLine> rows = new LinkedHashMap<>();
        for (ShiftLine line : shift.lines()) rows.put(line.productId(), new ShiftLine(line.productId(), line.productName(),
                line.category(), line.unit(), line.openingStock(), line.remainingStock(), 0, 0, 0));
        for (Product product : state.products.values()) {
            ShiftLine previous = rows.get(product.id());
            rows.put(product.id(), new ShiftLine(product.id(), product.name(), product.category(), product.unit(),
                    previous == null ? 0 : previous.openingStock(), product.stock(), 0, 0, 0));
        }
        for (String invoiceId : shift.invoiceIds()) {
            Invoice invoice = state.invoices.get(invoiceId);
            if (invoice == null) throw error("Thiếu hóa đơn của ca: " + invoiceId);
            long beforePoints = invoice.subtotal() - invoice.promotionDiscount();
            long cumulative = 0, allocated = 0;
            for (SaleLine line : invoice.lines()) {
                cumulative = Math.addExact(cumulative, line.total());
                long nextAllocated = beforePoints == 0 ? 0 : BigInteger.valueOf(cumulative)
                        .multiply(BigInteger.valueOf(invoice.total())).divide(BigInteger.valueOf(beforePoints)).longValueExact();
                long lineRevenue = nextAllocated - allocated;
                allocated = nextAllocated;
                ShiftLine previous = rows.get(line.productId());
                if (previous == null) throw error("Thiếu sản phẩm của ca: " + line.productId());
                rows.put(line.productId(), new ShiftLine(previous.productId(), previous.productName(), previous.category(),
                        previous.unit(), previous.openingStock(), previous.remainingStock(),
                        Math.addExact(previous.soldQuantity(), line.quantity()), Math.addExact(previous.giftQuantity(), line.giftQuantity()),
                        Math.addExact(previous.revenue(), lineRevenue)));
            }
        }
        return new SalesShift(shift.id(), shift.employeeId(), shift.employeeName(), shift.openedAt(), null,
                shift.openingCash(), null, shift.note(), shift.invoiceIds(), List.copyOf(rows.values()));
    }

    private ShiftSummary shiftSummary(SalesShift shift) {
        long sold = 0, gifts = 0, cash = 0, transfer = 0, card = 0;
        for (String id : shift.invoiceIds()) {
            Invoice invoice = state.invoices.get(id);
            if (invoice == null) throw error("Thiếu hóa đơn của ca: " + id);
            for (SaleLine line : invoice.lines()) {
                sold = Math.addExact(sold, line.quantity()); gifts = Math.addExact(gifts, line.giftQuantity());
            }
            switch (invoice.paymentMethod()) {
                case CASH -> cash = Math.addExact(cash, invoice.total());
                case TRANSFER -> transfer = Math.addExact(transfer, invoice.total());
                case CARD -> card = Math.addExact(card, invoice.total());
            }
        }
        long revenue = Math.addExact(Math.addExact(cash, transfer), card);
        long expected = Math.addExact(shift.openingCash(), cash);
        return new ShiftSummary(shift.invoiceIds().size(), sold, gifts, cash, transfer, card, revenue, expected,
                shift.actualCash(), shift.actualCash() == null ? null : Math.subtractExact(shift.actualCash(), expected));
    }

    public synchronized ShiftSummary summaryShift(Session session, String id) {
        return shiftSummary(storedShift(session, id));
    }

    public synchronized ShiftOverview shiftOverview(Session session, LocalDate start, LocalDate end) {
        require(session, Permission.REPORTS);
        if (start != null && end != null && end.isBefore(start)) {
            throw error("Ngày kết thúc phải từ ngày bắt đầu trở đi.");
        }
        List<ShiftReportRow> rows = state.salesShifts.values().stream()
                .filter(shift -> {
                    LocalDate opened = shift.openedAt().toLocalDate();
                    return (start == null || !opened.isBefore(start)) && (end == null || !opened.isAfter(end));
                })
                .sorted(Comparator.comparing(SalesShift::openedAt).thenComparing(SalesShift::id).reversed())
                .map(shift -> new ShiftReportRow(shift, shiftSummary(shift))).toList();
        SalesShift latest = currentRegisterShift();
        if (latest == null) {
            latest = state.salesShifts.values().stream().filter(SalesShift::closed)
                    .max(Comparator.comparing(SalesShift::closedAt).thenComparing(SalesShift::id)).orElse(null);
        }
        if (latest == null) return new ShiftOverview(rows, null);
        for (ShiftReportRow row : rows) {
            if (row.shift().id().equals(latest.id())) return new ShiftOverview(rows, row);
        }
        return new ShiftOverview(rows, new ShiftReportRow(latest, shiftSummary(latest)));
    }

    public synchronized SalesShift closeShift(Session session, String id, long actualCash, String note,
                                               boolean confirmedDifference) {
        User actor = require(session, Permission.SELL);
        SalesShift stored = storedShift(session, id);
        if (!stored.employeeId().equals(actor.id())) throw error("Bạn chỉ được chốt ca của mình.");
        if (stored.closed()) throw error("Ca đã chốt, không thể sửa hoặc chốt lại.");
        Draft pending = state.drafts.get(actor.id());
        if (pending != null && !pending.lines().isEmpty()) throw error("Còn hóa đơn tạm. Hãy thanh toán hoặc hủy hóa đơn trước khi chốt ca.");
        shiftMoney(actualCash, "Tiền đếm thực tế");
        ShiftSummary summary = shiftSummary(stored);
        String reason = optional(note);
        if (actualCash != summary.expectedCash()) {
            if (!confirmedDifference) throw error("Cần xác nhận tiền thừa hoặc thiếu trước khi chốt ca.");
            if (reason.isEmpty()) throw error("Nhập ghi chú giải thích chênh lệch tiền quầy.");
        }
        SalesShift view = shiftView(stored);
        SalesShift closed = new SalesShift(stored.id(), stored.employeeId(), stored.employeeName(), stored.openedAt(),
                LocalDateTime.now(), stored.openingCash(), actualCash, reason, stored.invoiceIds(), view.lines());
        return commit(next -> { next.salesShifts.put(id, closed); return closed; });
    }

    private static void shiftMoney(long value, String label) {
        if (value < 0 || value > MAX_TOTAL) throw error(label + " cần từ 0 đến " + MAX_TOTAL + " đồng.");
    }

    public synchronized List<Invoice> invoices(Session session, LocalDate from, LocalDate to) {
        User user = user(session);
        if (!user.role().allows(Permission.SELL) && !user.role().allows(Permission.REPORTS)) {
            throw error("Bạn không có quyền xem hóa đơn.");
        }
        if (from == null || to == null || from.isAfter(to)) throw error("Khoảng thời gian không hợp lệ.");
        return state.invoices.values().stream()
                .filter(i -> user.role().allows(Permission.REPORTS) || i.employeeId().equals(user.id()))
                .filter(i -> !i.createdAt().toLocalDate().isBefore(from) && !i.createdAt().toLocalDate().isAfter(to))
                .sorted(Comparator.comparing(Invoice::createdAt).reversed()).toList();
    }

    public synchronized List<BestSeller> bestSellers(Session session, LocalDate from, LocalDate to) {
        require(session, Permission.REPORTS);
        Map<String, BestSeller> result = new HashMap<>();
        for (Invoice invoice : invoices(session, from, to)) {
            long invoiceSubtotal = invoice.subtotal() - invoice.promotionDiscount();
            long cumulativeGross = 0;
            long cumulativeNet = 0;
            for (SaleLine line : invoice.lines()) {
                cumulativeGross = Math.addExact(cumulativeGross, line.total());
                // Cumulative rounding conserves the invoice total, even for a one-dong remainder.
                long nextNet = invoice.discount() == 0 ? cumulativeGross : invoiceSubtotal == 0 ? 0
                        : BigInteger.valueOf(cumulativeGross).multiply(BigInteger.valueOf(invoice.total()))
                                .divide(BigInteger.valueOf(invoiceSubtotal)).longValueExact();
                long lineRevenue = nextNet - cumulativeNet;
                cumulativeNet = nextNet;
                BestSeller old = result.getOrDefault(line.productId(),
                        new BestSeller(line.productId(), line.productName(), 0, 0));
                result.put(line.productId(), new BestSeller(line.productId(), line.productName(),
                        Math.addExact(old.quantity(), line.deliveredQuantity()), Math.addExact(old.revenue(), lineRevenue)));
            }
        }
        return result.values().stream().sorted(Comparator.comparingLong(BestSeller::quantity).reversed()
                .thenComparing(BestSeller::productId)).toList();
    }

    private User user(Session session) {
        String id = session == null ? null : sessions.get(session.token());
        User user = id == null ? null : state.users.get(id);
        if (user == null || !user.active()) throw error("Phiên làm việc không hợp lệ hoặc tài khoản đã bị khóa.");
        return user;
    }
    private User require(Session session, Permission permission) {
        User user = user(session);
        if (!user.role().allows(permission)) throw error("Bạn không có quyền thực hiện chức năng này.");
        return user;
    }
    private Product product(String id) {
        Product product = state.products.get(id);
        if (product == null) throw error("Không tìm thấy sản phẩm.");
        return product;
    }
    private <T> T commit(Function<State, T> operation) {
        State next = state.copy();
        T result = operation.apply(next);
        try { store.save(next); }
        catch (IOException ex) { throw new IllegalStateException("Không xác nhận được việc lưu dữ liệu.\n" + ex.getMessage(), ex); }
        state = next;
        return result;
    }
    private static String text(String value, String field) {
        String result = optional(value);
        if (result.isEmpty()) throw error(field + " không được bỏ trống.");
        return result;
    }
    private static String optional(String value) {
        String result = value == null ? "" : value.strip();
        if (result.length() > 200) throw error("Nội dung tối đa 200 ký tự.");
        return result;
    }
    private static String code(String value) {
        String result = text(value, "Mã").toUpperCase(Locale.ROOT);
        if (!result.matches("[A-Z0-9_-]{2,30}")) throw error("Mã gồm 2–30 chữ không dấu, số, gạch dưới hoặc gạch ngang.");
        return result;
    }
    private static String phone(String value) {
        String result = text(value, "Số điện thoại").replaceAll("[\\s.-]", "");
        if (!result.matches("\\+?[0-9]{9,15}")) throw error("Số điện thoại cần có 9–15 chữ số.");
        return result;
    }
    private static void money(long value) {
        if (value < 0 || value > MAX_PRICE) throw error("Đơn giá cần từ 0 đến 1.000.000.000 đồng.");
    }
    private static void quantity(int value, boolean allowZero) {
        if (value < (allowZero ? 0 : 1) || value > MAX_STOCK) {
            throw error("Số lượng cần từ " + (allowZero ? 0 : 1) + " đến " + MAX_STOCK + ".");
        }
    }
    private static IllegalArgumentException error(String message) { return new IllegalArgumentException(message); }

    private static State seed(InitialPassword initialPassword) throws IOException {
        State state = new State();
        seedUser(state, initialPassword, "NV001", "Quản lý mẫu", "admin", Role.MANAGER);
        seedUser(state, initialPassword, "NV002", "Thu ngân mẫu", "banhang", Role.CASHIER);
        seedUser(state, initialPassword, "NV003", "Nhân viên kho mẫu", "kho", Role.WAREHOUSE);
        seedUser(state, initialPassword, "NV004", "Kế toán mẫu", "ketoan", Role.ACCOUNTANT);
        Object[][] products = {
            {"SP001", "Sữa tươi Vinamilk 180ml", "Sữa & đồ uống", "Hộp", 8000L, 120},
            {"SP002", "Mì Hảo Hảo tôm chua cay", "Thực phẩm khô", "Gói", 4500L, 240},
            {"SP003", "Nước suối Lavie 500ml", "Sữa & đồ uống", "Chai", 6000L, 96},
            {"SP004", "Bánh Oreo 133g", "Bánh kẹo", "Gói", 22000L, 48},
            {"SP005", "Dầu ăn Tường An 1L", "Gia vị", "Chai", 52000L, 32},
            {"SP006", "Gạo ST25 túi 5kg", "Thực phẩm khô", "Túi", 165000L, 18},
            {"SP007", "Trứng gà hộp 10 quả", "Thực phẩm tươi", "Hộp", 32000L, 8},
            {"SP008", "Nước rửa chén Sunlight 750g", "Gia dụng", "Chai", 31000L, 36},
            {"SP009", "Cà phê G7 3in1", "Sữa & đồ uống", "Hộp", 58000L, 24},
            {"SP010", "Đường Biên Hòa 1kg", "Gia vị", "Gói", 26000L, 40},
            {"SP011", "Khăn giấy Pulppy", "Gia dụng", "Gói", 18000L, 6},
            {"SP012", "Sữa chua có đường", "Thực phẩm tươi", "Lốc", 28000L, 30},
            {"SP013", "Pepsi 330ml", "Sữa & đồ uống", "Lon", 11000L, 72},
            {"SP014", "Bánh gạo One One", "Bánh kẹo", "Gói", 19000L, 0},
            {"SP015", "Nước mắm Nam Ngư 500ml", "Gia vị", "Chai", 36000L, 28},
            {"SP016", "Kem đánh răng P/S 180g", "Chăm sóc cá nhân", "Tuýp", 34000L, 22}
        };
        for (Object[] row : products) {
            Product product = new Product((String) row[0], (String) row[1], (String) row[2],
                    (String) row[3], (Long) row[4], (Integer) row[5], true);
            state.products.put(product.id(), product);
        }
        for (Product product : SampleProducts.additional()) state.products.put(product.id(), product);
        state.suppliers.put("NCC001", new Supplier("NCC001", "Nhà cung cấp mẫu 01", "0000002001", "Kho mẫu A"));
        state.suppliers.put("NCC002", new Supplier("NCC002", "Nhà cung cấp mẫu 02", "0000002002", "Kho mẫu B"));
        state.suppliers.put("NCC003", new Supplier("NCC003", "Nhà cung cấp mẫu 03", "0000002003", "Kho mẫu C"));
        for (Supplier supplier : SampleSuppliers.all()) state.suppliers.put(supplier.id(), supplier);
        state.customers.put("KH001", new Customer("KH001", "Khách mẫu 01", "0000001001", "Khu vực A"));
        state.customers.put("KH002", new Customer("KH002", "Khách mẫu 02", "0000001002", "Khu vực B"));
        state.customers.put("KH003", new Customer("KH003", "Khách mẫu 03", "0000001003", "Khu vực C"));
        for (int day = 0; day < 4; day++) {
            List<SaleLine> lines = new ArrayList<>();
            for (String productId : List.of("SP001", "SP002", "SP004")) {
                Product product = state.products.get(productId);
                int quantity = day + 2;
                lines.add(new SaleLine(product.id(), product.name(), product.unit(), product.price(), quantity));
                state.products.put(product.id(), product.withStock(product.stock() - quantity));
            }
            String id = state.nextId("HD");
            long total = lines.stream().mapToLong(SaleLine::total).sum();
            state.invoices.put(id, new Invoice(id, LocalDateTime.now().minusDays(day).withHour(9).withMinute(15),
                    "NV002", "Thu ngân mẫu", "KH001", "Khách mẫu 01", lines, PaymentMethod.CASH, total));
        }
        return state;
    }
    private static void seedUser(State state, InitialPassword provider, String id, String name,
                                 String username, Role role) throws IOException {
        char[] password = provider.read(username);
        if (password == null) throw new IOException("Đã hủy khởi tạo tài khoản.");
        try {
            if (password.length < 12 || password.length > 128) {
                throw new IOException("Mật khẩu khởi tạo phải có từ 12 đến 128 ký tự.");
            }
            String salt = Passwords.salt();
            state.users.put(id, new User(id, name, username, salt, Passwords.hash(password, salt), role, true));
        } finally {
            Arrays.fill(password, (char) 0);
        }
    }

    @Override public synchronized void close() throws IOException {
        sessions.clear();
        store.close();
    }
}
