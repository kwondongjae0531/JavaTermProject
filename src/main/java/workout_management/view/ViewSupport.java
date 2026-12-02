package workout_management.view;

import workout_management.util.AppTheme;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicMenuItemUI;
import java.awt.*;
import java.awt.event.ActionEvent;

import static workout_management.util.AppTheme.*;

/** Shared low-emphasis states and keyboard behavior for the main views. */
final class ViewSupport {
    private ViewSupport() { }

    static JPanel emptyState(String iconType, String message) {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(new EmptyBorder(30, 12, 30, 12));
        JLabel icon = new JLabel(new NavigationIcon(iconType));
        icon.setForeground(MUTED);
        icon.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel title = new JLabel(message);
        title.setFont(AppTheme.regular(BODY));
        title.setForeground(MUTED);
        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        panel.add(icon);
        panel.add(Box.createVerticalStrut(12));
        panel.add(title);
        return panel;
    }

    static void clearSearchOnEscape(JTextField field) {
        field.getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke("ESCAPE"), "clearSearch");
        field.getActionMap().put("clearSearch", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) {
                if (!field.getText().isEmpty()) field.setText("");
            }
        });
    }
    /** Compact action menu; Swing still handles keyboard navigation and dismissal. */
    static JPopupMenu actionMenu() {
        JPopupMenu menu = new JPopupMenu() {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(FIELD);
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 16, 16);
                g.setColor(LINE);
                g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 16, 16);
                g.dispose();
            }
        };
        menu.setBackground(FIELD);
        menu.setOpaque(false);
        menu.setBorder(new EmptyBorder(5, 5, 5, 5));
        return menu;
    }

    static JMenuItem actionItem(String text, String iconType, boolean destructive, Runnable action) {
        Color foreground = destructive ? RED : TEXT;
        JMenuItem item = new JMenuItem(text, new ActionIcon(iconType, destructive ? RED : MUTED));
        item.setUI(new BasicMenuItemUI() {
            @Override protected void paintBackground(Graphics graphics, JMenuItem menuItem, Color bgColor) {
                if (!menuItem.isArmed() && !menuItem.isSelected()) return;
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(destructive ? RED_BG : LINE);
                g.fillRoundRect(0, 1, menuItem.getWidth(), menuItem.getHeight() - 2, 10, 10);
                g.dispose();
            }
            @Override protected void installDefaults() {
                super.installDefaults();
                selectionForeground = foreground;
            }
        });
        item.setOpaque(false);
        item.setForeground(foreground);
        item.setFont(AppTheme.regular(13));
        item.setIconTextGap(9);
        item.setBorder(new EmptyBorder(6, 10, 6, 12));
        item.setPreferredSize(new Dimension(Math.max(154, item.getPreferredSize().width), 34));
        item.addActionListener(e -> action.run());
        return item;
    }

    static void actionSeparator(JPopupMenu menu) {
        JPopupMenu.Separator separator = new JPopupMenu.Separator() {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(LINE);
                g.drawLine(10, getHeight() / 2, getWidth() - 11, getHeight() / 2);
            }
        };
        separator.setOpaque(false);
        separator.setPreferredSize(new Dimension(1, 7));
        menu.add(separator);
    }

    private static final class ActionIcon implements Icon {
        private final String type;
        private final Color color;
        ActionIcon(String type, Color color) { this.type = type; this.color = color; }
        @Override public int getIconWidth() { return 16; }
        @Override public int getIconHeight() { return 16; }
        @Override public void paintIcon(Component c, Graphics graphics, int x, int y) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.translate(x, y);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(color);
            switch (type) {
                case "edit" -> {
                    g.drawLine(3, 10, 11, 2); g.drawLine(11, 2, 14, 5);
                    g.drawLine(14, 5, 6, 13); g.drawLine(6, 13, 2, 14); g.drawLine(2, 14, 3, 10);
                    g.drawLine(9, 4, 12, 7);
                }
                case "compare" -> {
                    g.drawLine(2, 13, 2, 3); g.drawLine(2, 13, 14, 13);
                    g.drawPolyline(new int[]{4, 7, 10, 14}, new int[]{10, 6, 9, 3}, 4);
                }
                case "detail" -> {
                    g.drawRoundRect(3, 2, 10, 12, 3, 3);
                    g.drawLine(5, 5, 11, 5); g.drawLine(5, 8, 11, 8); g.drawLine(5, 11, 9, 11);
                }
                case "delete" -> {
                    g.drawLine(2, 4, 14, 4); g.drawLine(6, 2, 10, 2);
                    g.drawRoundRect(4, 5, 8, 9, 2, 2); g.drawLine(7, 7, 7, 12); g.drawLine(9, 7, 9, 12);
                }
                case "select" -> {
                    g.drawRoundRect(2, 2, 12, 12, 3, 3);
                    g.drawPolyline(new int[]{5, 7, 11}, new int[]{8, 10, 6}, 3);
                }
                default -> { g.drawLine(3, 8, 13, 8); g.drawLine(8, 3, 8, 13); }
            }
            g.dispose();
        }
    }
}
