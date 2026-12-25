package dacn;

import dacn.data.DataStore;
import dacn.data.DataStore.State;
import dacn.data.StateStore;
import dacn.model.Models.*;
import dacn.service.StoreService;
import dacn.ui.InvoiceDialog;
import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;

/** Promotion business regressions with isolated storage, including failure before commit. */
public final class PromotionServiceTest {
    private static final LocalDate TODAY = LocalDate.now();
    private static final LocalDate FIRST = LocalDate.of(2000, 1, 1);
    private static final LocalDate LAST = LocalDate.of(2100, 1, 1);
    private static int checks;

    private PromotionServiceTest() { }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("build"));
        Path directory = Files.createTempDirectory(Path.of("build"), "promotion-test-");
        ControlledStore bootstrap = new ControlledStore(directory, null);
        try (StoreService seeded = TestAccounts.open(bootstrap)) { /* isolated seed */ }
        State seed = bootstrap.persisted.copy();
        seed.invoices.clear();
        seed.drafts.clear();
        seed.promotions.clear();
        seed.customers.put("KH001", seed.customers.get("KH001").withPoints(100));
        legacyModelContract();
        giftsAndLoyalty(seed, directory);
        groupedDiscounts(seed, directory);
        periodsAndValidation(seed, directory);
        currentDraftAndPhysicalStock(seed, directory);
        rollbackAndRetry(seed, directory);
        historicalPersistence(seed, directory.resolve("file-store"));
        System.out.println("PASS: " + checks + " promotion checks (gifts, grouped discounts, rounding, dates, "
                + "permissions, physical stock, loyalty, rollback, reports, history, file persistence).");
    }

    private static void legacyModelContract() {
        SaleLine old = new SaleLine("SP_OLD", "Hàng cũ", "Hộp", 12_345, 2);
        check(old.quantity() == 2 && old.giftQuantity() == 0 && old.deliveredQuantity() == 2,
                "old sale-line constructor retains paid quantity with no gifts");
        check(old.grossTotal() == 24_690 && old.promotionDiscount() == 0 && old.total() == 24_690,
                "old sale-line constructor retains original totals");
        CheckoutQuote quote = new CheckoutQuote(100, 0, 100, 0, 0, 0, 0);
        check(quote.promotionDiscount() == 0 && quote.lines().isEmpty(),
                "old checkout-quote constructor defaults new promotion fields");
    }

    private static void giftsAndLoyalty(State seed, Path directory) throws Exception {
        try (Fixture f = new Fixture(seed, directory)) {
            f.product("PM_GIFT", 10_000, 50);
            f.promotion(offer("KM_GIFT", "Mua hai tặng một", "PM_GIFT", PromotionType.BUY_X_GET_Y, 2, 1, 0));
            f.service.addToDraft(f.cashier, "PM_GIFT", 2);
            checkLine(line(f, "PM_GIFT"), 2, 1, 3, 30_000, 10_000, 20_000, "two paid items receive one gift");
            CheckoutQuote quote = f.service.quoteCheckout(f.cashier, "KH001", 50);
            check(quote.subtotal() == 30_000 && quote.promotionDiscount() == 10_000
                    && quote.discount() == 5_000 && quote.total() == 15_000,
                    "gift discount and loyalty redemption remain separate");
            check(quote.pointsEarned() == 1 && quote.pointsBefore() == 100 && quote.pointsAfter() == 51,
                    "loyalty earns only on amount remaining after both discounts");
            check(quote.lines().equals(f.service.draft(f.cashier).lines()), "quote snapshots the priced promotion lines");
            try {
                quote.lines().add(quote.lines().get(0));
                throw new AssertionError("quote lines must be immutable");
            } catch (UnsupportedOperationException expected) { checks++; }
            f.service.addToDraft(f.cashier, "PM_GIFT", 2);
            checkLine(line(f, "PM_GIFT"), 4, 2, 6, 60_000, 20_000, 40_000, "gift groups repeat");
            f.service.addToDraft(f.cashier, "PM_GIFT", 1);
            checkLine(line(f, "PM_GIFT"), 5, 2, 7, 70_000, 20_000, 50_000,
                    "paid leftovers do not create a partial gift group");
            f.service.discardDraft(f.cashier);
            f.service.addToDraft(f.cashier, "PM_GIFT", 2);
            Invoice invoice = f.service.checkout(f.cashier, "KH001", PaymentMethod.CASH, 20_000, true, 50);
            check(invoice.subtotal() == 30_000 && invoice.promotionDiscount() == 10_000
                    && invoice.discount() == 5_000 && invoice.total() == 15_000 && invoice.change() == 5_000,
                    "invoice records gross, promotion, loyalty, net and change correctly");
            check(stock(f, "PM_GIFT") == 47 && balance(f) == 51 && f.service.draft(f.cashier).lines().isEmpty(),
                    "checkout deducts paid and gifted physical stock and commits points once");
            check(f.service.bestSellers(f.manager, FIRST, LAST).stream()
                    .filter(b -> b.productId().equals("PM_GIFT")).mapToLong(BestSeller::revenue).sum() == 15_000,
                    "promotion and loyalty discounts both reduce reported revenue");

            f.product("PM_HUNDRED", 1_000, 300);
            f.promotion(offer("KM_HUNDRED", "Mua một trăm tặng một", "PM_HUNDRED",
                    PromotionType.BUY_X_GET_Y, 100, 1, 0));
            f.service.addToDraft(f.cashier, "PM_HUNDRED", 99);
            checkLine(line(f, "PM_HUNDRED"), 99, 0, 99, 99_000, 0, 99_000,
                    "buy-100 offer grants no gift before threshold");
            f.service.addToDraft(f.cashier, "PM_HUNDRED", 1);
            checkLine(line(f, "PM_HUNDRED"), 100, 1, 101, 101_000, 1_000, 100_000,
                    "buy-100 offer grants gift exactly at threshold");
        }
    }

    private static void groupedDiscounts(State seed, Path directory) throws Exception {
        try (Fixture f = new Fixture(seed, directory)) {
            f.product("PM_AMOUNT", 12_000, 100);
            f.product("PM_PERCENT", 101, 100);
            f.product("PM_CAP", 10_000, 100);
            f.promotion(offer("KM_AMOUNT", "Mua ba giảm hai mươi lăm nghìn", "PM_AMOUNT",
                    PromotionType.AMOUNT_OFF, 3, 0, 25_000));
            f.promotion(offer("KM_PERCENT", "Mua ba giảm ba mươi ba phần trăm", "PM_PERCENT",
                    PromotionType.PERCENT_OFF, 3, 0, 33));
            f.promotion(offer("KM_CAP", "Giảm tối đa trong mỗi nhóm", "PM_CAP",
                    PromotionType.AMOUNT_OFF, 3, 0, StoreService.MAX_TOTAL));
            f.service.addToDraft(f.cashier, "PM_AMOUNT", 7);
            f.service.addToDraft(f.cashier, "PM_PERCENT", 7);
            f.service.addToDraft(f.cashier, "PM_CAP", 4);
            checkLine(line(f, "PM_AMOUNT"), 7, 0, 7, 84_000, 50_000, 34_000,
                    "fixed reduction repeats for full groups and leaves remainder at normal price");
            checkLine(line(f, "PM_PERCENT"), 7, 0, 7, 707, 198, 509,
                    "percentage rounds down each full group before repeating");
            checkLine(line(f, "PM_CAP"), 4, 0, 4, 40_000, 30_000, 10_000,
                    "huge fixed reduction is capped per group and does not discount leftovers");
            CheckoutQuote quote = f.service.quoteCheckout(f.cashier, "KH001", 100);
            check(quote.subtotal() == 124_707 && quote.promotionDiscount() == 80_198
                    && quote.discount() == 10_000 && quote.total() == 34_509 && quote.pointsEarned() == 3,
                    "mixed promotion bill stacks loyalty on exact promotion-adjusted total");
            Invoice invoice = f.service.checkout(f.cashier, "", PaymentMethod.TRANSFER, 0, true, 0);
            check(invoice.total() == 44_509 && invoice.received() == 44_509 && invoice.change() == 0,
                    "electronic payment charges exact combined promotional net");
            String receipt = InvoiceDialog.receiptText(invoice);
            check(receipt.contains("Tiền hàng: 124.707 đ") && receipt.contains("Giảm trực tiếp: -80.198 đ")
                    && receipt.contains("TỔNG THANH TOÁN: 44.509 đ") && !receipt.contains("Tặng "),
                    "receipt shows direct discounts in the payment calculation");
            check(f.service.bestSellers(f.manager, FIRST, LAST).stream().mapToLong(BestSeller::revenue).sum() == 44_509,
                    "mixed promotion revenue conserves invoice net total");

            f.product("PM_FREE", 20, 100);
            f.promotion(offer("KM_FREE", "Giảm một trăm phần trăm", "PM_FREE",
                    PromotionType.PERCENT_OFF, 1, 0, 100));
            f.service.addToDraft(f.cashier, "PM_FREE", 3);
            CheckoutQuote free = f.service.quoteCheckout(f.cashier, "KH001", 0);
            check(free.subtotal() == 60 && free.promotionDiscount() == 60 && free.total() == 0
                    && free.pointsEarned() == 0 && free.pointsAfter() == 100,
                    "full percentage discount produces zero net and no points");
            fails(() -> f.service.quoteCheckout(f.cashier, "KH001", 1),
                    "points cannot redeem the amount already removed by promotion");
            Invoice noCash = f.service.checkout(f.cashier, "KH001", PaymentMethod.CASH, 0, true, 0);
            check(noCash.total() == 0 && noCash.pointsEarned() == 0 && stock(f, "PM_FREE") == 97,
                    "free promotion checkout still deducts physical stock without awarding points");
        }
    }

    private static void periodsAndValidation(State seed, Path directory) throws Exception {
        try (Fixture f = new Fixture(seed, directory)) {
            f.product("PM_WINDOW", 10_000, 100);
            Promotion first = dated("KM_FIRST", "Đợt đầu", "PM_WINDOW", TODAY, TODAY.plusDays(2), true);
            f.promotion(first);
            fails(() -> f.promotion(dated("KM_TOUCH", "Trùng ngày cuối", "PM_WINDOW",
                    TODAY.plusDays(2), TODAY.plusDays(4), true)), "active intervals overlap on inclusive endpoint");
            f.promotion(dated("KM_NEXT", "Đợt kế tiếp", "PM_WINDOW", TODAY.plusDays(3), TODAY.plusDays(5), true));
            f.promotion(dated("KM_PRIOR", "Đợt trước", "PM_WINDOW", TODAY.minusDays(3), TODAY.minusDays(1), true));
            f.promotion(dated("KM_DORMANT", "Chưa kích hoạt", "PM_WINDOW", TODAY, TODAY.plusDays(1), false));
            fails(() -> f.service.setPromotionActive(f.manager, "KM_DORMANT", true),
                    "enabling inactive promotion rechecks date overlap");
            Promotion renamed = new Promotion(first.id(), "Đợt đầu đổi tên", first.productId(), first.type(),
                    first.buyQuantity(), first.giftQuantity(), first.value(), first.startsOn(), first.endsOn(), true);
            f.service.savePromotion(f.manager, renamed, false);
            check(f.service.promotions(f.manager).contains(renamed), "editing same promotion excludes itself from overlap check");
            fails(() -> f.service.savePromotion(f.manager, first, true), "duplicate promotion code");
            fails(() -> f.service.savePromotion(f.manager, dated("KM_MISSING", "Không có", "PM_WINDOW",
                    TODAY, TODAY, false), false), "editing missing promotion");
            fails(() -> f.service.setPromotionActive(f.manager, "KM_MISSING", false), "toggling missing promotion");
            f.service.setPromotionActive(f.manager, first.id(), false);
            f.service.setPromotionActive(f.manager, "KM_DORMANT", true);
            fails(() -> f.service.setPromotionActive(f.manager, first.id(), true), "reactivating an overlapping promotion");
            check(f.service.promotions(f.cashier).size() == f.service.promotions(f.manager).size()
                    && f.service.promotions(f.warehouse).size() == f.service.promotions(f.manager).size(),
                    "cashier and warehouse can read promotions");
            fails(() -> f.service.promotions(f.accountant), "accountant cannot read product promotions");
            fails(() -> f.service.promotions(new Session("forged-token")), "forged session cannot read promotions");
            State beforeDenied = f.store.persisted.copy();
            int deniedWrites = f.store.saveAttempts;
            for (Session denied : List.of(f.cashier, f.warehouse, f.accountant)) {
                fails(() -> f.service.savePromotion(denied, dated("KM_DENIED", "Không có quyền", "PM_WINDOW",
                        TODAY, TODAY, false), true), "only manager can save promotions");
                fails(() -> f.service.setPromotionActive(denied, "KM_DORMANT", false),
                        "only manager can toggle promotions");
            }
            check(f.store.saveAttempts == deniedWrites && sameState(f.store.persisted, beforeDenied),
                    "permission failures do not write or mutate any state");

            List<Promotion> invalid = List.of(
                    raw("!", "Tên", "PM_WINDOW", PromotionType.AMOUNT_OFF, 1, 0, 1, TODAY, TODAY),
                    raw("KM_EMPTY", " ", "PM_WINDOW", PromotionType.AMOUNT_OFF, 1, 0, 1, TODAY, TODAY),
                    raw("KM_PRODUCT", "Tên", "MISSING", PromotionType.AMOUNT_OFF, 1, 0, 1, TODAY, TODAY),
                    raw("KM_TYPE", "Tên", "PM_WINDOW", null, 1, 0, 1, TODAY, TODAY),
                    raw("KM_ZERO", "Tên", "PM_WINDOW", PromotionType.AMOUNT_OFF, 0, 0, 1, TODAY, TODAY),
                    raw("KM_NEG", "Tên", "PM_WINDOW", PromotionType.AMOUNT_OFF, -1, 0, 1, TODAY, TODAY),
                    raw("KM_BIG", "Tên", "PM_WINDOW", PromotionType.AMOUNT_OFF, StoreService.MAX_STOCK + 1, 0, 1, TODAY, TODAY),
                    raw("KM_NO_GIFT", "Tên", "PM_WINDOW", PromotionType.BUY_X_GET_Y, 2, 0, 0, TODAY, TODAY),
                    raw("KM_BIG_GIFT", "Tên", "PM_WINDOW", PromotionType.BUY_X_GET_Y, 2, StoreService.MAX_STOCK + 1, 0, TODAY, TODAY),
                    raw("KM_GIFT_VALUE", "Tên", "PM_WINDOW", PromotionType.BUY_X_GET_Y, 2, 1, 1, TODAY, TODAY),
                    raw("KM_EXTRA_GIFT", "Tên", "PM_WINDOW", PromotionType.AMOUNT_OFF, 1, 1, 1, TODAY, TODAY),
                    raw("KM_NO_AMOUNT", "Tên", "PM_WINDOW", PromotionType.AMOUNT_OFF, 1, 0, 0, TODAY, TODAY),
                    raw("KM_NEG_AMOUNT", "Tên", "PM_WINDOW", PromotionType.AMOUNT_OFF, 1, 0, -1, TODAY, TODAY),
                    raw("KM_BIG_AMOUNT", "Tên", "PM_WINDOW", PromotionType.AMOUNT_OFF, 1, 0, StoreService.MAX_TOTAL + 1, TODAY, TODAY),
                    raw("KM_NO_PERCENT", "Tên", "PM_WINDOW", PromotionType.PERCENT_OFF, 1, 0, 0, TODAY, TODAY),
                    raw("KM_BIG_PERCENT", "Tên", "PM_WINDOW", PromotionType.PERCENT_OFF, 1, 0, 101, TODAY, TODAY),
                    raw("KM_REVERSED", "Tên", "PM_WINDOW", PromotionType.AMOUNT_OFF, 1, 0, 1, TODAY.plusDays(1), TODAY),
                    raw("KM_NULL_START", "Tên", "PM_WINDOW", PromotionType.AMOUNT_OFF, 1, 0, 1, null, TODAY),
                    raw("KM_NULL_END", "Tên", "PM_WINDOW", PromotionType.AMOUNT_OFF, 1, 0, 1, TODAY, null),
                    raw("KM_YEAR_LOW", "Tên", "PM_WINDOW", PromotionType.AMOUNT_OFF, 1, 0, 1,
                            LocalDate.of(999, 1, 1), TODAY),
                    raw("KM_YEAR_HIGH", "Tên", "PM_WINDOW", PromotionType.AMOUNT_OFF, 1, 0, 1,
                            TODAY, LocalDate.of(10_000, 1, 1)));
            int writesBefore = f.store.saveAttempts;
            State beforeInvalid = f.store.persisted.copy();
            for (Promotion promotion : invalid) fails(() -> f.service.savePromotion(f.manager, promotion, true),
                    "invalid promotion rejected: " + promotion.id());
            check(f.store.saveAttempts == writesBefore && sameState(f.store.persisted, beforeInvalid),
                    "invalid configurations leave saved promotions and all other state unchanged");

            String[] ids = { "PM_START", "PM_END", "PM_FUTURE", "PM_PAST", "PM_DISABLED" };
            for (String id : ids) f.product(id, 10_000, 10);
            f.promotion(dated("KM_START", "Bắt đầu hôm nay", ids[0], TODAY, TODAY.plusDays(5), true));
            f.promotion(dated("KM_END", "Kết thúc hôm nay", ids[1], TODAY.minusDays(5), TODAY, true));
            f.promotion(dated("KM_FUTURE", "Ngày mai", ids[2], TODAY.plusDays(1), TODAY.plusDays(5), true));
            f.promotion(dated("KM_PAST", "Đã hết hạn", ids[3], TODAY.minusDays(5), TODAY.minusDays(1), true));
            f.promotion(dated("KM_DISABLED", "Tạm dừng", ids[4], TODAY, TODAY, false));
            for (String id : ids) f.service.addToDraft(f.cashier, id, 1);
            check(line(f, ids[0]).promotionDiscount() == 500 && line(f, ids[1]).promotionDiscount() == 500,
                    "promotion start and end dates include today");
            check(line(f, ids[2]).promotionDiscount() == 0 && line(f, ids[3]).promotionDiscount() == 0
                    && line(f, ids[4]).promotionDiscount() == 0, "future, expired and inactive offers do not apply");
        }
    }

    private static void currentDraftAndPhysicalStock(State seed, Path directory) throws Exception {
        try (Fixture f = new Fixture(seed, directory)) {
            f.product("PM_PRICE", 10_000, 100);
            f.service.addToDraft(f.cashier, "PM_PRICE", 2);
            f.promotion(offer("KM_PRICE", "Giảm hiện tại", "PM_PRICE", PromotionType.AMOUNT_OFF, 2, 0, 5_000));
            check(line(f, "PM_PRICE").total() == 15_000, "existing draft uses newly configured promotion");
            f.productUpdate("PM_PRICE", 20_000, 100);
            check(line(f, "PM_PRICE").price() == 10_000 && line(f, "PM_PRICE").total() == 15_000,
                    "promotion recalculation uses captured unit price despite current product price changes");
            Promotion changed = offer("KM_PRICE", "Giảm mới", "PM_PRICE", PromotionType.AMOUNT_OFF, 2, 0, 10_000);
            f.service.savePromotion(f.manager, changed, false);
            int writes = f.store.saveAttempts;
            check(line(f, "PM_PRICE").total() == 10_000
                    && line(f, "PM_PRICE").promotionName().equals("Giảm mới"),
                    "editing promotion immediately reprices open draft with current description");
            f.service.quoteCheckout(f.cashier, "KH001", 0);
            check(f.store.saveAttempts == writes, "draft and quote promotion recalculation are read-only");
            f.service.setPromotionActive(f.manager, changed.id(), false);
            check(line(f, "PM_PRICE").total() == 20_000 && line(f, "PM_PRICE").promotionDiscount() == 0,
                    "disabling offer removes discount from existing draft");
            f.service.setPromotionActive(f.manager, changed.id(), true);
            check(line(f, "PM_PRICE").total() == 10_000, "reenabling offer restores existing draft reduction");
            f.service.discardDraft(f.cashier);

            f.product("PM_LIMIT", 5_000, 2);
            Promotion gift = offer("KM_LIMIT", "Tặng nhưng phải đủ kho", "PM_LIMIT", PromotionType.BUY_X_GET_Y, 2, 1, 0);
            f.promotion(gift);
            Draft empty = f.service.draft(f.cashier);
            fails(() -> f.service.addToDraft(f.cashier, "PM_LIMIT", 2), "gift stock must be available while adding to cart");
            check(f.service.draft(f.cashier).equals(empty) && stock(f, "PM_LIMIT") == 2,
                    "rejected physical stock reservation preserves draft and inventory");
            f.service.setPromotionActive(f.manager, gift.id(), false);
            f.service.addToDraft(f.cashier, "PM_LIMIT", 2);
            f.service.setPromotionActive(f.manager, gift.id(), true);
            Snapshot before = snapshot(f);
            fails(() -> f.service.checkout(f.cashier, "KH001", PaymentMethod.CASH, 10_000, true, 0),
                    "checkout revalidates stock when a new gift is applied to old draft");
            check(snapshot(f).equals(before), "gift stock shortage rolls back invoice, balances and exact repriced draft");
            f.productUpdate("PM_LIMIT", 5_000, 3);
            Invoice complete = f.service.checkout(f.cashier, "KH001", PaymentMethod.CASH, 10_000, true, 0);
            check(stock(f, "PM_LIMIT") == 0 && complete.lines().get(0).deliveredQuantity() == 3,
                    "restocked retry deducts all three delivered units exactly once");

            f.product("PM_PHYSICAL_MAX", 1, StoreService.MAX_STOCK);
            f.promotion(offer("KM_PHYSICAL_MAX", "Giới hạn lượng giao", "PM_PHYSICAL_MAX",
                    PromotionType.BUY_X_GET_Y, 1, StoreService.MAX_STOCK, 0));
            fails(() -> f.service.addToDraft(f.cashier, "PM_PHYSICAL_MAX", StoreService.MAX_STOCK),
                    "gift arithmetic exceeding physical quantity limit is rejected safely");
            check(f.service.draft(f.cashier).lines().isEmpty(), "oversized gift calculation leaves cart empty");

            f.product("PM_RECOVER_REMOVE", 100, StoreService.MAX_STOCK);
            f.product("PM_RECOVER_CANCEL", 100, StoreService.MAX_STOCK);
            f.service.addToDraft(f.cashier, "PM_RECOVER_REMOVE", 100);
            f.service.addToDraft(f.cashier, "PM_RECOVER_CANCEL", 100);
            f.promotion(offer("KM_RECOVER_REMOVE", "Quà vượt giới hạn sau khi lập hóa đơn", "PM_RECOVER_REMOVE",
                    PromotionType.BUY_X_GET_Y, 1, StoreService.MAX_STOCK, 0));
            f.promotion(offer("KM_RECOVER_CANCEL", "Quà quá lớn cho dòng thứ hai", "PM_RECOVER_CANCEL",
                    PromotionType.BUY_X_GET_Y, 1, StoreService.MAX_STOCK, 0));
            Draft recoverable = f.service.draft(f.cashier);
            check(recoverable.lines().size() == 2 && recoverable.lines().stream()
                    .allMatch(l -> l.quantity() == 100 && l.giftQuantity() == 0 && l.deliveredQuantity() == 100),
                    "cart remains readable using base lines after newly activated gift rule exceeds physical limit");
            Snapshot recoverBefore = snapshot(f);
            int writesBefore = f.store.saveAttempts;
            fails(() -> f.service.quoteCheckout(f.cashier, "KH001", 0), "unsafe existing gift rule blocks checkout quote");
            fails(() -> f.service.checkout(f.cashier, "KH001", PaymentMethod.CASH, 20_000, true, 0),
                    "unsafe existing gift rule blocks payment");
            check(f.store.saveAttempts == writesBefore && snapshot(f).equals(recoverBefore),
                    "unsafe gift-rule failures do not charge, change points, consume stock or rewrite cart");
            f.service.removeFromDraft(f.cashier, "PM_RECOVER_REMOVE");
            check(f.service.draft(f.cashier).lines().size() == 1
                    && f.service.draft(f.cashier).lines().get(0).productId().equals("PM_RECOVER_CANCEL"),
                    "cashier can remove a line even while current gift rule is unsafe");
            f.service.discardDraft(f.cashier);
            check(f.service.draft(f.cashier).lines().isEmpty() && balance(f) == recoverBefore.customers().stream()
                    .filter(c -> c.id().equals("KH001")).findFirst().orElseThrow().points(),
                    "cashier can discard remaining unsafe draft without charging or changing points");
        }
    }

    private static void rollbackAndRetry(State seed, Path directory) throws Exception {
        try (Fixture f = new Fixture(seed, directory)) {
            f.product("PM_TX", 10_000, 50);
            f.promotion(offer("KM_TX", "Giao dịch có quà", "PM_TX", PromotionType.BUY_X_GET_Y, 2, 1, 0));
            f.service.addToDraft(f.cashier, "PM_TX", 2);
            Snapshot before = snapshot(f);
            State committed = f.store.persisted.copy();
            f.store.failNextSave = true;
            fails(() -> f.service.setPromotionActive(f.manager, "KM_TX", false), "failed promotion edit cannot publish new state");
            check(snapshot(f).equals(before) && sameState(f.store.persisted, committed),
                    "failed promotion write preserves active offer and repriced draft exactly");
            int writes = f.store.saveAttempts;
            CheckoutQuote quote = f.service.quoteCheckout(f.cashier, "KH001", 50);
            fails(() -> f.service.checkout(f.cashier, "KH001", PaymentMethod.CASH, 14_999, true, 50),
                    "insufficient cash uses promotion-and-points net");
            fails(() -> f.service.checkout(f.cashier, "KH001", PaymentMethod.TRANSFER, 0, false, 50),
                    "failed gateway does not consume gifts or member points");
            check(f.store.saveAttempts == writes && snapshot(f).equals(before), "invalid payments do not write state");
            f.store.failNextSave = true;
            fails(() -> f.service.checkout(f.cashier, "KH001", PaymentMethod.TRANSFER, 0, true, 50),
                    "database-like transaction failure rejects complete promotion checkout");
            check(f.store.saveAttempts == writes + 1 && sameState(f.store.persisted, committed)
                    && snapshot(f).equals(before), "save failure rolls back gifts, stock, invoice, sequence, points and draft");
            check(f.service.quoteCheckout(f.cashier, "KH001", 50).equals(quote), "retry keeps same promotion quote");
            Invoice invoice = f.service.checkout(f.cashier, "KH001", PaymentMethod.TRANSFER, 0, true, 50);
            check(invoice.id().equals("HD" + String.format("%06d", committed.sequence + 1))
                    && invoice.total() == 15_000 && invoice.pointsEarned() == 1,
                    "retry creates one invoice using original transaction sequence and net");
            check(stock(f, "PM_TX") == 47 && balance(f) == 51 && f.service.invoices(f.manager, FIRST, LAST).size() == 1,
                    "retry deducts three units and changes customer balance exactly once");
            fails(() -> f.service.checkout(f.cashier, "KH001", PaymentMethod.TRANSFER, 0, true, 50),
                    "repeat request after committed checkout cannot consume points twice");
            check(f.store.saveAttempts == writes + 2 && balance(f) == 51, "duplicate request causes no extra state write");
        }
    }

    private static void historicalPersistence(State seed, Path directory) throws Exception {
        try (DataStore store = new DataStore(directory)) { store.save(seed); }
        Invoice paid;
        String receipt;
        Promotion revised;
        try (StoreService service = TestAccounts.open(directory)) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            service.saveProduct(manager, new Product("PM_HISTORY", "Hàng lưu lịch sử", "Test", "Hộp", 22_000, 20, true), true);
            service.savePromotion(manager, offer("KM_HISTORY", "Mua hai tặng một bản gốc", "PM_HISTORY",
                    PromotionType.BUY_X_GET_Y, 2, 1, 0), true);
            service.addToDraft(cashier, "PM_HISTORY", 2);
            paid = service.checkout(cashier, "KH001", PaymentMethod.CASH, 50_000, true, 0);
            check(paid.subtotal() == 66_000 && paid.promotionDiscount() == 22_000 && paid.total() == 44_000
                    && paid.pointsEarned() == 4 && paid.pointsBalanceAfter() == 104,
                    "paid gift invoice captures original gross, reduction and loyalty amounts");
            receipt = InvoiceDialog.receiptText(paid);
            check(receipt.contains("Mua hai tặng một bản gốc"), "receipt identifies the applied historical promotion");
            check(receipt.contains("Mua 2 Hộp × 22.000 đ") && receipt.contains("Tặng 1 Hộp · 0 đ · Giao 3 Hộp")
                    && receipt.contains("Tiền hàng: 44.000 đ") && receipt.contains("TỔNG THANH TOÁN: 44.000 đ")
                    && receipt.contains("Tiền thừa: 6.000 đ") && !receipt.contains("Giảm trực tiếp"),
                    "gift receipt shows three units delivered, a free gift and the price for two paid units");
            revised = offer("KM_HISTORY", "Đã đổi sang giảm tiền", "PM_HISTORY", PromotionType.AMOUNT_OFF, 3, 0, 5_000);
            service.savePromotion(manager, revised, false);
            Product current = service.products(manager).stream().filter(p -> p.id().equals("PM_HISTORY")).findFirst().orElseThrow();
            service.saveProduct(manager, new Product(current.id(), "Tên sản phẩm mới", current.category(), current.unit(),
                    18_000, current.stock(), true), false);
            Invoice historical = service.invoices(manager, FIRST, LAST).stream().filter(i -> i.id().equals(paid.id())).findFirst().orElseThrow();
            check(historical.equals(paid) && InvoiceDialog.receiptText(historical).equals(receipt),
                    "later promotion and product edits cannot rewrite paid invoice or receipt");
            service.addToDraft(cashier, "PM_HISTORY", 3);
            check(service.draft(cashier).total() == 49_000, "new sale uses revised promotion and current unit price");
        }
        try (StoreService service = TestAccounts.open(directory)) {
            Session manager = login(service, "admin");
            Session cashier = login(service, "banhang");
            check(service.promotions(manager).contains(revised), "promotion configuration survives file-store restart");
            Invoice restored = service.invoices(manager, FIRST, LAST).stream().filter(i -> i.id().equals(paid.id())).findFirst().orElseThrow();
            check(restored.equals(paid) && restored.lines().get(0).giftQuantity() == 1
                    && restored.lines().get(0).promotionDiscount() == 22_000,
                    "historical gift and discount line snapshots survive restart");
            check(InvoiceDialog.receiptText(restored).equals(receipt), "historical promotion receipt survives restart exactly");
            check(service.draft(cashier).total() == 49_000
                    && service.draft(cashier).lines().get(0).promotionName().equals(revised.name()),
                    "pending draft reloads with revised current promotion");
            check(service.products(manager).stream().anyMatch(p -> p.id().equals("PM_HISTORY") && p.stock() == 17)
                    && service.customers(manager).stream().anyMatch(c -> c.id().equals("KH001") && c.points() == 104),
                    "restart retains physical gift stock deduction and earned balance");
        }
    }

    private static Promotion offer(String id, String name, String productId, PromotionType type,
            int buy, int gift, long value) {
        return new Promotion(id, name, productId, type, buy, gift, value, TODAY.minusDays(1), TODAY.plusDays(1), true);
    }

    private static Promotion dated(String id, String name, String productId, LocalDate starts, LocalDate ends, boolean active) {
        return new Promotion(id, name, productId, PromotionType.AMOUNT_OFF, 1, 0, 500, starts, ends, active);
    }

    private static Promotion raw(String id, String name, String product, PromotionType type, int buy, int gift,
            long value, LocalDate start, LocalDate end) {
        return new Promotion(id, name, product, type, buy, gift, value, start, end, false);
    }

    private static SaleLine line(Fixture fixture, String id) {
        return fixture.service.draft(fixture.cashier).lines().stream().filter(l -> l.productId().equals(id)).findFirst().orElseThrow();
    }

    private static int stock(Fixture fixture, String id) {
        return fixture.service.products(fixture.manager).stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow().stock();
    }

    private static long balance(Fixture fixture) {
        return fixture.service.customers(fixture.manager).stream().filter(c -> c.id().equals("KH001")).findFirst().orElseThrow().points();
    }

    private static Snapshot snapshot(Fixture f) {
        return new Snapshot(f.service.products(f.manager), f.service.customers(f.manager),
                f.service.promotions(f.manager), f.service.draft(f.cashier), f.service.invoices(f.manager, FIRST, LAST));
    }

    private record Snapshot(List<Product> products, List<Customer> customers, List<Promotion> promotions,
            Draft draft, List<Invoice> invoices) { }

    private static boolean sameState(State a, State b) {
        return a.sequence == b.sequence && a.products.equals(b.products) && a.customers.equals(b.customers)
                && a.promotions.equals(b.promotions) && a.drafts.equals(b.drafts) && a.invoices.equals(b.invoices)
                && a.users.equals(b.users) && a.suppliers.equals(b.suppliers)
                && a.receipts.equals(b.receipts) && a.checks.equals(b.checks);
    }

    private static void checkLine(SaleLine line, int paid, int gifts, int delivered, long gross,
            long discount, long total, String label) {
        check(line.quantity() == paid && line.giftQuantity() == gifts && line.deliveredQuantity() == delivered
                && line.grossTotal() == gross && line.promotionDiscount() == discount && line.total() == total, label);
    }

    private static Session login(StoreService service, String username) {
        return service.login(username, TestAccounts.password());
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        checks++;
    }

    private static void fails(Throwing action, String label) {
        try { action.run(); }
        catch (IllegalArgumentException | IllegalStateException expected) { checks++; return; }
        catch (Exception ex) { throw new AssertionError("Unexpected exception: " + label, ex); }
        throw new AssertionError("Expected rejection: " + label);
    }

    @FunctionalInterface private interface Throwing { void run() throws Exception; }

    private static final class Fixture implements AutoCloseable {
        private final ControlledStore store;
        private final StoreService service;
        private final Session manager;
        private final Session cashier;
        private final Session warehouse;
        private final Session accountant;

        private Fixture(State seed, Path directory) throws IOException {
            store = new ControlledStore(directory, seed);
            service = TestAccounts.open(store);
            manager = login(service, "admin");
            cashier = login(service, "banhang");
            warehouse = login(service, "kho");
            accountant = login(service, "ketoan");
        }

        private void product(String id, long price, int stock) {
            service.saveProduct(manager, new Product(id, "Hàng thử " + id, "Kiểm thử", "Cái", price, stock, true), true);
        }

        private void productUpdate(String id, long price, int stock) {
            service.saveProduct(manager, new Product(id, "Hàng thử " + id, "Kiểm thử", "Cái", price, stock, true), false);
        }

        private void promotion(Promotion promotion) { service.savePromotion(manager, promotion, true); }
        @Override public void close() throws IOException { service.close(); }
    }

    private static final class ControlledStore implements StateStore {
        private final Path directory;
        private State persisted;
        private int saveAttempts;
        private boolean failNextSave;

        private ControlledStore(Path directory, State initial) {
            this.directory = directory;
            persisted = initial == null ? null : initial.copy();
        }
        @Override public State load() { return persisted == null ? null : persisted.copy(); }
        @Override public void save(State state) throws IOException {
            saveAttempts++;
            if (failNextSave) {
                failNextSave = false;
                throw new IOException("Simulated promotion transaction failure");
            }
            persisted = state.copy();
        }
        @Override public Path directory() { return directory; }
        @Override public String description() { return "Isolated promotion transaction store"; }
        @Override public void close() { }
    }
}
