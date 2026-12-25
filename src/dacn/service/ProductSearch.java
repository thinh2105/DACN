package dacn.service;

import dacn.model.Models.Product;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** A reusable, immutable product index. Normalize catalogue fields once, not on every key stroke. */
public final class ProductSearch {
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern LETTER_NUMBER = Pattern.compile("(?<=\\p{L})(?=\\p{N})|(?<=\\p{N})(?=\\p{L})");
    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{N}]+");
    private ProductSearch() { }

    public static String normalize(String text) {
        if (text == null || text.isEmpty()) return "";
        String value = Normalizer.normalize(text, Normalizer.Form.NFKD).toLowerCase(Locale.ROOT).replace('đ', 'd');
        value = MARKS.matcher(value).replaceAll("");
        value = LETTER_NUMBER.matcher(value).replaceAll(" ");
        return SEPARATORS.matcher(value).replaceAll(" ").strip();
    }

    public static final class Index {
        private final List<Product> products;
        private final List<Entry> entries;

        public Index(List<Product> products) {
            this.products = List.copyOf(products);
            List<Entry> indexed = new ArrayList<>(products.size());
            for (int i = 0; i < this.products.size(); i++) {
                Product product = this.products.get(i);
                String id = normalize(product.id());
                String name = normalize(product.name());
                String text = id + " " + name + " " + normalize(product.category()) + " " + normalize(product.unit());
                String[] words = Arrays.stream(text.split(" ")).filter(word -> !word.isEmpty()).distinct().toArray(String[]::new);
                indexed.add(new Entry(product, id.replace(" ", ""), name, text, words, i));
            }
            entries = List.copyOf(indexed);
        }

        public List<Product> search(String query) {
            String normalized = normalize(query);
            if (normalized.isEmpty()) {
                return query == null || query.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c))
                        ? products : List.of();
            }
            String[] terms = normalized.split(" ");
            String compact = normalized.replace(" ", "");
            List<Match> matches = new ArrayList<>();
            for (Entry entry : entries) {
                if (!entry.matchesAll(terms)) continue;
                int score;
                if (entry.code.equals(compact)) score = 0;
                else if (entry.code.startsWith(compact)) score = 10;
                else if (entry.name.equals(normalized)) score = 20;
                else if (entry.name.startsWith(normalized)) score = 30;
                else if (entry.prefixesAll(terms)) score = 40;
                else if (entry.name.contains(normalized)) score = 50;
                else score = 60;
                matches.add(new Match(entry, score));
            }
            matches.sort(Comparator.comparingInt(Match::score).thenComparingInt(match -> match.entry.position));
            return matches.stream().map(match -> match.entry.product).toList();
        }
    }

    private record Entry(Product product, String code, String name, String text, String[] words, int position) {
        boolean matchesAll(String[] terms) {
            for (String term : terms) if (!text.contains(term)) return false;
            return true;
        }
        boolean prefixesAll(String[] terms) {
            for (String term : terms) {
                boolean found = false;
                for (String word : words) if (word.startsWith(term)) { found = true; break; }
                if (!found) return false;
            }
            return true;
        }
    }
    private record Match(Entry entry, int score) { }
}
