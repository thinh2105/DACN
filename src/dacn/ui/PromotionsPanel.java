package dacn.ui;

import dacn.model.Models.*;
import dacn.service.StoreService;
import java.awt.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.TableCellRenderer;

/** Product offers are configured by managers and applied automatically at checkout. */
final class PromotionsPanel extends JPanel {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private final StoreService service;
    private final Session session;
    private final JTextField search = Ui.searchField(25, "Tìm mã, tên hoặc sản phẩm…");
    private final JComboBox<String> status = new JComboBox<>(new String[]{"Tất cả trạng thái", "Đang áp dụng", "Sắp bắt đầu", "Đã kết thúc", "Đã tắt"});
    private final Map<String, Product> products = new LinkedHashMap<>();
    private final Ui.Grid<Promotion> grid = new Ui.Grid<>(new String[]{"Mã KM", "Tên chương trình", "Sản phẩm", "Ưu đãi", "Từ ngày", "Đến ngày", "Trạng thái"},
            promotion -> new Object[]{promotion.id(), promotion.name(), productName(promotion.productId()), rule(promotion),
                    promotion.startsOn(), promotion.endsOn(), statusOf(promotion)});

    PromotionsPanel(StoreService service, Session session) {
        super(new BorderLayout(0, 14));
        setOpaque(false);
        this.service = service;
        this.session = session;
        if (!service.currentUser(session).role().allows(Permission.MANAGE_PRODUCTS))
            throw new IllegalArgumentException("Chỉ quản lý được thiết lập khuyến mãi.");
        search.setName("promotionSearch");
        status.setName("promotionStatus");
        grid.table.setName("promotionsTable");
        JPanel toolbar = Ui.panel(new BorderLayout(10, 0));
        toolbar.add(Ui.flow(search, status, Ui.button("Làm mới", false, this::refresh)), BorderLayout.CENTER);
        toolbar.add(Ui.button("+ Thêm khuyến mãi", true, () -> edit(null)), BorderLayout.EAST);
        add(toolbar, BorderLayout.NORTH);
        add(grid, BorderLayout.CENTER);
        JPanel bottom = Ui.panel(new BorderLayout(0, 10));
        bottom.add(Ui.flow(Ui.button("Sửa khuyến mãi", false, () -> edit(grid.selected())),
                Ui.button("Bật / tắt khuyến mãi", false, () -> {
                    Promotion promotion = grid.selected();
                    if (Ui.confirm(this, (promotion.active() ? "Tắt" : "Bật") + " chương trình " + promotion.name() + "?")) {
                        service.setPromotionActive(session, promotion.id(), !promotion.active());
                        refresh();
                    }
                }), Ui.button("Bổ sung khuyến mãi mẫu", false, this::importSamples)), BorderLayout.NORTH);
        JPanel guidance = Ui.rounded(new BorderLayout(0, 5), Ui.PALE, 14);
        guidance.setBorder(new EmptyBorder(11, 14, 11, 14));
        guidance.add(Ui.label("Đủ từng nhóm mua, ưu đãi tự áp dụng", 12, Ui.GREEN, true), BorderLayout.NORTH);
        guidance.add(Ui.label("<html>Ví dụ: mua 2 tặng 1 cùng mã; mua 3 giảm 25.000đ cho mỗi nhóm đủ 3.<br>"
                + "Sản phẩm lẻ ngoài nhóm tính giá thường. Mỗi sản phẩm chỉ có một chương trình đang bật trong cùng thời gian.</html>",
                11, Ui.MUTED, false), BorderLayout.CENTER);
        bottom.add(guidance, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        grid.table.getColumnModel().getColumn(0).setPreferredWidth(75);
        grid.table.getColumnModel().getColumn(0).setMinWidth(70);
        grid.table.getColumnModel().getColumn(1).setPreferredWidth(160);
        grid.table.getColumnModel().getColumn(2).setPreferredWidth(180);
        grid.table.getColumnModel().getColumn(3).setPreferredWidth(180);
        grid.table.getColumnModel().getColumn(4).setPreferredWidth(105);
        grid.table.getColumnModel().getColumn(4).setMinWidth(105);
        grid.table.getColumnModel().getColumn(5).setPreferredWidth(105);
        grid.table.getColumnModel().getColumn(5).setMinWidth(105);
        grid.table.getColumnModel().getColumn(6).setPreferredWidth(125);
        grid.table.getColumnModel().getColumn(6).setMinWidth(125);
        TableCellRenderer dateRenderer = grid.table.getDefaultRenderer(Object.class);
        for (int column : new int[]{4, 5}) grid.table.getColumnModel().getColumn(column).setCellRenderer((table, value, selected, focus, row, index) -> {
            Component cell = dateRenderer.getTableCellRendererComponent(table, value, selected, focus, row, index);
            if (cell instanceof JLabel label && value instanceof LocalDate date) label.setText(date.format(DATE));
            return cell;
        });
        grid.onDoubleClick(() -> edit(grid.selected()));
        Ui.onChange(search, this::refresh);
        status.addActionListener(event -> Ui.act(this, this::refresh));
        refresh();
    }

    private void importSamples() {
        if (!Ui.confirm(this, "Bổ sung tối đa 100 khuyến mãi mẫu cho các nhóm hàng?\n"
                + "Chương trình áp dụng từ hôm nay đến hết " + LocalDate.now().plusDays(30).format(DATE)
                + ".\nMã đã có hoặc sản phẩm có khuyến mãi trùng thời gian sẽ được bỏ qua.")) return;
        int added = service.addSamplePromotions(session);
        refresh();
        Ui.info(this, added == 0 ? "Không có khuyến mãi mẫu mới phù hợp. Các chương trình đã có được giữ nguyên."
                : "Đã bổ sung " + added + " khuyến mãi mẫu. Ưu đãi tự áp dụng tại màn Bán hàng khi mua đủ số lượng.");
    }

    private void refresh() {
        products.clear();
        service.products(session).forEach(product -> products.put(product.id(), product));
        grid.setRows(service.promotions(session).stream()
                .filter(promotion -> Ui.matches(search.getText(), promotion.id(), promotion.name(), promotion.productId(), productName(promotion.productId())))
                .filter(promotion -> status.getSelectedIndex() == 0 || status.getSelectedItem().equals(statusOf(promotion))).toList());
    }

    private String productName(String id) {
        Product product = products.get(id);
        return product == null ? id : product.id() + " · " + product.name();
    }

    static String rule(Promotion promotion) {
        return switch (promotion.type()) {
            case BUY_X_GET_Y -> "Mua " + promotion.buyQuantity() + " tặng " + promotion.giftQuantity();
            case AMOUNT_OFF -> "Mua " + promotion.buyQuantity() + " giảm " + Ui.money(promotion.value());
            case PERCENT_OFF -> "Mua " + promotion.buyQuantity() + " giảm " + promotion.value() + "%";
        };
    }

    private static String statusOf(Promotion promotion) {
        if (!promotion.active()) return "Đã tắt";
        if (LocalDate.now().isBefore(promotion.startsOn())) return "Sắp bắt đầu";
        if (LocalDate.now().isAfter(promotion.endsOn())) return "Đã kết thúc";
        return "Đang áp dụng";
    }

    private void edit(Promotion promotion) {
        boolean creating = promotion == null;
        JTextField id = Ui.field(creating ? "" : promotion.id(), 24);
        JTextField name = Ui.field(creating ? "Mua 2 tặng 1" : promotion.name(), 24);
        id.setEditable(creating);
        id.setName("promotionId"); name.setName("promotionName");
        id.setToolTipText("Ví dụ KM001; dùng 2–30 ký tự chữ, số, dấu gạch ngang hoặc gạch dưới.");
        JComboBox<Product> product = new JComboBox<>(products.values().toArray(Product[]::new));
        product.setName("promotionProduct");
        if (!creating) products.values().stream().filter(p -> p.id().equals(promotion.productId())).findFirst().ifPresent(product::setSelectedItem);
        JComboBox<PromotionType> type = new JComboBox<>(PromotionType.values());
        type.setName("promotionType");
        type.setSelectedItem(creating ? PromotionType.BUY_X_GET_Y : promotion.type());
        JTextField buy = Ui.field(creating ? "2" : Integer.toString(promotion.buyQuantity()), 10);
        JTextField gift = Ui.field(!creating && promotion.type() == PromotionType.BUY_X_GET_Y ? Integer.toString(promotion.giftQuantity()) : "1", 10);
        JTextField amount = Ui.field(!creating && promotion.type() == PromotionType.AMOUNT_OFF ? Long.toString(promotion.value()) : "25000", 10);
        JTextField percent = Ui.field(!creating && promotion.type() == PromotionType.PERCENT_OFF ? Long.toString(promotion.value()) : "10", 10);
        buy.setName("promotionBuyQuantity"); gift.setName("promotionGiftQuantity");
        amount.setName("promotionAmount"); percent.setName("promotionPercent");
        CardLayout benefitLayout = new CardLayout();
        JPanel benefits = Ui.panel(benefitLayout);
        benefits.add(benefit(gift, "sản phẩm tặng thêm cùng mã"), PromotionType.BUY_X_GET_Y.name());
        benefits.add(benefit(amount, "đồng giảm cho mỗi nhóm đủ mua"), PromotionType.AMOUNT_OFF.name());
        benefits.add(benefit(percent, "% giảm cho mỗi nhóm đủ mua"), PromotionType.PERCENT_OFF.name());
        Runnable showBenefit = () -> benefitLayout.show(benefits, ((PromotionType) type.getSelectedItem()).name());
        type.addActionListener(event -> showBenefit.run()); showBenefit.run();
        JTextField starts = Ui.field((creating ? LocalDate.now() : promotion.startsOn()).toString(), 24);
        JTextField ends = Ui.field((creating ? LocalDate.now().plusDays(30) : promotion.endsOn()).toString(), 24);
        starts.setName("promotionStartsOn"); ends.setName("promotionEndsOn");
        JCheckBox active = new JCheckBox("Bật chương trình trong thời gian đã chọn", creating || promotion.active());
        active.setName("promotionActive"); active.setOpaque(false);
        Ui.Form form = new Ui.Form();
        form.setPreferredWidth(530);
        form.addRow("Mã khuyến mãi *", id);
        form.addRow("Tên chương trình *", name);
        form.addRow("Sản phẩm áp dụng *", product);
        form.addRow("Hình thức ưu đãi *", type);
        form.addRow("Số lượng mua đủ mỗi nhóm *", buy);
        form.addRow("Mức ưu đãi *", benefits);
        form.addRow("Từ ngày (yyyy-MM-dd) *", starts);
        form.addRow("Đến hết ngày (yyyy-MM-dd) *", ends);
        form.addRow("Trạng thái", active);
        if (Ui.edit(this, creating ? "Thêm khuyến mãi" : "Sửa khuyến mãi", form, () -> {
            if (!(product.getSelectedItem() instanceof Product selected)) throw new IllegalArgumentException("Vui lòng chọn sản phẩm.");
            PromotionType selectedType = (PromotionType) type.getSelectedItem();
            int buyQuantity = Ui.parseQuantity(buy, "Số lượng mua");
            int giftQuantity = selectedType == PromotionType.BUY_X_GET_Y ? Ui.parseQuantity(gift, "Số lượng tặng") : 0;
            long value = selectedType == PromotionType.AMOUNT_OFF ? Ui.parseMoney(amount, "Số tiền giảm")
                    : selectedType == PromotionType.PERCENT_OFF ? Ui.parseMoney(percent, "Tỷ lệ giảm") : 0;
            service.savePromotion(session, new Promotion(id.getText(), name.getText(), selected.id(), selectedType,
                    buyQuantity, giftQuantity, value, date(starts), date(ends), active.isSelected()), creating);
        })) refresh();
    }

    private static JPanel benefit(JTextField input, String caption) {
        JPanel panel = Ui.panel(new BorderLayout(10, 0));
        panel.add(input, BorderLayout.CENTER);
        panel.add(Ui.label(caption, 11, Ui.MUTED, false), BorderLayout.EAST);
        return panel;
    }

    private static LocalDate date(JTextField input) {
        try { return LocalDate.parse(input.getText().strip()); }
        catch (DateTimeParseException ex) { throw new IllegalArgumentException("Ngày khuyến mãi phải đúng dạng yyyy-MM-dd, ví dụ " + LocalDate.now() + "."); }
    }
}
