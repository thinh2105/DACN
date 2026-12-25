package dacn;

import dacn.model.Models.Product;
import dacn.service.ProductSearch;
import java.util.ArrayList;
import java.util.List;

/** Search semantics and a non-flaky workload; no application database is opened. */
public final class ProductSearchTest {
    private static int checks;
    private ProductSearchTest() { }

    public static void main(String[] args) {
        normalizationAndTokens();
        ranking();
        immutableSnapshots();
        repeatedSearchWorkload();
        System.out.println("PASS: " + checks + " product search checks (Vietnamese normalization, token order, "
                + "compact codes, units, ranking, literal queries, snapshots and repeat searches).");
    }

    private static void normalizationAndTokens() {
        List<Product> items = List.of(
                product("SP003", "Nước suối Lavie 500ml", "Sữa & đồ uống", "Chai"),
                product("SP017", "Sữa tươi TH true MILK không đường 1L", "Sữa & đồ uống", "Hộp"),
                product("SP001", "Sữa tươi Vinamilk 180ml", "Sữa & đồ uống", "Hộp"),
                product("SP016", "Kem đánh răng P/S 180g", "Chăm sóc cá nhân", "Tuýp"),
                product("C5", "Sữa chai 0,5L", "Đồ uống", "Chai"),
                product("HALF", "Sữa chai ½L", "Đồ uống", "Chai"),
                product("LITERAL", "<html><b>Đường trắng</b></html>", "Gia vị", "Gói"));
        ProductSearch.Index index = new ProductSearch.Index(items);
        check(index.search("").equals(items) && index.search("  ").equals(items), "empty search preserves input catalogue order");
        check(ids(index.search("vinamilk sua")).equals(List.of("SP001")), "all unordered tokens match the same product");
        check(ids(index.search("1l th sua")).equals(List.of("SP017")), "query words can appear out of name order");
        check(ids(index.search("NUOC SUOI LAVIE")).equals(List.of("SP003")), "case and Vietnamese marks are ignored");
        check(ids(index.search("khong duong TH")).equals(List.of("SP017")), "đ and Đ normalize to d across the query");
        check(ids(index.search("500 ml")).equals(List.of("SP003")), "number and unit can be typed separately");
        check(ids(index.search("SP 003")).get(0).equals("SP003"), "compact SKU accepts a separating space");
        check(ids(index.search("ＳＰ００３")).get(0).equals("SP003"), "NFKD handles full-width SKU characters");
        check(ids(index.search("sua do uong hop vinamilk")).equals(List.of("SP001")),
                "tokens can span name, category and unit fields");
        check(index.search("vinamilk lavie").isEmpty(), "all tokens must match; unrelated brands do not use OR search");
        check(ids(index.search("P/S kem rang")).equals(List.of("SP016")), "punctuation separates terms without regex semantics");
        check(ids(index.search("0.5 l")).contains("C5") && ids(index.search("0,5l")).contains("C5"),
                "decimal unit variants remain searchable");
        check(ids(index.search("1/2 l")).contains("HALF"), "NFKD vulgar fractions match a typed fractional volume");
        check(ids(index.search("<html><b>duong")).equals(List.of("LITERAL")), "HTML-looking query is treated as literal text");
        check(index.search("[a-z]+.*").isEmpty(), "regex metacharacters do not match arbitrary catalogue rows");
        check(index.search("SP004").isEmpty(), "a missing SKU does not fuzzy-match another SKU");
        check(ids(index.search("  sua\t\nVINAMILK  ")).equals(List.of("SP001")), "repeated whitespace is normalized");
    }

    private static void ranking() {
        Product contains = product("C9", "Bột kasuax hương tuoir", "Khô", "Gói");
        Product tokenFirst = product("Z9", "Uống tươi vị sữa", "Đồ uống", "Chai");
        Product phrase = product("B2", "Sữa tươi thanh trùng", "Đồ uống", "Hộp");
        Product tokenSecond = product("A1", "Nước sữa tươi đóng chai", "Đồ uống", "Chai");
        ProductSearch.Index index = new ProductSearch.Index(List.of(contains, tokenFirst, phrase, tokenSecond));
        check(ids(index.search("sua tuoi")).equals(List.of("B2", "Z9", "A1", "C9")),
                "phrase prefix outranks unordered token prefixes, then substring; token ties keep source order");
        Product namedCode = product("OTHER", "SP003 nước mới", "Đồ uống", "Chai");
        Product exactCode = product("SP003", "Nước suối Lavie", "Đồ uống", "Chai");
        Product trailingCode = product("LAST", "Nước SP003 đóng chai", "Đồ uống", "Chai");
        ProductSearch.Index codes = new ProductSearch.Index(List.of(namedCode, exactCode, trailingCode));
        check(ids(codes.search("sp003")).equals(List.of("SP003", "OTHER", "LAST")), "exact SKU is always ranked before matching product names");
        check(ids(codes.search("sp 003")).get(0).equals("SP003"), "compact exact SKU retains highest priority");
        check(index.search("sua tuoi").equals(index.search("sua tuoi")), "repeated query order is deterministic");
    }

    private static void immutableSnapshots() {
        Product old = new Product("P1", "Sữa thử", "Đồ uống", "Hộp", 10_000, 7, true);
        List<Product> input = new ArrayList<>(List.of(old));
        ProductSearch.Index first = new ProductSearch.Index(input);
        input.clear();
        check(first.search("").equals(List.of(old)), "index defensively copies caller input");
        try {
            first.search("sua").clear();
            throw new AssertionError("search results must be immutable");
        } catch (UnsupportedOperationException expected) { checks++; }
        Product changed = new Product("P1", "Sữa mới", "Đồ uống", "Hộp", 12_000, 3, false);
        ProductSearch.Index refreshed = new ProductSearch.Index(List.of(changed));
        check(refreshed.search("moi").equals(List.of(changed)), "a refreshed index exposes updated names and current records");
        check(refreshed.search("sua").get(0).price() == 12_000 && refreshed.search("sua").get(0).stock() == 3
                && !refreshed.search("sua").get(0).active(), "price, stock and active state come from the new snapshot");
        check(first.search("sua").equals(List.of(old)), "refreshing another index cannot alter an existing snapshot");
    }

    private static void repeatedSearchWorkload() {
        List<Product> rows = new ArrayList<>();
        for (int i = 0; i < 10_000; i++) rows.add(product("BENCH" + String.format("%06d", i),
                "Sữa kiểm thử nhãn " + i % 100 + " 500ml", "Đồ uống", "Hộp"));
        long start = System.nanoTime();
        ProductSearch.Index index = new ProductSearch.Index(rows);
        long indexed = System.nanoTime();
        long matches = 0;
        for (int i = 0; i < 80; i++) {
            String query = switch (i % 4) {
                case 0 -> "BENCH" + String.format("%06d", i * 31);
                case 1 -> "sua 500 ml thu";
                case 2 -> "do uong nhan " + i % 100;
                default -> "khong-co-san-pham";
            };
            List<Product> result = index.search(query);
            if (i % 4 == 0) check(!result.isEmpty() && result.get(0).id().equals("BENCH" + String.format("%06d", i * 31)),
                    "repeated exact-code search stays precise");
            matches += result.size();
        }
        check(matches > 200_000, "large repeated searches return complete results without truncation");
        System.out.printf("WORKLOAD: 10,000 products, 80 queries; index %.1f ms, queries %.1f ms, matches %d.%n",
                (indexed - start) / 1_000_000d, (System.nanoTime() - indexed) / 1_000_000d, matches);
    }

    private static Product product(String id, String name, String category, String unit) {
        return new Product(id, name, category, unit, 10_000, 10, true);
    }
    private static List<String> ids(List<Product> rows) { return rows.stream().map(Product::id).toList(); }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
