package dacn.ui;

import java.awt.*;
import java.awt.event.*;
import java.text.Normalizer;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.AbstractTableModel;

public final class Ui {
    public static final Color GREEN = new Color(25, 116, 100);
    public static final Color DARK = new Color(35, 56, 51);
    public static final Color MUTED = new Color(109, 128, 121);
    public static final Color BG = new Color(245, 248, 246);
    public static final Color LINE = new Color(224, 234, 229);
    public static final Color PALE = new Color(227, 243, 235);
    public static final Color ORANGE = new Color(157, 92, 34);
    public static final Color BLUE = new Color(232, 242, 251);
    public static final Color LAVENDER = new Color(239, 235, 251);
    public static final Color PEACH = new Color(253, 238, 220);
    public static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final NumberFormat NUMBER = NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN"));
    private Ui() { }

    public static void setup() {
        try { UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName()); }
        catch (Exception ignored) { /* Metal luôn có sẵn trong JDK. */ }
        Font base = new Font("Segoe UI", Font.PLAIN, 13);
        for (Object key : UIManager.getDefaults().keySet().toArray()) {
            if (UIManager.get(key) instanceof Font) UIManager.put(key, base);
        }
        UIManager.put("Panel.background", BG);
        UIManager.put("OptionPane.background", BG);
        UIManager.put("Table.selectionBackground", PALE);
        UIManager.put("Table.selectionForeground", DARK);
        UIManager.put("TextField.selectionBackground", PALE);
        UIManager.put("ScrollPane.border", BorderFactory.createLineBorder(LINE));
        SoftTheme.install();
    }
    public static String number(long value) { return NUMBER.format(value); }
    public static String money(long value) { return number(value) + " đ"; }
    public record Money(long value) implements Comparable<Money> {
        @Override public String toString() { return money(value); }
        @Override public int compareTo(Money other) { return Long.compare(value, other.value); }
    }
    public static JLabel label(String text, int size, Color color, boolean bold) {
        JLabel label = new JLabel(text);
        label.setFont(new Font("Segoe UI", bold ? Font.BOLD : Font.PLAIN, size));
        label.setForeground(color);
        return label;
    }
    public static JPanel panel(LayoutManager layout) {
        JPanel panel = new JPanel(layout);
        panel.setOpaque(false);
        return panel;
    }
    public static JPanel white(LayoutManager layout) {
        JPanel panel = rounded(layout, Color.WHITE, 20);
        panel.setBorder(new EmptyBorder(18, 20, 18, 20));
        return panel;
    }
    public static JPanel rounded(LayoutManager layout, Color background, int radius) {
        JPanel panel = new JPanel(layout) {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = SoftTheme.smooth(graphics);
                g.setColor(getBackground());
                g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
                if (Color.WHITE.equals(getBackground())) {
                    g.setColor(LINE);
                    g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
                }
                g.dispose();
                super.paintComponent(graphics);
            }
        };
        panel.setOpaque(false);
        panel.setBackground(background);
        return panel;
    }
    public static JLabel badge(String text, Color foreground, Color background) {
        JLabel badge = new JLabel(text) {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = SoftTheme.smooth(graphics);
                g.setColor(getBackground());
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 18, 18);
                super.paintComponent(g);
                g.dispose();
            }
        };
        badge.setForeground(foreground);
        badge.setBackground(background);
        badge.setFont(new Font("Segoe UI", Font.BOLD, 11));
        badge.setBorder(new EmptyBorder(6, 10, 6, 10));
        return badge;
    }
    /** Scalable line icons with stable shapes across fonts and operating systems. */
    public static Icon icon(String key, int size, Color color) {
        return new Icon() {
            @Override public int getIconWidth() { return size; }
            @Override public int getIconHeight() { return size; }
            @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
                Graphics2D g = SoftTheme.smooth(graphics);
                g.translate(x, y); g.scale(size / 24d, size / 24d);
                g.setColor(component.isEnabled() ? color : MUTED);
                g.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                switch (key) {
                    case "overview" -> {
                        g.drawRoundRect(3, 3, 7, 7, 2, 2); g.drawRoundRect(14, 3, 7, 7, 2, 2);
                        g.drawRoundRect(3, 14, 7, 7, 2, 2); g.drawRoundRect(14, 14, 7, 7, 2, 2);
                    }
                    case "cart" -> {
                        g.drawPolyline(new int[]{2, 5, 8, 19, 22}, new int[]{4, 4, 15, 15, 7}, 5);
                        g.drawLine(7, 7, 22, 7); g.drawOval(8, 19, 2, 2); g.drawOval(18, 19, 2, 2);
                    }
                    case "bag" -> {
                        g.drawRoundRect(4, 7, 16, 15, 3, 3); g.drawArc(8, 2, 8, 11, 0, 180);
                        g.drawLine(8, 7, 8, 10); g.drawLine(16, 7, 16, 10);
                    }
                    case "box", "stock" -> {
                        g.drawPolygon(new int[]{3, 12, 21, 21, 12, 3}, new int[]{7, 3, 7, 17, 21, 17}, 6);
                        g.drawPolyline(new int[]{3, 12, 21}, new int[]{7, 12, 7}, 3);
                        g.drawLine(12, 12, 12, 21); g.drawLine(8, 5, 17, 9);
                    }
                    case "truck" -> {
                        g.drawRoundRect(2, 5, 12, 12, 2, 2);
                        g.drawPolyline(new int[]{14, 19, 22, 22, 14}, new int[]{9, 9, 13, 17, 17}, 5);
                        g.drawOval(5, 16, 4, 4); g.drawOval(16, 16, 4, 4);
                    }
                    case "users", "team" -> {
                        g.drawOval(8, 3, 7, 7); g.drawArc(4, 13, 15, 12, 0, 180);
                        g.drawArc(15, 4, 5, 6, 270, 190); g.drawArc(16, 13, 7, 9, 0, 95);
                    }
                    case "receipt" -> {
                        g.drawPolyline(new int[]{5, 5, 8, 11, 14, 17, 20, 20, 5},
                                new int[]{3, 21, 19, 21, 19, 21, 19, 3, 3}, 9);
                        g.drawLine(9, 8, 16, 8); g.drawLine(9, 12, 16, 12); g.drawLine(9, 16, 13, 16);
                    }
                    case "chart" -> {
                        g.drawPolyline(new int[]{3, 3, 21}, new int[]{3, 21, 21}, 3);
                        g.drawRoundRect(7, 12, 3, 5, 1, 1); g.drawRoundRect(13, 8, 3, 9, 1, 1);
                        g.drawLine(20, 4, 20, 17);
                    }
                    case "calendar" -> {
                        g.drawRoundRect(3, 5, 18, 16, 3, 3); g.drawLine(3, 10, 21, 10);
                        g.drawLine(8, 3, 8, 7); g.drawLine(16, 3, 16, 7);
                        g.drawLine(8, 14, 10, 14); g.drawLine(14, 14, 16, 14);
                    }
                    case "logout" -> {
                        g.drawPolyline(new int[]{10, 4, 4, 10}, new int[]{3, 3, 21, 21}, 4);
                        g.drawLine(10, 12, 21, 12); g.drawPolyline(new int[]{17, 21, 17}, new int[]{8, 12, 16}, 3);
                    }
                    case "check" -> g.drawPolyline(new int[]{5, 10, 20}, new int[]{12, 17, 6}, 3);
                    case "spark" -> {
                        g.drawPolygon(new int[]{12, 15, 22, 15, 12, 9, 2, 9}, new int[]{2, 9, 12, 15, 22, 15, 12, 9}, 8);
                    }
                    case "arrow" -> {
                        g.drawLine(4, 12, 20, 12); g.drawPolyline(new int[]{14, 20, 14}, new int[]{6, 12, 18}, 3);
                    }
                    case "search" -> { g.drawOval(3, 3, 12, 12); g.drawLine(14, 14, 21, 21); }
                    default -> { g.drawOval(3, 3, 18, 18); g.drawLine(12, 7, 12, 13); g.drawLine(12, 16, 12, 17); }
                }
                g.dispose();
            }
        };
    }
    public static JPanel flow(Component... components) {
        JPanel panel = panel(new FlowLayout(FlowLayout.LEFT, 8, 5));
        for (Component component : components) panel.add(component);
        return panel;
    }
    public static JButton button(String text, boolean primary, Runnable action) {
        JButton button = new JButton(text);
        button.setFocusPainted(false);
        button.setFont(new Font("Segoe UI", Font.BOLD, 13));
        button.setBackground(primary ? GREEN : Color.WHITE);
        button.setForeground(primary ? Color.WHITE : DARK);
        button.setBorder(new SoftTheme.RoundBorder(12, primary ? GREEN : LINE, new Insets(10, 16, 10, 16)));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.addActionListener(e -> act(button, action));
        return button;
    }
    public static JTextField field(String value, int columns) {
        JTextField field = new JTextField(value, columns);
        field.setBorder(new SoftTheme.RoundBorder(12, LINE, new Insets(10, 12, 10, 12)));
        field.setForeground(DARK);
        return field;
    }
    public static JTextField searchField(int columns, String hint) {
        JTextField field = field("", columns);
        field.putClientProperty("minimart.hint", hint);
        field.setToolTipText(hint + "; hỗ trợ tìm không dấu");
        field.getAccessibleContext().setAccessibleName(hint);
        return field;
    }
    public static JPasswordField password() {
        JPasswordField field = new JPasswordField(24);
        field.setBorder(new SoftTheme.RoundBorder(12, LINE, new Insets(10, 12, 10, 12)));
        return field;
    }
    public static void onChange(JTextField field, Runnable change) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { change.run(); }
            @Override public void removeUpdate(DocumentEvent e) { change.run(); }
            @Override public void changedUpdate(DocumentEvent e) { change.run(); }
        });
    }
    public static boolean matches(String query, Object... values) {
        String key = normalize(query.strip());
        if (key.isEmpty()) return true;
        for (Object value : values) if (value != null && normalize(value.toString()).contains(key)) return true;
        return false;
    }
    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replace('đ', 'd');
    }
    public static long parseMoney(JTextField field, String name) {
        String value = field.getText().strip();
        if (!value.matches("[0-9]{1,16}")) throw new IllegalArgumentException(name + ": nhập số nguyên đồng, không có dấu phân cách.");
        return Long.parseLong(value);
    }
    public static int parseQuantity(JTextField field, String name) {
        long value = parseMoney(field, name);
        if (value > Integer.MAX_VALUE) throw new IllegalArgumentException(name + " quá lớn.");
        return (int) value;
    }
    public static boolean confirm(Component owner, String message) {
        return JOptionPane.showConfirmDialog(owner, message, "Xác nhận", JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION;
    }
    public static void info(Component owner, String message) {
        JOptionPane.showMessageDialog(owner, message, "MiniMart", JOptionPane.INFORMATION_MESSAGE);
    }
    public static void error(Component owner, Throwable error) {
        JOptionPane.showMessageDialog(owner, error.getMessage() == null ? "Thao tác không thành công." : error.getMessage(),
                "Không thể thực hiện", JOptionPane.ERROR_MESSAGE);
    }
    public static void act(Component owner, Runnable action) {
        try { action.run(); }
        catch (RuntimeException ex) { error(owner, ex); }
    }

    public static final class Form extends JPanel implements Scrollable {
        private int row;
        private int preferredWidth = 430;
        public Form() {
            super(new GridBagLayout());
            setOpaque(false);
        }
        @Override public Dimension getPreferredSize() {
            Dimension natural = super.getPreferredSize();
            return new Dimension(Math.max(preferredWidth, natural.width), natural.height);
        }
        public void setPreferredWidth(int width) {
            if (width < 1) throw new IllegalArgumentException("Chiều rộng biểu mẫu phải lớn hơn 0.");
            preferredWidth = width;
            revalidate();
        }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return Math.max(24, (orientation == SwingConstants.VERTICAL ? visible.height : visible.width) - 24);
        }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
        public void addRow(String title, Component component) {
            GridBagConstraints c = new GridBagConstraints();
            c.gridx = 0; c.gridy = row++; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL;
            c.insets = new Insets(7, 0, 4, 0);
            JLabel fieldLabel = label(title, 12, MUTED, true);
            fieldLabel.setLabelFor(component);
            add(fieldLabel, c);
            c.gridy = row++; c.insets = new Insets(0, 0, 4, 0);
            add(component, c);
            component.addFocusListener(new FocusAdapter() {
                @Override public void focusGained(FocusEvent event) {
                    scrollRectToVisible(fieldLabel.getBounds().union(component.getBounds()));
                }
            });
        }
    }
    static JScrollPane formScrollPane(Form form, Dimension maximum) {
        JScrollPane scroll = new JScrollPane(form, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setBackground(BG);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        Dimension natural = form.getPreferredSize();
        int scrollbarWidth = scroll.getVerticalScrollBar().getPreferredSize().width;
        scroll.setPreferredSize(new Dimension(Math.min(natural.width + scrollbarWidth + 4, maximum.width),
                Math.min(natural.height + 2, maximum.height)));
        return scroll;
    }
    record FormDialog(JDialog dialog, JOptionPane options) { }
    static FormDialog createFormDialog(Component owner, String title, Form form) {
        GraphicsConfiguration configuration = owner == null ? null : owner.getGraphicsConfiguration();
        if (configuration == null) configuration = GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getDefaultScreenDevice().getDefaultConfiguration();
        Rectangle available = new Rectangle(configuration.getBounds());
        Insets screenInsets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
        available.x += screenInsets.left;
        available.y += screenInsets.top;
        available.width -= screenInsets.left + screenInsets.right;
        available.height -= screenInsets.top + screenInsets.bottom;
        JScrollPane scroll = formScrollPane(form, new Dimension(Math.max(1, available.width - 80),
                Math.max(1, available.height - 180)));
        JOptionPane options = new JOptionPane(scroll, JOptionPane.PLAIN_MESSAGE, JOptionPane.OK_CANCEL_OPTION);
        JDialog dialog = options.createDialog(owner, title);
        dialog.setResizable(true);
        int maximumWidth = Math.max(1, available.width - 24);
        int maximumHeight = Math.max(1, available.height - 24);
        dialog.setMinimumSize(new Dimension(Math.min(360, maximumWidth), Math.min(240, maximumHeight)));
        dialog.setSize(Math.min(dialog.getWidth(), maximumWidth), Math.min(dialog.getHeight(), maximumHeight));
        dialog.setLocationRelativeTo(owner);
        dialog.setLocation(Math.max(available.x + 12, Math.min(dialog.getX(), available.x + available.width - dialog.getWidth() - 12)),
                Math.max(available.y + 12, Math.min(dialog.getY(), available.y + available.height - dialog.getHeight() - 12)));
        dialog.addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent event) {
                for (Component component : form.getComponents()) {
                    if (component.isFocusable() && component.isEnabled()
                            && !(component instanceof JTextField field && !field.isEditable())) {
                        component.requestFocusInWindow();
                        break;
                    }
                }
            }
        });
        return new FormDialog(dialog, options);
    }
    public static boolean edit(Component owner, String title, Form form, Runnable save) {
        while (true) {
            FormDialog editor = createFormDialog(owner, title, form);
            Object value;
            try {
                editor.dialog().setVisible(true);
                value = editor.options().getValue();
            } finally { editor.dialog().dispose(); }
            if (!(value instanceof Integer answer) || answer != JOptionPane.OK_OPTION) return false;
            try { save.run(); return true; }
            catch (RuntimeException ex) { error(owner, ex); }
        }
    }
    public static JPanel metric(String title, String value, String detail) {
        String normalized = normalize(title);
        boolean stock = normalized.contains("kho") || normalized.contains("bo sung");
        boolean people = normalized.contains("khach");
        boolean catalog = normalized.contains("san pham");
        boolean invoice = normalized.contains("hoa don") || normalized.contains("phieu");
        Color accent = stock ? ORANGE : people || catalog ? new Color(118, 91, 165) : invoice ? new Color(65, 112, 160) : GREEN;
        Color tint = stock ? PEACH : people || catalog ? LAVENDER : invoice ? BLUE : PALE;
        JPanel card = white(new BorderLayout(0, 8));
        card.setBorder(new EmptyBorder(14, 16, 14, 16));
        JPanel top = panel(new BorderLayout(8, 0));
        JLabel caption = label(title, 10, MUTED, true);
        caption.setToolTipText(title);
        top.add(caption, BorderLayout.CENTER);
        JLabel symbol = badge("", accent, tint);
        symbol.setBorder(new EmptyBorder(7, 7, 7, 7));
        symbol.setIcon(icon(stock || catalog ? "box" : people ? "users" : invoice ? "receipt" : "chart", 18, accent));
        top.add(symbol, BorderLayout.EAST);
        card.add(top, BorderLayout.NORTH);
        JLabel amount = label(value, value.length() > 12 ? 23 : 27, DARK, true);
        amount.setToolTipText(value);
        card.add(amount, BorderLayout.CENTER);
        card.add(label(detail, 11, GREEN, false), BorderLayout.SOUTH);
        return card;
    }

    public static final class Grid<T> extends JPanel {
        public final JTable table;
        public final JLabel count = label("", 12, MUTED, false);
        private final AbstractTableModel model;
        private final Function<T, Object[]> mapper;
        private List<T> rows = List.of();
        private List<Object[]> cells = List.of();
        public Grid(String[] columns, Function<T, Object[]> mapper) {
            super(new BorderLayout());
            setOpaque(false);
            setBorder(new EmptyBorder(10, 10, 10, 10));
            this.mapper = mapper;
            String[] headings = columns.clone();
            model = new AbstractTableModel() {
                @Override public int getRowCount() { return cells.size(); }
                @Override public int getColumnCount() { return headings.length; }
                @Override public String getColumnName(int column) { return headings[column]; }
                @Override public Object getValueAt(int row, int column) {
                    Object[] values = cells.get(row);
                    return column < values.length ? values[column] : null;
                }
                @Override public Class<?> getColumnClass(int column) {
                    for (int row = 0; row < getRowCount(); row++) {
                        Object value = getValueAt(row, column);
                        if (value != null) return value.getClass();
                    }
                    return Object.class;
                }
            };
            table = new JTable(model) {
                @Override protected void paintComponent(Graphics graphics) {
                    super.paintComponent(graphics);
                    if (getRowCount() != 0 || getHeight() < 135) return;
                    Graphics2D g = SoftTheme.smooth(graphics);
                    int center = getWidth() / 2;
                    int y = Math.min(getHeight() / 2, 160);
                    g.setColor(PALE); g.fillRoundRect(center - 25, y - 38, 50, 50, 18, 18);
                    icon("box", 24, GREEN).paintIcon(this, g, center - 12, y - 25);
                    g.setColor(MUTED); g.setFont(new Font("Segoe UI", Font.PLAIN, 13));
                    String message = "Chưa có dữ liệu để hiển thị";
                    g.drawString(message, center - g.getFontMetrics().stringWidth(message) / 2, y + 37);
                    g.dispose();
                }
            };
            table.setRowHeight(46);
            table.setFont(new Font("Segoe UI", Font.PLAIN, 13));
            table.setFillsViewportHeight(true);
            table.setShowGrid(false);
            table.setIntercellSpacing(new Dimension(0, 0));
            table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            table.setAutoCreateRowSorter(true);
            for (int i = 0; i < columns.length; i++) {
                String title = columns[i];
                int width = title.startsWith("Mã") ? 90 : title.equals("Thời gian") ? 165
                        : title.equals("Sản phẩm") || title.equals("Tên sản phẩm") || title.equals("Nhà cung cấp") ? 235
                        : title.equals("Nhóm hàng") || title.equals("Khách hàng") || title.equals("Họ tên") || title.equals("Nhân viên") ? 165
                        : title.equals("Trạng thái") || title.equals("Tình trạng") ? 135
                        : title.equals("Tồn kho") || title.equals("Còn") || title.equals("Đơn vị") ? 75 : 120;
                table.getColumnModel().getColumn(i).setPreferredWidth(width);
            }
            table.getTableHeader().setReorderingAllowed(false);
            table.getTableHeader().setBackground(BG);
            table.getTableHeader().setForeground(MUTED);
            table.getTableHeader().setFont(new Font("Segoe UI", Font.BOLD, 12));
            table.getTableHeader().setPreferredSize(new Dimension(0, 40));
            DefaultTableCellRenderer header = new DefaultTableCellRenderer() {
                @Override public Component getTableCellRendererComponent(JTable source, Object value, boolean selected,
                        boolean focus, int row, int column) {
                    super.getTableCellRendererComponent(source, value, false, false, row, column);
                    setBackground(BG); setForeground(MUTED);
                    setFont(source.getTableHeader().getFont());
                    boolean compact = Boolean.TRUE.equals(source.getClientProperty("minimart.compact"));
                    setBorder(new EmptyBorder(0, compact ? 6 : 12, 0, compact ? 6 : 10));
                    setToolTipText(value == null ? null : value.toString());
                    int modelColumn = source.convertColumnIndexToModel(column);
                    Class<?> type = source.getModel().getColumnClass(modelColumn);
                    setHorizontalAlignment(Number.class.isAssignableFrom(type) || type == Money.class ? RIGHT : LEFT);
                    if (source.getRowSorter() != null) for (RowSorter.SortKey key : source.getRowSorter().getSortKeys()) {
                        if (key.getColumn() == modelColumn && key.getSortOrder() != SortOrder.UNSORTED) {
                            setText(value + (key.getSortOrder() == SortOrder.ASCENDING ? "  ↑" : "  ↓"));
                            setForeground(GREEN);
                            break;
                        }
                    }
                    return this;
                }
            };
            header.putClientProperty("html.disable", Boolean.TRUE);
            table.getTableHeader().setDefaultRenderer(header);
            DefaultTableCellRenderer renderer = new DefaultTableCellRenderer() {
                private String status;
                private Color tint;
                private Color ink;
                private boolean leadingSelection;
                { putClientProperty("html.disable", Boolean.TRUE); }
                @Override public Component getTableCellRendererComponent(JTable table, Object value,
                        boolean selected, boolean focus, int row, int column) {
                    Object display = value instanceof LocalDateTime date ? date.format(DATE_TIME) : value;
                    super.getTableCellRendererComponent(table, display, selected, focus, row, column);
                    int padding = Boolean.TRUE.equals(table.getClientProperty("minimart.compact")) ? 6 : 12;
                    setBorder(new EmptyBorder(0, padding, 0, padding));
                    setBackground(selected ? PALE : row % 2 == 0 ? Color.WHITE : new Color(249, 251, 250));
                    String text = value == null ? "" : value.toString();
                    boolean positive = text.equals("Đang bán") || text.equals("Hoạt động") || text.equals("Đã thanh toán") || text.equals("Còn hàng");
                    boolean warning = text.equals("Sắp hết");
                    boolean negative = text.equals("Hết hàng") || text.equals("Đã khóa");
                    boolean inactive = text.equals("Ngừng bán");
                    status = positive || warning || negative || inactive ? text : null;
                    ink = positive ? GREEN : warning ? ORANGE : negative ? new Color(170, 70, 67) : MUTED;
                    tint = positive ? PALE : warning ? PEACH : negative ? new Color(252, 235, 233) : new Color(237, 241, 239);
                    leadingSelection = selected && column == 0;
                    setForeground(DARK);
                    setFont(table.getFont());
                    String heading = table.getColumnName(column);
                    if (value instanceof Number quantity && (heading.equals("Tồn kho") || heading.equals("Còn")) && quantity.longValue() <= 10) {
                        setForeground(quantity.longValue() == 0 ? new Color(170, 70, 67) : ORANGE);
                        setFont(table.getFont().deriveFont(Font.BOLD));
                    }
                    setToolTipText(display == null ? null : display.toString());
                    getAccessibleContext().setAccessibleName(display == null ? "" : display.toString());
                    if (status != null) setText("");
                    setHorizontalAlignment(value instanceof Number || value instanceof Money ? RIGHT : LEFT);
                    return this;
                }
                @Override protected void paintComponent(Graphics graphics) {
                    super.paintComponent(graphics);
                    Graphics2D g = SoftTheme.smooth(graphics);
                    if (leadingSelection) { g.setColor(GREEN); g.fillRoundRect(0, 7, 3, getHeight() - 14, 3, 3); }
                    if (status != null) {
                        g.setFont(new Font("Segoe UI", Font.BOLD, 11));
                        FontMetrics metrics = g.getFontMetrics();
                        int available = Math.max(0, getWidth() - 24);
                        String text = status;
                        while (!text.isEmpty() && metrics.stringWidth(text) + 25 > available) text = text.substring(0, text.length() - 1);
                        if (!text.equals(status) && text.length() > 1) text = text.substring(0, text.length() - 1) + "…";
                        int width = Math.min(available, metrics.stringWidth(text) + 25);
                        int y = (getHeight() - 26) / 2;
                        g.setColor(tint); g.fillRoundRect(10, y, width, 26, 14, 14);
                        if (width > 20) {
                            g.setColor(ink); g.fillOval(18, y + 11, 5, 5);
                            g.drawString(text, 28, y + 17);
                        }
                    }
                    g.dispose();
                }
            };
            table.setDefaultRenderer(Object.class, renderer);
            table.setDefaultRenderer(Number.class, renderer);
            JScrollPane scroll = new JScrollPane(table);
            scroll.setColumnHeaderView(table.getTableHeader());
            scroll.setBorder(BorderFactory.createEmptyBorder());
            scroll.getViewport().setBackground(Color.WHITE);
            add(scroll, BorderLayout.CENTER);
            count.setBorder(new EmptyBorder(10, 2, 0, 0));
            add(count, BorderLayout.SOUTH);
        }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = SoftTheme.smooth(graphics);
            g.setColor(Color.WHITE); g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 18, 18);
            g.setColor(LINE); g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 18, 18);
            g.dispose(); super.paintComponent(graphics);
        }
        public void setRows(List<T> values) {
            List<T> replacement = List.copyOf(values);
            cells = replacement.stream().map(mapper).toList();
            rows = replacement;
            model.fireTableDataChanged();
            count.setText(rows.isEmpty() ? "Không có dữ liệu phù hợp." : number(rows.size()) + " kết quả");
        }
        public T selected() {
            int index = table.getSelectedRow();
            if (index < 0) throw new IllegalArgumentException("Vui lòng chọn một dòng trong danh sách.");
            return rows.get(table.convertRowIndexToModel(index));
        }
        public void onDoubleClick(Runnable action) {
            table.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && table.getSelectedRow() >= 0) act(table, action);
                }
            });
        }
    }
}
