package dacn.ui;

import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import javax.swing.*;
import javax.swing.border.AbstractBorder;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.*;
import javax.swing.text.JTextComponent;

/** Lightweight Swing styling; no extra runtime library is required. */
public final class SoftTheme {
    private SoftTheme() { }

    static void install() {
        UIManager.put("ButtonUI", ButtonUI.class.getName());
        UIManager.put("TextFieldUI", FieldUI.class.getName());
        UIManager.put("PasswordFieldUI", PasswordUI.class.getName());
        UIManager.put("ComboBoxUI", ComboUI.class.getName());
        UIManager.put("ScrollBarUI", ScrollUI.class.getName());
        UIManager.put("TabbedPaneUI", TabsUI.class.getName());
        UIManager.put("Button.background", Color.WHITE);
        UIManager.put("Button.foreground", Ui.DARK);
        UIManager.put("Button.select", Ui.PALE);
        UIManager.put("TextField.background", Color.WHITE);
        UIManager.put("TextField.foreground", Ui.DARK);
        UIManager.put("TextField.inactiveForeground", Ui.MUTED);
        UIManager.put("PasswordField.background", Color.WHITE);
        UIManager.put("PasswordField.foreground", Ui.DARK);
        UIManager.put("ComboBox.background", Color.WHITE);
        UIManager.put("ComboBox.foreground", Ui.DARK);
        UIManager.put("ComboBox.selectionBackground", Ui.PALE);
        UIManager.put("ComboBox.selectionForeground", Ui.GREEN);
        UIManager.put("TabbedPane.background", Ui.BG);
        UIManager.put("TabbedPane.foreground", Ui.MUTED);
        UIManager.put("TabbedPane.selected", Color.WHITE);
        UIManager.put("TabbedPane.contentAreaColor", Ui.BG);
        UIManager.put("TabbedPane.focus", Ui.GREEN);
        UIManager.put("TabbedPane.tabInsets", new Insets(11, 16, 11, 16));
        UIManager.put("TabbedPane.contentBorderInsets", new Insets(12, 0, 0, 0));
        UIManager.put("TabbedPane.tabAreaInsets", new Insets(0, 0, 0, 0));
        UIManager.put("CheckBox.background", Ui.BG);
        UIManager.put("CheckBox.foreground", Ui.DARK);
        UIManager.put("CheckBox.icon", new CheckIcon());
        UIManager.put("ScrollBar.width", 11);
        UIManager.put("ScrollPane.border", BorderFactory.createEmptyBorder());
        UIManager.put("OptionPane.buttonPadding", 12);
        UIManager.put("OptionPane.okButtonText", "Đồng ý");
        UIManager.put("OptionPane.cancelButtonText", "Hủy");
        UIManager.put("OptionPane.yesButtonText", "Đồng ý");
        UIManager.put("OptionPane.noButtonText", "Không");
        UIManager.put("ToolTip.background", Ui.DARK);
        UIManager.put("ToolTip.foreground", Color.WHITE);
        UIManager.put("ToolTip.border", BorderFactory.createEmptyBorder(6, 9, 6, 9));
    }

    static Graphics2D smooth(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        return g;
    }

    static Color mix(Color a, Color b, float amount) {
        return new Color(Math.round(a.getRed() * (1 - amount) + b.getRed() * amount),
                Math.round(a.getGreen() * (1 - amount) + b.getGreen() * amount),
                Math.round(a.getBlue() * (1 - amount) + b.getBlue() * amount));
    }

    static final class RoundBorder extends AbstractBorder {
        private final int radius;
        private final Insets padding;
        private final Color line;
        RoundBorder(int radius, Color line, Insets padding) {
            this.radius = radius; this.line = line; this.padding = padding;
        }
        @Override public Insets getBorderInsets(Component c) { return (Insets) padding.clone(); }
        @Override public Insets getBorderInsets(Component c, Insets insets) {
            insets.set(padding.top, padding.left, padding.bottom, padding.right);
            return insets;
        }
        @Override public void paintBorder(Component c, Graphics graphics, int x, int y, int width, int height) {
            Graphics2D g = smooth(graphics);
            boolean focus = c.isFocusOwner();
            g.setColor(focus ? Ui.GREEN : line);
            g.setStroke(new BasicStroke(focus ? 1.6f : 1f));
            g.draw(new RoundRectangle2D.Float(x + 1, y + 1, width - 3, height - 3, radius, radius));
            g.dispose();
        }
    }

    public static final class ButtonUI extends BasicButtonUI {
        public static ComponentUI createUI(JComponent component) { return new ButtonUI(); }
        @Override protected void installDefaults(AbstractButton button) {
            super.installDefaults(button);
            button.setOpaque(false);
            button.setContentAreaFilled(false);
            button.setRolloverEnabled(true);
            button.setBorder(new RoundBorder(12, Ui.LINE, new Insets(9, 15, 9, 15)));
            button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }
        @Override public void paint(Graphics graphics, JComponent component) {
            AbstractButton button = (AbstractButton) component;
            Graphics2D g = smooth(graphics);
            Color background = button.getBackground();
            if (!button.isEnabled()) background = mix(background, Ui.BG, .65f);
            else if (button.getModel().isPressed()) background = mix(background, Ui.GREEN, .18f);
            else if (button.getModel().isRollover()) background = mix(background, Ui.GREEN, .08f);
            g.setColor(background);
            g.fillRoundRect(1, 1, component.getWidth() - 2, component.getHeight() - 2, 12, 12);
            if (button.isFocusOwner()) {
                g.setColor(Ui.GREEN);
                g.setStroke(new BasicStroke(1.5f));
                g.drawRoundRect(2, 2, component.getWidth() - 5, component.getHeight() - 5, 10, 10);
            }
            super.paint(g, component);
            g.dispose();
        }
    }

    private static void prepareField(JTextComponent field) {
        field.setOpaque(false);
        field.setBorder(new RoundBorder(12, Ui.LINE, new Insets(10, 12, 10, 12)));
        field.setSelectionColor(Ui.PALE);
        field.setSelectedTextColor(Ui.DARK);
        field.setCaretColor(Ui.GREEN);
    }
    private static void fieldBackground(Graphics graphics, JTextComponent field) {
        Graphics2D g = smooth(graphics);
        g.setColor(!field.isEnabled() || !field.isEditable() ? new Color(238, 243, 241) : field.getBackground());
        g.fillRoundRect(1, 1, field.getWidth() - 2, field.getHeight() - 2, 12, 12);
        g.dispose();
    }
    public static final class FieldUI extends BasicTextFieldUI {
        public static ComponentUI createUI(JComponent component) { return new FieldUI(); }
        @Override protected void installDefaults() { super.installDefaults(); prepareField(getComponent()); }
        @Override protected void paintSafely(Graphics graphics) {
            fieldBackground(graphics, getComponent()); super.paintSafely(graphics);
            JTextComponent field = getComponent();
            Object hint = field.getClientProperty("minimart.hint");
            if (hint instanceof String text && field.getDocument().getLength() == 0) {
                Graphics2D g = smooth(graphics);
                Rectangle bounds = getVisibleEditorRect();
                if (bounds != null) {
                    g.clip(bounds); g.setFont(field.getFont()); g.setColor(Ui.MUTED);
                    FontMetrics metrics = g.getFontMetrics();
                    g.drawString(text, bounds.x + 1, bounds.y + (bounds.height - metrics.getHeight()) / 2 + metrics.getAscent());
                }
                g.dispose();
            }
        }
    }
    public static final class PasswordUI extends BasicPasswordFieldUI {
        public static ComponentUI createUI(JComponent component) { return new PasswordUI(); }
        @Override protected void installDefaults() { super.installDefaults(); prepareField(getComponent()); }
        @Override protected void paintSafely(Graphics graphics) {
            fieldBackground(graphics, getComponent()); super.paintSafely(graphics);
        }
    }

    public static final class ComboUI extends BasicComboBoxUI {
        public static ComponentUI createUI(JComponent component) { return new ComboUI(); }
        @Override protected void installDefaults() {
            super.installDefaults();
            comboBox.setOpaque(false);
            comboBox.setBorder(new RoundBorder(12, Ui.LINE, new Insets(6, 7, 6, 7)));
            comboBox.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }
        @Override protected JButton createArrowButton() {
            return new JButton() {
                { setBorder(BorderFactory.createEmptyBorder()); setPreferredSize(new Dimension(24, 22)); }
                @Override public void paintComponent(Graphics graphics) {
                    Graphics2D g = smooth(graphics);
                    g.setColor(isEnabled() ? Ui.MUTED : Ui.LINE);
                    g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    int x = getWidth() / 2, y = getHeight() / 2;
                    g.drawLine(x - 4, y - 2, x, y + 2); g.drawLine(x, y + 2, x + 4, y - 2);
                    g.dispose();
                }
            };
        }
        @Override public void paint(Graphics graphics, JComponent component) {
            Graphics2D g = smooth(graphics);
            g.setColor(component.isEnabled() ? Color.WHITE : Ui.BG);
            g.fillRoundRect(1, 1, component.getWidth() - 2, component.getHeight() - 2, 12, 12);
            super.paint(g, component); g.dispose();
        }
        @Override public void paintCurrentValueBackground(Graphics g, Rectangle bounds, boolean focus) { }
        @Override protected ListCellRenderer<Object> createRenderer() {
            return new DefaultListCellRenderer() {
                { putClientProperty("html.disable", Boolean.TRUE); }
                @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                        boolean selected, boolean focus) {
                    super.getListCellRendererComponent(list, value, index, selected && index >= 0, false);
                    setBorder(BorderFactory.createEmptyBorder(index < 0 ? 1 : 7, 5, index < 0 ? 1 : 7, 5));
                    setForeground(selected && index >= 0 ? Ui.GREEN : Ui.DARK);
                    setOpaque(index >= 0);
                    if (selected) setBackground(Ui.PALE);
                    return this;
                }
            };
        }
    }

    public static final class ScrollUI extends BasicScrollBarUI {
        public static ComponentUI createUI(JComponent component) { return new ScrollUI(); }
        @Override protected void configureScrollBarColors() { trackColor = Ui.BG; thumbColor = new Color(197, 214, 207); }
        @Override protected JButton createDecreaseButton(int orientation) { return noArrow(); }
        @Override protected JButton createIncreaseButton(int orientation) { return noArrow(); }
        private JButton noArrow() {
            JButton button = new JButton();
            button.setPreferredSize(new Dimension(0, 0));
            button.setMinimumSize(new Dimension(0, 0));
            button.setMaximumSize(new Dimension(0, 0));
            return button;
        }
        @Override protected void paintTrack(Graphics graphics, JComponent component, Rectangle bounds) {
            graphics.setColor(trackColor); graphics.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
        }
        @Override protected void paintThumb(Graphics graphics, JComponent component, Rectangle bounds) {
            if (bounds.isEmpty()) return;
            Graphics2D g = smooth(graphics);
            g.setColor(isThumbRollover() ? Ui.MUTED : thumbColor);
            g.fillRoundRect(bounds.x + 2, bounds.y + 2, Math.max(4, bounds.width - 4), Math.max(4, bounds.height - 4), 8, 8);
            g.dispose();
        }
    }

    public static final class TabsUI extends BasicTabbedPaneUI {
        public static ComponentUI createUI(JComponent component) { return new TabsUI(); }
        @Override protected void installDefaults() { super.installDefaults(); tabPane.setOpaque(false); }
        @Override protected void paintTabBackground(Graphics graphics, int placement, int index,
                int x, int y, int width, int height, boolean selected) {
            Graphics2D g = smooth(graphics);
            g.setColor(selected ? Ui.PALE : Ui.BG);
            g.fillRoundRect(x, y + 2, width - 4, height - 4, 12, 12);
            g.dispose();
        }
        @Override protected void paintTabBorder(Graphics g, int placement, int index, int x, int y, int w, int h, boolean selected) { }
        @Override protected void paintContentBorder(Graphics g, int placement, int selectedIndex) { }
        @Override protected void paintFocusIndicator(Graphics graphics, int placement, Rectangle[] rects, int index,
                Rectangle iconRect, Rectangle textRect, boolean selected) {
            if (!tabPane.hasFocus() || !selected) return;
            Rectangle r = rects[index];
            graphics.setColor(Ui.GREEN); graphics.drawRoundRect(r.x + 2, r.y + 4, r.width - 8, r.height - 8, 10, 10);
        }
        @Override protected void paintText(Graphics g, int placement, Font font, FontMetrics metrics, int index,
                String title, Rectangle bounds, boolean selected) {
            g.setFont(font.deriveFont(selected ? Font.BOLD : Font.PLAIN));
            g.setColor(selected ? Ui.GREEN : Ui.MUTED);
            g.drawString(title, bounds.x, bounds.y + metrics.getAscent());
        }
    }

    private static final class CheckIcon implements Icon {
        @Override public int getIconWidth() { return 18; }
        @Override public int getIconHeight() { return 18; }
        @Override public void paintIcon(Component c, Graphics graphics, int x, int y) {
            AbstractButton button = (AbstractButton) c;
            Graphics2D g = smooth(graphics);
            g.setColor(button.isSelected() ? Ui.GREEN : Color.WHITE);
            g.fillRoundRect(x + 1, y + 1, 15, 15, 5, 5);
            g.setColor(button.isFocusOwner() ? Ui.GREEN : Ui.LINE);
            g.drawRoundRect(x + 1, y + 1, 15, 15, 5, 5);
            if (button.isSelected()) {
                g.setColor(Color.WHITE); g.setStroke(new BasicStroke(1.8f));
                g.drawLine(x + 4, y + 8, x + 7, y + 11); g.drawLine(x + 7, y + 11, x + 13, y + 5);
            }
            g.dispose();
        }
    }
}
