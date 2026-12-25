package dacn.data;

import dacn.model.Models.Supplier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Fictional suppliers for the 20 categories in the demonstration catalogue. */
public final class SampleSuppliers {
    private record Group(String category, String first, String second) { }

    // Keep group order stable so each sample retains its existing NCCM code.
    private static final List<Group> GROUPS = List.of(
            new Group("Sữa & đồ uống", "Mộc Ban Mai", "Suối Mây"),
            new Group("Nước giải khát", "Nguồn Mát", "Sóng Xanh"),
            new Group("Trà & cà phê", "Đồi Sương", "Hạt Nâu"),
            new Group("Bánh kẹo", "Bếp Ngọt", "Vườn Kẹo"),
            new Group("Thực phẩm khô", "Lúa Vàng", "Hạt Đồng"),
            new Group("Gia vị", "Bếp Quê", "Hương Đồng"),
            new Group("Thực phẩm tươi", "Sớm Mai", "Chợ Sáng"),
            new Group("Thực phẩm đông lạnh", "Kho Mây Lạnh", "Ngăn Tuyết"),
            new Group("Rau củ", "Luống Xanh", "Vườn Nắng"),
            new Group("Trái cây", "Vườn Hương Quả", "Mùa Chín"),
            new Group("Gia dụng", "Nhà Gọn", "Góc Nhà"),
            new Group("Chăm sóc cá nhân", "Nếp Sạch", "Mây Dịu"),
            new Group("Mẹ & bé", "Mầm Non Xanh", "Mây Bông"),
            new Group("Văn phòng phẩm", "Giấy Mộc", "Bút Xanh"),
            new Group("Đồ dùng nhà bếp", "Bếp Ấm", "Gian Bếp"),
            new Group("Thực phẩm ăn liền", "Bữa Nhanh", "Bếp Gọn"),
            new Group("Đồ hộp", "Hộp Bốn Mùa", "Kho Vị Quê"),
            new Group("Hạt & ngũ cốc", "Hạt Nắng", "Vụ Mới"),
            new Group("Chăm sóc thú cưng", "Bốn Chân Nhỏ", "Góc Thú Cưng"),
            new Group("Bánh mì & bánh ngọt", "Lò Bánh Ban Mai", "Lúa Mật"));
    private static final List<String> CITIES = List.of("TP. Hồ Chí Minh", "Hà Nội", "Đà Nẵng", "Cần Thơ", "Hải Phòng");
    private static final List<Supplier> ALL = createSamples();

    private SampleSuppliers() { }

    public static List<Supplier> all() { return ALL; }

    public static List<Supplier> missing(Collection<Supplier> existing) {
        Set<String> ids = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (Supplier supplier : existing) {
            ids.add(supplier.id().toUpperCase(Locale.ROOT));
            names.add(supplier.name().strip().toLowerCase(Locale.ROOT));
        }
        return ALL.stream().filter(supplier -> !ids.contains(supplier.id())
                && !names.contains(supplier.name().toLowerCase(Locale.ROOT))).toList();
    }

    private static List<Supplier> createSamples() {
        List<Supplier> samples = new ArrayList<>();
        for (Group group : GROUPS) {
            for (String supplier : List.of(group.first(), group.second())) {
                int position = samples.size();
                String suffix = String.format(Locale.ROOT, "%03d", position + 1);
                samples.add(new Supplier("NCCM" + suffix, supplier + " · " + group.category() + " (mẫu)",
                        "0000000" + suffix, "Kho mẫu " + suffix + ", " + CITIES.get(position % CITIES.size())));
            }
        }
        return List.copyOf(samples);
    }
}
