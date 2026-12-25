package dacn.data;

import dacn.model.Models.*;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.*;

/** Demonstration offers derived from the store's current products and prices. */
public final class SamplePromotions {
    public static final int MAX_OFFERS = 100;
    private static final Locale VI = Locale.forLanguageTag("vi-VN");
    private SamplePromotions() { }

    public static List<Promotion> create(Collection<Product> products, LocalDate startsOn) {
        Objects.requireNonNull(products, "products");
        Objects.requireNonNull(startsOn, "startsOn");
        LocalDate endsOn = startsOn.plusDays(30);
        if (startsOn.getYear() < 1000 || endsOn.getYear() > 9999)
            throw new IllegalArgumentException("Ngày khuyến mãi phải nằm trong các năm 1000 đến 9999.");
        Map<String, List<Product>> groups = new TreeMap<>();
        products.stream().filter(product -> product.active() && product.price() > 0)
                .sorted(Comparator.comparing(Product::id))
                .forEach(product -> groups.computeIfAbsent(product.category(), key -> new ArrayList<>()).add(product));
        List<Promotion> result = new ArrayList<>();
        for (int slot = 0; slot < 5 && result.size() < MAX_OFFERS; slot++) {
            for (List<Product> group : groups.values()) {
                if (slot < group.size()) result.add(offer(group.get(slot), result.size(), startsOn, endsOn));
                if (result.size() == MAX_OFFERS) break;
            }
        }
        return List.copyOf(result);
    }

    /** Importing again never replaces an existing ID or overlaps a currently enabled offer. */
    public static List<Promotion> missing(Collection<Product> products, Collection<Promotion> existing, LocalDate startsOn) {
        Set<String> ids = new HashSet<>();
        existing.forEach(promotion -> ids.add(promotion.id().toUpperCase(Locale.ROOT)));
        return create(products, startsOn).stream()
                .filter(offer -> !ids.contains(offer.id().toUpperCase(Locale.ROOT)))
                .filter(offer -> existing.stream().noneMatch(previous -> previous.active()
                        && previous.productId().equalsIgnoreCase(offer.productId())
                        && !previous.endsOn().isBefore(offer.startsOn()) && !offer.endsOn().isBefore(previous.startsOn())))
                .toList();
    }

    private static Promotion offer(Product product, int index, LocalDate startsOn, LocalDate endsOn) {
        int variant = index / 3 % 5;
        PromotionType type = PromotionType.values()[index % 3];
        int buy = new int[]{2, 3, 4, 5, 6}[variant];
        int gifts = type == PromotionType.BUY_X_GET_Y ? new int[]{1, 1, 1, 2, 2}[variant] : 0;
        long value = 0;
        String benefit;
        if (type == PromotionType.BUY_X_GET_Y) benefit = "Mua " + buy + " tặng " + gifts;
        else if (type == PromotionType.AMOUNT_OFF) {
            long cap = Math.multiplyExact(product.price(), buy) / 4;
            value = Math.min(new long[]{5000, 10000, 15000, 20000, 25000}[variant], cap);
            if (value >= 1000) value = value / 1000 * 1000;
            value = Math.max(1, value);
            benefit = "Mua " + buy + " giảm " + NumberFormat.getIntegerInstance(VI).format(value) + "đ";
        } else {
            value = new long[]{5, 10, 15, 20, 25}[variant];
            benefit = "Mua " + buy + " giảm " + value + "%";
        }
        String productName = product.name();
        if (productName.length() > 110) {
            int end = Character.isHighSurrogate(productName.charAt(109)) ? 109 : 110;
            productName = productName.substring(0, end);
        }
        String suffix = product.id().length() <= 24 ? product.id() : UUID.nameUUIDFromBytes(
                product.id().getBytes(StandardCharsets.UTF_8)).toString().replace("-", "").substring(0, 24);
        return new Promotion(("KMMAU_" + suffix).toUpperCase(Locale.ROOT), "Ưu đãi " + productName + " · " + benefit,
                product.id(), type, buy, gifts, value, startsOn, endsOn, true);
    }
}
