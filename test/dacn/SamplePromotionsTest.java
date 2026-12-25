package dacn;

import dacn.data.DataStore;
import dacn.data.DataStore.State;
import dacn.data.SamplePromotions;
import dacn.data.StateStore;
import dacn.model.Models.*;
import dacn.service.StoreService;
import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/** Additive sample offers use isolated snapshots and never access the user's database. */
public final class SamplePromotionsTest {
    private static int checks;
    private SamplePromotionsTest() { }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("build"));
        Path directory = Files.createTempDirectory(Path.of("build"), "sample-promotions-");
        try (StoreService ignored = TestAccounts.open(directory.resolve("seed"))) { }
        State seed;
        try (DataStore store = new DataStore(directory.resolve("seed"))) { seed = store.load(); }
        catalog(seed);
        State fixture = fixture(seed);
        importAndRollback(directory.resolve("memory"), fixture);
        persistence(directory.resolve("files"), fixture);
        System.out.println("PASS: " + checks + " sample-promotion checks (varied catalog, dates, sane discounts, overlap boundaries, permissions, preservation, idempotency, rollback and restart).");
    }

    private static void catalog(State seed) {
        LocalDate start = LocalDate.of(2026, 11, 21);
        List<Promotion> catalog = SamplePromotions.create(seed.products.values(), start);
        check(catalog.size() == 100, "five offers across twenty categories provide one hundred candidates");
        Map<String, Long> groups = new HashMap<>();
        Set<String> ids = new HashSet<>(), products = new HashSet<>();
        Set<PromotionType> types = EnumSet.noneOf(PromotionType.class);
        boolean valid = true, names = true, amounts = true;
        for (Promotion p : catalog) {
            Product product = seed.products.get(p.productId());
            groups.merge(product.category(), 1L, Long::sum);
            types.add(p.type());
            valid &= ids.add(p.id()) && products.add(p.productId()) && p.id().matches("[A-Z0-9_-]{2,30}")
                    && p.active() && p.buyQuantity() > 0 && p.buyQuantity() <= StoreService.MAX_STOCK
                    && p.startsOn().equals(start) && p.endsOn().equals(start.plusDays(30));
            names &= p.name() != null && !p.name().isBlank() && p.name().length() <= 200;
            amounts &= switch (p.type()) {
                case BUY_X_GET_Y -> p.giftQuantity() > 0 && p.value() == 0;
                case AMOUNT_OFF -> p.giftQuantity() == 0 && p.value() > 0
                        && p.value() < product.price() * p.buyQuantity();
                case PERCENT_OFF -> p.giftQuantity() == 0 && Set.of(5L, 10L, 15L, 20L, 25L).contains(p.value());
            };
        }
        check(groups.size() == 20 && groups.values().stream().allMatch(count -> count == 5), "all twenty categories receive five offers");
        check(types.equals(EnumSet.allOf(PromotionType.class)), "catalog includes gifts, amount off and percentage off");
        check(valid && names, "offers have unique product/code, complete bounded text and a thirty-day endpoint");
        check(amounts, "discounts stay positive and below the group value instead of making a free group");
        check(catalog.stream().anyMatch(p -> p.name().matches(".*[À-ỹĐđ].*")), "visible names use Vietnamese diacritics");
        List<Product> reversed = new ArrayList<>(seed.products.values()); Collections.reverse(reversed);
        check(catalog.equals(SamplePromotions.create(reversed, start)), "candidate selection and ordering are deterministic regardless of source order");
        check(catalog.stream().map(Promotion::id).toList().equals(SamplePromotions.create(seed.products.values(), start.plusMonths(1))
                .stream().map(Promotion::id).toList()), "sample IDs stay stable across import dates");
        rejects(() -> catalog.add(catalog.get(0)), UnsupportedOperationException.class, "catalog is immutable");
        check(SamplePromotions.create(List.of(), start).isEmpty(), "an empty catalog needs no offers");
        List<Product> special = List.of(
                new Product("ZERO", "Hàng hết tồn", "Nhóm thử", "Gói", 1, 0, true),
                new Product("TINY", "Món giá một đồng", "Nhóm thử", "Gói", 1, 1, true),
                new Product("SMALL", "Món giá hai đồng", "Nhóm thử", "Gói", 2, 2, true),
                new Product("FREE", "Giá không", "Nhóm thử", "Gói", 0, 10, true),
                new Product("OFF", "Ngừng bán", "Nhóm thử", "Gói", 10000, 10, false));
        List<Promotion> tiny = SamplePromotions.create(special, start);
        check(tiny.size() == 3 && tiny.stream().anyMatch(p -> p.productId().equals("ZERO"))
                && tiny.stream().noneMatch(p -> p.productId().equals("FREE") || p.productId().equals("OFF")),
                "zero stock remains eligible while free or inactive products are omitted");
        for (Promotion p : tiny) if (p.type() == PromotionType.AMOUNT_OFF) {
            Product product = special.stream().filter(value -> value.id().equals(p.productId())).findFirst().orElseThrow();
            check(p.value() >= 1 && p.value() < product.price() * p.buyQuantity(), "tiny-price amount offer is still a genuine partial reduction");
        }
        List<Promotion> longIds = SamplePromotions.create(List.of(
                new Product("ABCDEFGHIJKLMNOPQRSTUVWXYZ1234", "Tên ".repeat(50), "Nhóm", "Hộp", 5000, 10, true),
                new Product("ABCDEFGHIJKLMNOPQRSTUVWXYZ1235", "Tên ".repeat(50), "Nhóm", "Hộp", 5000, 10, true)), start);
        check(longIds.size() == 2 && longIds.stream().map(Promotion::id).distinct().count() == 2
                && longIds.stream().allMatch(p -> p.id().matches("[A-Z0-9_-]{2,30}") && p.name().length() <= 200),
                "long product codes/names produce distinct SQL-safe sample IDs and bounded names");
    }

    private static State fixture(State seed) {
        State state = seed.copy(); state.promotions.clear();
        List<Promotion> catalog = SamplePromotions.create(state.products.values(), LocalDate.now());
        Promotion first = catalog.get(0), second = catalog.get(1), third = catalog.get(2), fourth = catalog.get(3), fifth = catalog.get(4);
        state.promotions.put("KEEP_OVERLAP", existing("KEEP_OVERLAP", first.productId(), LocalDate.now(), LocalDate.now().plusDays(10), true));
        state.promotions.put(second.id(), existing(second.id(), second.productId(), LocalDate.now(), LocalDate.now().plusDays(30), false));
        state.promotions.put("KEEP_DISABLED", existing("KEEP_DISABLED", third.productId(), LocalDate.now(), LocalDate.now().plusDays(30), false));
        state.promotions.put("KEEP_EXPIRED", existing("KEEP_EXPIRED", fourth.productId(), LocalDate.now().minusDays(30), LocalDate.now().minusDays(1), true));
        state.promotions.put("KEEP_BOUNDARY", existing("KEEP_BOUNDARY", fifth.productId(), LocalDate.now().minusDays(10), LocalDate.now(), true));
        state.products.put("CUSTOM_KEEP", new Product("CUSTOM_KEEP", "Mặt hàng riêng cần giữ", "Nhóm riêng", "Thùng", 12345, 17, false));
        state.customers.put("KH001", state.customers.get("KH001").withPoints(137));
        Product p = state.products.get("SP003");
        state.drafts.put("NV002", new Draft("NV002", "KH001", List.of(new SaleLine(p.id(), p.name(), p.unit(), p.price(), 2))));
        LocalDateTime now = LocalDateTime.now();
        InventoryCountLine count = new InventoryCountLine(p.id(), p.name(), p.category(), p.unit(), p.price(), p.stock(), p.stock(), "Kho", now, "Giữ số đếm");
        state.inventoryCycles.put("DK_KEEP", new InventoryCycle("DK_KEEP", LocalDate.now().toString().substring(0, 7), now, null, "Kho", "", List.of(count)));
        ShiftLine line = new ShiftLine(p.id(), p.name(), p.category(), p.unit(), p.stock(), p.stock(), 0, 0, 0);
        state.salesShifts.put("CA_KEEP", new SalesShift("CA_KEEP", "NV002", "Thu ngân", now, null, 125000, null, "Giữ ca đang mở", List.of(), List.of(line)));
        state.sequence = 7654321;
        return state;
    }

    private static Promotion existing(String id, String productId, LocalDate from, LocalDate to, boolean enabled) {
        return new Promotion(id, "Khuyến mãi do người dùng thiết lập " + id, productId, PromotionType.PERCENT_OFF, 2, 0, 13, from, to, enabled);
    }

    private static void importAndRollback(Path directory, State fixture) throws Exception {
        ControlledStore store = new ControlledStore(directory, fixture);
        try (StoreService service = TestAccounts.open(store)) {
            Session manager = login(service, "admin");
            check(store.attempts == 0, "loading a store does not silently install offers");
            for (String role : List.of("banhang", "kho", "ketoan")) {
                Session session = login(service, role);
                rejects(() -> service.addSamplePromotions(session), IllegalArgumentException.class, "sample import requires manager permission");
            }
            rejects(() -> service.addSamplePromotions(null), IllegalArgumentException.class, "missing session cannot import");
            rejects(() -> service.addSamplePromotions(new Session("forged")), IllegalArgumentException.class, "forged session cannot import");
            check(store.attempts == 0 && same(store.persisted, fixture), "denied imports leave storage and all state unchanged");
            store.fail = true;
            rejects(() -> service.addSamplePromotions(manager), IllegalStateException.class, "one failed save rejects the complete offer batch");
            check(store.attempts == 1 && same(store.persisted, fixture)
                    && new HashSet<>(service.promotions(manager)).equals(new HashSet<>(fixture.promotions.values())),
                    "failed save publishes no partial promotions in memory or disk");
            int added = service.addSamplePromotions(manager);
            check(added == 97 && store.attempts == 2, "one transaction adds ninety-seven nonconflicting offers");
            preserved(fixture, store.persisted);
            List<Promotion> candidates = SamplePromotions.create(fixture.products.values(), LocalDate.now());
            check(!store.persisted.promotions.containsKey(candidates.get(0).id())
                    && !store.persisted.promotions.containsKey(candidates.get(4).id()), "overlap and inclusive end-date boundary are skipped");
            check(store.persisted.promotions.get(candidates.get(1).id()).equals(fixture.promotions.get(candidates.get(1).id())),
                    "a same-code existing disabled offer is preserved instead of overwritten");
            check(store.persisted.promotions.containsKey(candidates.get(2).id()) && store.persisted.promotions.containsKey(candidates.get(3).id()),
                    "disabled or previously expired offers do not prevent a new different-code program");
            checkNoOverlap(service.promotions(manager));
            State completed = store.persisted.copy();
            check(service.addSamplePromotions(manager) == 0 && service.addSamplePromotions(manager) == 0
                    && store.attempts == 2 && same(completed, store.persisted), "unchanged repeated imports neither duplicate nor save again");
        }
    }

    private static void persistence(Path directory, State fixture) throws Exception {
        try (DataStore store = new DataStore(directory)) { store.save(fixture); }
        State completed;
        try (StoreService service = TestAccounts.open(directory)) {
            Session manager = login(service, "admin");
            check(service.addSamplePromotions(manager) == 97, "explicit file-store import saves eligible sample offers");
            byte[] before = Files.readAllBytes(directory.resolve("minimart.dat"));
            check(service.addSamplePromotions(manager) == 0 && Arrays.equals(before, Files.readAllBytes(directory.resolve("minimart.dat"))),
                    "an idempotent import leaves the persisted file bytes unchanged");
        }
        try (DataStore store = new DataStore(directory)) { completed = store.load(); preserved(fixture, completed); }
        try (StoreService service = TestAccounts.open(directory)) {
            Session manager = login(service, "admin"), cashier = login(service, "banhang");
            check(service.promotions(manager).size() == completed.promotions.size() && service.addSamplePromotions(manager) == 0,
                    "all sample offers survive file restart with no reimport");
            check(service.activeShift(cashier).id().equals("CA_KEEP") && service.inventoryCycles(manager).size() == 1,
                    "open sales shift and monthly inventory progress survive import/restart");
        }
        try (DataStore store = new DataStore(directory)) { check(same(completed, store.load()), "reopening leaves every persisted map intact"); }
    }

    private static void preserved(State before, State after) {
        check(unrelated(before, after), "catalog, stock, points, users, sales, drafts, receipts, counts, inventory cycles, shifts and ID sequence remain exact");
        check(before.promotions.entrySet().stream().allMatch(entry -> entry.getValue().equals(after.promotions.get(entry.getKey()))),
                "every previously configured promotion remains exact");
    }

    private static void checkNoOverlap(List<Promotion> offers) {
        boolean valid = true;
        for (int i = 0; i < offers.size(); i++) for (int j = i + 1; j < offers.size(); j++) {
            Promotion a = offers.get(i), b = offers.get(j);
            if (a.active() && b.active() && a.productId().equals(b.productId())
                    && !a.endsOn().isBefore(b.startsOn()) && !b.endsOn().isBefore(a.startsOn())) valid = false;
        }
        check(valid, "the resulting enabled programs have no overlapping inclusive range for any product");
    }

    private static boolean unrelated(State a, State b) {
        return a.sequence == b.sequence && a.products.equals(b.products) && a.customers.equals(b.customers)
                && a.suppliers.equals(b.suppliers) && a.users.equals(b.users) && a.drafts.equals(b.drafts)
                && a.invoices.equals(b.invoices) && a.receipts.equals(b.receipts) && a.checks.equals(b.checks)
                && a.inventoryCycles.equals(b.inventoryCycles) && a.salesShifts.equals(b.salesShifts);
    }
    private static boolean same(State a, State b) { return unrelated(a, b) && a.promotions.equals(b.promotions); }
    private static Session login(StoreService service, String user) { return service.login(user, TestAccounts.password()); }
    private static void check(boolean condition, String description) { if (!condition) throw new AssertionError(description); checks++; }
    private static void rejects(Runnable action, Class<? extends RuntimeException> expected, String description) {
        try { action.run(); } catch (RuntimeException ex) { if (expected.isInstance(ex)) { checks++; return; } throw ex; }
        throw new AssertionError("Expected rejection: " + description);
    }
    private static final class ControlledStore implements StateStore {
        private final Path directory;
        private State persisted;
        private int attempts;
        private boolean fail;
        ControlledStore(Path directory, State state) { this.directory = directory; persisted = state.copy(); }
        public State load() { return persisted.copy(); }
        public void save(State state) throws IOException { attempts++; if (fail) { fail = false; throw new IOException("test rollback"); } persisted = state.copy(); }
        public Path directory() { return directory; }
        public String description() { return "Isolated sample-promotion fixture"; }
        public void close() { }
    }
}
