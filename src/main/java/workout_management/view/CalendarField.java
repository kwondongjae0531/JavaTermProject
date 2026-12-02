
package workout_management.view;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import workout_management.domain.WorkoutRecord;
import workout_management.util.AppTheme;

public class CalendarField extends JTextField {

    private final boolean allowEmpty;
    private Set<LocalDate> recordedDates = Set.of();

    public void setRecordedDates(Collection<LocalDate> dates) {
        recordedDates = Set.copyOf(dates);
    }

    // 실제 저장된 세트가 한 개 이상 있는 날짜만 표시합니다.
    static Set<LocalDate> recordedDates(
            Collection<WorkoutRecord> records, Map<Long, Integer> counts) {
        Set<LocalDate> dates = new HashSet<>();
        for (WorkoutRecord record : records) {
            if (counts.getOrDefault(record.getRecordId(), 0) > 0)
                dates.add(record.getWorkoutDate());
        }
        return dates;
    }

    public CalendarField(LocalDate date, boolean allowEmpty) {

        this.allowEmpty = allowEmpty;

        setDate(date);
        setEditable(false);
        setCursor(new Cursor(Cursor.HAND_CURSOR));
        setToolTipText("클릭하여 날짜를 선택하세요.");

        addMouseListener(new MouseAdapter() {

            @Override
            public void mouseClicked(MouseEvent e) {
                if (isEnabled()) {
                    showCalendar();
                }
            }
        });

        getInputMap(WHEN_FOCUSED).put(
                KeyStroke.getKeyStroke("SPACE"), "calendar");

        getActionMap().put("calendar", new AbstractAction() {

            @Override
            public void actionPerformed(
                    java.awt.event.ActionEvent e) {

                showCalendar();
            }
        });
    }

    public LocalDate getDate() {

        return getText().isBlank()
                ? null : LocalDate.parse(getText());
    }

    public void setDate(LocalDate date) {

        setText(date == null ? "" : date.toString());
    }

    private void showCalendar() {

        LocalDate selected = getDate();

        LocalDate initial = selected == null
                ? LocalDate.now() : selected;

        YearMonth[] month = {YearMonth.from(initial)};

        JDialog dialog = new JDialog(
                SwingUtilities.getWindowAncestor(this),
                "날짜 선택",
                Dialog.ModalityType.APPLICATION_MODAL);

        JPanel root = new JPanel(
                new BorderLayout(0, 12));

        root.setBorder(
                new EmptyBorder(16, 18, 16, 18));

        root.setBackground(AppTheme.BG);

        // 상단 연도 및 월 선택
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);

        JLabel monthLabel = new JLabel(
                "", SwingConstants.CENTER);

        monthLabel.setFont(
                AppTheme.bold(17));

        monthLabel.setForeground(AppTheme.TEXT);
        JButton previous = new CalendarButton("‹", false, 34, 34);
        JButton next = new CalendarButton("›", false, 34, 34);
        previous.setFont(AppTheme.regular(23));
        next.setFont(AppTheme.regular(23));
        previous.setToolTipText("이전 달");
        next.setToolTipText("다음 달");
        previous.getAccessibleContext().setAccessibleName("이전 달");
        next.getAccessibleContext().setAccessibleName("다음 달");

        header.add(previous, BorderLayout.WEST);
        header.add(monthLabel, BorderLayout.CENTER);
        header.add(next, BorderLayout.EAST);

        root.add(header, BorderLayout.NORTH);

        // 달력 영역
        JPanel days = new JPanel(
                new GridLayout(7, 7, 3, 3));
        days.setOpaque(false);
        days.setPreferredSize(new Dimension(354, 284));

        Runnable render = () -> {

            days.removeAll();

            monthLabel.setText(
                    month[0].getYear() + "년 "
                            + month[0].getMonthValue() + "월");

            String[] weekdays = {
                    "일", "월", "화", "수",
                    "목", "금", "토"
            };

            for (String weekday : weekdays) {

                JLabel label = new JLabel(
                        weekday, SwingConstants.CENTER);

                label.setFont(AppTheme.regular(12));
                label.setForeground(AppTheme.MUTED);
                days.add(label);
            }

            int firstDay = month[0].atDay(1)
                    .getDayOfWeek().getValue() % 7;

            for (int i = 0; i < 42; i++) {

                int day = i - firstDay + 1;

                if (day < 1 ||
                        day > month[0].lengthOfMonth()) {

                    days.add(new JLabel(""));
                    continue;
                }

                LocalDate date = month[0].atDay(day);

                boolean recorded = recordedDates.contains(date);
                JButton dayButton = new DayButton(day, recorded,
                        date.equals(selected), date.equals(LocalDate.now()));
                dayButton.getAccessibleContext().setAccessibleName(
                        date.toString() + (recorded ? " · 운동한 날" : ""));
                if (recorded) dayButton.setToolTipText("운동한 날");

                dayButton.addActionListener(e -> {

                    setDate(date);
                    dialog.dispose();
                });

                days.add(dayButton);
            }

            days.revalidate();
            days.repaint();
        };

        previous.addActionListener(e -> {

            month[0] = month[0].minusMonths(1);
            render.run();
        });

        next.addActionListener(e -> {

            month[0] = month[0].plusMonths(1);
            render.run();
        });

        root.add(days, BorderLayout.CENTER);

        // 하단 버튼
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 0));
        bottom.setOpaque(false);

        JButton todayButton = new CalendarButton("오늘", true, 86, 34);
        JButton cancelButton = new CalendarButton("취소", false, 86, 34);

        todayButton.addActionListener(e -> {

            setDate(LocalDate.now());
            dialog.dispose();
        });

        cancelButton.addActionListener(
                e -> dialog.dispose());

        bottom.add(todayButton);

        if (allowEmpty) {

            JButton clearButton =
                    new CalendarButton("전체 날짜", false, 94, 34);

            clearButton.addActionListener(e -> {

                setDate(null);
                dialog.dispose();
            });

            bottom.add(clearButton);
        }

        bottom.add(cancelButton);

        JPanel footer = new JPanel(new BorderLayout(0, 10));
        footer.setOpaque(false);
        JPanel legend = new JPanel(new FlowLayout(FlowLayout.CENTER, 5, 0));
        legend.setOpaque(false);
        JLabel dot = new JLabel(new Icon() {
            public int getIconWidth() { return 7; }
            public int getIconHeight() { return 7; }
            public void paintIcon(Component c, Graphics graphics, int x, int y) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                        RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(AppTheme.GREEN);
                g.fillOval(x, y, 7, 7);
                g.dispose();
            }
        });
        JLabel legendText = new JLabel("운동한 날");
        legendText.setFont(AppTheme.regular(12));
        legendText.setForeground(AppTheme.MUTED);
        legend.add(dot);
        legend.add(legendText);
        legend.setVisible(!recordedDates.isEmpty());
        footer.add(legend, BorderLayout.NORTH);
        footer.add(bottom, BorderLayout.SOUTH);
        root.add(footer, BorderLayout.SOUTH);

        render.run();

        dialog.setContentPane(root);
        dialog.setDefaultCloseOperation(
                JDialog.DISPOSE_ON_CLOSE);

        dialog.pack();
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(this);
        dialog.setVisible(true);
    }

    // 기본 Look & Feel의 사각 배경 대신 둥근 배경을 직접 그립니다.
    private static class CalendarButton extends JButton {
        private final boolean primary;

        CalendarButton(String text, boolean primary, int width, int height) {
            super(text);
            this.primary = primary;
            setUI(new javax.swing.plaf.basic.BasicButtonUI());
            setPreferredSize(new Dimension(width, height));
            setFont(AppTheme.regular(13));
            setForeground(primary ? AppTheme.BG : AppTheme.TEXT);
            setOpaque(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setBorder(new EmptyBorder(0, 0, 0, 0));
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth() - 2, h = getHeight() - 2;
            g.setColor(primary ? (getModel().isPressed() ? AppTheme.MUTED : AppTheme.TEXT)
                    : (getModel().isRollover() || getModel().isPressed()
                    ? AppTheme.FIELD : AppTheme.CARD));
            g.fillRoundRect(1, 1, w, h, h, h);
            if (hasFocus()) {
                g.setColor(primary ? AppTheme.LINE : AppTheme.MUTED);
                g.drawRoundRect(2, 2, w - 2, h - 2, h - 2, h - 2);
            }
            g.dispose();
            super.paintComponent(graphics);
        }
    }

    private static final class DayButton extends JButton {
        private final boolean recorded;
        private final boolean selected;
        private final boolean today;

        DayButton(int day, boolean recorded, boolean selected, boolean today) {
            super(String.valueOf(day));
            this.recorded = recorded;
            this.selected = selected;
            this.today = today;
            setUI(new javax.swing.plaf.basic.BasicButtonUI());
            setPreferredSize(new Dimension(42, 38));
            setFont(today || selected ? AppTheme.bold(14) : AppTheme.regular(14));
            setForeground(AppTheme.TEXT);
            setOpaque(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setBorder(new EmptyBorder(0, 0, 7, 0));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
            int w = Math.min(42, getWidth() - 4);
            int h = getHeight() - 2;
            int x = (getWidth() - w) / 2;
            if (selected || getModel().isRollover() || getModel().isPressed()) {
                g.setColor(selected ? AppTheme.LINE : AppTheme.CARD);
                g.fillRoundRect(x, 1, w, h, 16, 16);
            }
            if (hasFocus()) {
                g.setColor(AppTheme.MUTED);
                g.drawRoundRect(x, 1, w - 1, h - 1, 16, 16);
            }
            g.dispose();
            super.paintComponent(graphics);
            if (recorded) {
                g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                        RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(AppTheme.GREEN);
                g.fillOval((getWidth() - 6) / 2, getHeight() - 9, 6, 6);
                g.dispose();
            }
        }
    }
}
