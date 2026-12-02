package workout_management.view;

import workout_management.controller.WorkoutController;
import workout_management.domain.*;
import workout_management.util.AppTheme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import javax.swing.event.DocumentListener;
import javax.swing.event.DocumentEvent;
import java.util.function.LongConsumer;
import java.util.prefs.Preferences;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.List;

import static workout_management.util.AppTheme.*;

public class StatisticsDialog extends JPanel {

    private final List<Session> sessions = new ArrayList<>();
    private final Map<Long, Exercise> exercises = new HashMap<>();

    private final JComboBox<String> partCombo = new JComboBox<>();
    private final JComboBox<Exercise> exerciseCombo = new JComboBox<>();
    private final JButton exercisePicker = new ExercisePickerButton();
    private final JLabel unitLabel = label("", 11, MUTED);
    private final JPanel recentRows = vertical();
    private JPanel recentSection;
    private final JButton recentToggle = button("전체 보기  ›");
    private final Set<Long> favorites = new HashSet<>();
    private final LongConsumer openRecord;
    private boolean showAllRecent;
    private List<Session> recentSessions = List.of();
    private boolean recentBodyweight;

    private final JLabel daysValue = bold("0", 22, TEXT);
    private final JLabel setsValue = bold("0", 22, TEXT);
    private final JLabel exercisesValue = bold("0", 22, TEXT);

    private final JLabel graphTitle = label("", 11, MUTED);
    private final JLabel currentValue = bold("—", 26, TEXT);
    private final JLabel difference = label("", 11, MUTED);
    private final JLabel graphCaption = label("", 11, MUTED);

    private final JLabel bestTitle =
            label("최고 중량", 12, MUTED);

    private final JLabel bestWeight = bold("—", 22, TEXT);
    private final JLabel bestReps = bold("—", 22, TEXT);

    private final JButton weekButton = button("1주");
    private final JButton monthButton = button("1개월");
    private final JButton allButton = button("전체");

    private final JButton weightButton = button("최고 중량");
    private final JButton volumeButton = button("운동량");

    private final Graph graph = new Graph();

    private int period = 30;
    private boolean volumeMode;
    private boolean updating;

    // 같은 로그인 세션에서 탭을 이동해도 마지막 조회 조건을 유지
    record ViewState(int period, boolean volumeMode, String part, Long exerciseId) {}

    ViewState viewState() {
        Exercise exercise = (Exercise) exerciseCombo.getSelectedItem();
        return new ViewState(period, volumeMode, (String) partCombo.getSelectedItem(),
                exercise == null ? null : exercise.getExerciseId());
    }

    void restoreViewState(ViewState state) {
        if (state == null) return;
        period = state.period();
        volumeMode = state.volumeMode();
        if (state.part() != null) {
            for (int i = 0; i < partCombo.getItemCount(); i++) {
                if (state.part().equals(partCombo.getItemAt(i))) {
                    partCombo.setSelectedIndex(i);
                    break;
                }
            }
        }
        updateExerciseCombo();
        for (int i = 0; i < exerciseCombo.getItemCount(); i++) {
            if (Objects.equals(state.exerciseId(), exerciseCombo.getItemAt(i).getExerciseId())) {
                exerciseCombo.setSelectedIndex(i);
                break;
            }
        }
        refresh();
    }

    private record Session(
            long recordId, LocalDate date,
            Exercise exercise,
            List<SetRecord> sets) {}

    private record Point(
            long recordId, LocalDate date,
            double value) {}

    public StatisticsDialog(
            Window owner,
            WorkoutController controller) throws java.sql.SQLException {
        this(owner, controller, id -> {});
    }

    public StatisticsDialog(Window owner, WorkoutController controller,
                            LongConsumer openRecord) throws java.sql.SQLException {
        super(new BorderLayout(0, 10));

        setBackground(BG);

        this.openRecord = openRecord;
        loadData(controller);
        try {
            Preferences preferences = Preferences.userNodeForPackage(WorkoutDayDialog.class)
                    .node("favorites").node(Long.toString(controller.getMemberId()));
            for (Long id : exercises.keySet())
                if (preferences.getBoolean(Long.toString(id), false)) favorites.add(id);
        } catch (RuntimeException ignored) { }
        graph.onOpen = openRecord;

        JLabel title = bold("통계", PAGE_TITLE, TEXT);

        add(title, BorderLayout.NORTH);

        JPanel content = new ScrollContent();

        content.add(createPeriodSelector());
        content.add(Box.createVerticalStrut(8));

        content.add(createSummary());
        content.add(Box.createVerticalStrut(10));

        content.add(createExerciseSelector());
        content.add(Box.createVerticalStrut(10));

        content.add(createGraphCard());
        content.add(Box.createVerticalStrut(14));
        content.add(sectionHeading("역대 최고 기록"));
        content.add(Box.createVerticalStrut(7));
        content.add(createBestCard());
        content.add(Box.createVerticalStrut(14));
        recentSection = createRecentCard();
        content.add(recentSection);
        content.add(Box.createVerticalStrut(8));

        JScrollPane scroll = new JScrollPane(content);

        scroll.setBorder(null);
        scroll.getViewport().setBackground(BG);

        scroll.setHorizontalScrollBarPolicy(
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

        scroll.getVerticalScrollBar().setUnitIncrement(20);

        add(scroll, BorderLayout.CENTER);

        alignLeft(content);

        updateExerciseCombo();
        refresh();
    }

    // 운동 데이터 불러오기

    private void loadData(
            WorkoutController controller)
            throws java.sql.SQLException {

        for (Exercise exercise : controller.getExercises()) {

            exercises.put(exercise.getExerciseId(), exercise);
        }

        Map<Long, ArrayList<SetRecord>> allSets = controller.getAllSets();
        for (WorkoutRecord record : controller.getRecords()) {

            if (record.getWorkoutDate().isAfter(LocalDate.now()))
                continue;

            Exercise exercise =
                    exercises.get(record.getExerciseId());

            if (exercise == null) continue;

            List<SetRecord> sets = allSets.get(record.getRecordId());
            if (sets == null) continue;

            if (sets.isEmpty()) continue;

            sessions.add(new Session(
                    record.getRecordId(), record.getWorkoutDate(), exercise, sets));
        }

        sessions.sort(Comparator.comparing(Session::date));
    }

    // 기간 선택

    private JPanel createPeriodSelector() {

        RoundedPanel panel = new RoundedPanel(CARD, 18);

        panel.setLayout(new GridLayout(1, 3, 4, 0));
        panel.setBorder(new EmptyBorder(4, 4, 4, 4));

        weekButton.addActionListener(e -> changePeriod(7));
        monthButton.addActionListener(e -> changePeriod(30));
        allButton.addActionListener(e -> changePeriod(0));

        panel.add(weekButton);
        panel.add(monthButton);
        panel.add(allButton);

        fullWidth(panel, 40);

        return panel;
    }

    private void changePeriod(int value) {

        period = value;

        refresh();
    }

    // 전체 운동 요약

    private JPanel createSummary() {

        RoundedPanel panel = new RoundedPanel(CARD, CARD_ARC);

        panel.setLayout(new GridLayout(1, 3, 6, 0));

        panel.setBorder(new EmptyBorder(12, 8, 12, 8));

        panel.add(metric("운동 일수", daysValue));
        panel.add(metric("총 세트", setsValue));
        panel.add(metric("운동 종목", exercisesValue));

        fullWidth(panel, 76);

        return panel;
    }

    private JPanel metric(String name, JLabel value) {

        JPanel panel = vertical();

        JLabel title = label(name, 12, MUTED);

        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        value.setAlignmentX(Component.CENTER_ALIGNMENT);

        panel.add(title);
        panel.add(Box.createVerticalStrut(5));
        panel.add(value);

        return panel;
    }

    // 부위와 운동 종목을 한 줄에 배치

    private JPanel createExerciseSelector() {

        JPanel panel = new JPanel(new BorderLayout(8, 0));

        panel.setOpaque(false);

        partCombo.addItem("전체 부위");

        String[] parts = {
                "가슴", "등", "하체", "어깨", "팔", "복근"
        };

        Set<String> availableParts = new HashSet<>();

        for (Session session : sessions) {

            availableParts.add(
                    session.exercise().getBodyPart());
        }

        for (String part : parts) {

            if (availableParts.contains(part))
                partCombo.addItem(part);
        }

        styleCombo(partCombo);
        styleCombo(exerciseCombo);

        partCombo.setPreferredSize(new Dimension(110, 36));

        partCombo.addActionListener(e -> {

            if (!updating) updateExerciseCombo();
        });

        exerciseCombo.addActionListener(e -> {

            if (!updating) refresh();
        });

        exerciseCombo.setRenderer(new DefaultListCellRenderer() {

            @Override
            public Component getListCellRendererComponent(
                    JList<?> list,
                    Object value,
                    int index,
                    boolean selected,
                    boolean focused) {

                Object text = value instanceof Exercise exercise
                        ? exercise.getExerciseName() : "운동 선택";

                return super.getListCellRendererComponent(
                        list, text, index, selected, focused);
            }
        });

        panel.add(partCombo, BorderLayout.WEST);
        exercisePicker.addActionListener(e -> showExercisePicker());
        panel.add(exercisePicker, BorderLayout.CENTER);

        fullWidth(panel, 36);

        return panel;
    }

    private void updateExerciseCombo() {

        updating = true;

        Exercise previous =
                (Exercise) exerciseCombo.getSelectedItem();

        String part = (String) partCombo.getSelectedItem();

        LinkedHashMap<Long, Exercise> available =
                new LinkedHashMap<>();

        // 최근 운동한 종목부터 표시

        for (int i = sessions.size() - 1; i >= 0; i--) {

            Exercise exercise = sessions.get(i).exercise();

            if (!"전체 부위".equals(part)
                    && !exercise.getBodyPart().equals(part))
                continue;

            available.putIfAbsent(
                    exercise.getExerciseId(), exercise);
        }

        exerciseCombo.removeAllItems();

        Exercise restore = null;

        List<Exercise> ordered = new ArrayList<>(available.values());
        ordered.sort(Comparator.comparing(e -> !favorites.contains(e.getExerciseId())));
        for (Exercise exercise : ordered) {

            exerciseCombo.addItem(exercise);

            if (previous != null
                    && previous.getExerciseId()
                    == exercise.getExerciseId()) {

                restore = exercise;
            }
        }

        if (restore != null) {

            exerciseCombo.setSelectedItem(restore);

        } else if (exerciseCombo.getItemCount() > 0) {

            exerciseCombo.setSelectedIndex(0);
        }

        exerciseCombo.setEnabled(
                exerciseCombo.getItemCount() > 0);

        updating = false;

        refresh();
    }

    // 검색 가능한 운동 선택: 현재 필터는 확정할 때만 변경한다.
    private void showExercisePicker() {
        if (sessions.isEmpty()) return;
        Window owner = SwingUtilities.getWindowAncestor(this);
        JDialog dialog = new JDialog(owner, "운동 선택", Dialog.ModalityType.APPLICATION_MODAL);
        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBackground(BG);
        root.setBorder(new EmptyBorder(16, 16, 16, 16));
        JPanel top = vertical();
        JTextField search = new JTextField();
        search.setFont(AppTheme.regular(13));
        search.setBackground(FIELD);
        search.setForeground(TEXT);
        search.setCaretColor(TEXT);
        search.putClientProperty("JTextField.placeholderText", "운동 검색");
        search.putClientProperty("JComponent.roundRect", true);
        fullWidth(search, 38);
        ViewSupport.clearSearchOnEscape(search);
        JComboBox<String> part = new JComboBox<>();
        for (int i = 0; i < partCombo.getItemCount(); i++) part.addItem(partCombo.getItemAt(i));
        part.setSelectedItem(partCombo.getSelectedItem());
        styleCombo(part);
        fullWidth(part, 36);
        top.add(search);
        top.add(Box.createVerticalStrut(8));
        top.add(part);
        root.add(top, BorderLayout.NORTH);
        DefaultListModel<Exercise> model = new DefaultListModel<>();
        JList<Exercise> list = new JList<>(model);
        list.setBackground(BG);
        list.setForeground(TEXT);
        list.setSelectionBackground(FIELD);
        list.setSelectionForeground(TEXT);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFixedCellHeight(52);
        list.setCellRenderer((items, exercise, index, selected, focus) -> {
            RoundedPanel row = new RoundedPanel(selected ? FIELD : CARD, 16);
            row.setLayout(new BorderLayout(8, 0));
            row.setBorder(new EmptyBorder(5, 12, 5, 12));
            JPanel names = vertical();
            names.add(label(exercise.getExerciseName(), 13, TEXT));
            names.add(label(exercise.getBodyPart(), 11, MUTED));
            row.add(names, BorderLayout.CENTER);
            if (favorites.contains(exercise.getExerciseId())) row.add(label("★", 14, MUTED), BorderLayout.EAST);
            return row;
        });
        JScrollPane scroll = new JScrollPane(list);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(BG);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        root.add(scroll, BorderLayout.CENTER);
        JButton choose = button("선택");
        styleActive(choose, true);
        fullWidth(choose, 42);
        JLabel hint = label("즐겨찾기 · 최근 운동 순", 11, MUTED);
        JPanel bottom = vertical();
        bottom.add(hint);
        bottom.add(Box.createVerticalStrut(8));
        bottom.add(choose);
        root.add(bottom, BorderLayout.SOUTH);
        Runnable apply = () -> {
            Exercise picked = list.getSelectedValue();
            if (picked == null) return;
            partCombo.setSelectedItem(part.getSelectedItem());
            for (int i = 0; i < exerciseCombo.getItemCount(); i++) {
                if (exerciseCombo.getItemAt(i).getExerciseId() == picked.getExerciseId()) {
                    exerciseCombo.setSelectedIndex(i);
                    break;
                }
            }
            dialog.dispose();
        };
        Runnable filter = () -> {
            Long previous = list.getSelectedValue() == null ? null : list.getSelectedValue().getExerciseId();
            String q = search.getText().strip().toLowerCase(Locale.ROOT);
            String bodyPart = (String) part.getSelectedItem();
            LinkedHashMap<Long, Exercise> available = new LinkedHashMap<>();
            for (int i = sessions.size()-1; i >= 0; i--) {
                Exercise ex = sessions.get(i).exercise();
                if (!"전체 부위".equals(bodyPart) && !ex.getBodyPart().equals(bodyPart)) continue;
                if (!ex.getExerciseName().toLowerCase(Locale.ROOT).contains(q)) continue;
                available.putIfAbsent(ex.getExerciseId(), ex);
            }
            List<Exercise> ordered = new ArrayList<>(available.values());
            ordered.sort(Comparator.comparing(ex -> !favorites.contains(ex.getExerciseId())));
            model.clear();
            for (Exercise ex : ordered) model.addElement(ex);
            int selected = -1;
            for (int i = 0; i < model.size(); i++) if (Objects.equals(previous, model.get(i).getExerciseId())) selected = i;
            if (model.size() > 0) list.setSelectedIndex(selected < 0 ? 0 : selected);
            hint.setText(model.isEmpty() ? "검색 결과가 없어요." : "즐겨찾기 · 최근 운동 순");
            choose.setEnabled(!model.isEmpty());
        };
        search.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { filter.run(); }
            public void removeUpdate(DocumentEvent e) { filter.run(); }
            public void changedUpdate(DocumentEvent e) { filter.run(); }
        });
        part.addActionListener(e -> filter.run());
        choose.addActionListener(e -> apply.run());
        search.addActionListener(e -> apply.run());
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int i = list.locationToIndex(e.getPoint());
                if (e.getClickCount() == 2 && i >= 0 && list.getCellBounds(i,i).contains(e.getPoint())) apply.run();
            }
        });
        list.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "chooseExercise");
        list.getActionMap().put("chooseExercise", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { apply.run(); }
        });
        list.addListSelectionListener(e -> choose.setEnabled(list.getSelectedValue() != null));
        filter.run();
        Exercise selected = (Exercise) exerciseCombo.getSelectedItem();
        if (selected != null) for (int i=0;i<model.size();i++)
            if (model.get(i).getExerciseId() == selected.getExerciseId()) { list.setSelectedIndex(i); list.ensureIndexIsVisible(i); break; }
        dialog.setContentPane(root);
        dialog.setSize(370, 490);
        dialog.setLocationRelativeTo(this);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        SwingUtilities.invokeLater(search::requestFocusInWindow);
        dialog.setVisible(true);
    }

    // 그래프와 최고 기록 통합 카드

    private JPanel createGraphCard() {

        RoundedPanel card = new RoundedPanel(CARD, CARD_ARC);

        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));

        card.setBorder(new EmptyBorder(12, 14, 11, 14));

        RoundedPanel selector =
                new RoundedPanel(FIELD, 16);

        selector.setLayout(new GridLayout(1, 2, 4, 0));
        selector.setBorder(new EmptyBorder(3, 3, 3, 3));

        weightButton.addActionListener(e -> {

            volumeMode = false;
            refresh();
        });

        volumeButton.addActionListener(e -> {

            volumeMode = true;
            refresh();
        });

        selector.add(weightButton);
        selector.add(volumeButton);

        fullWidth(selector, 34);

        card.add(selector);
        card.add(Box.createVerticalStrut(10));

        card.add(graphTitle);
        card.add(Box.createVerticalStrut(4));

        JPanel valueRow = new JPanel(new BorderLayout(8, 0));

        valueRow.setOpaque(false);

        JPanel numberRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        numberRow.setOpaque(false);
        numberRow.add(currentValue);
        numberRow.add(unitLabel);
        valueRow.add(numberRow, BorderLayout.CENTER);
        valueRow.add(difference, BorderLayout.EAST);

        fullWidth(valueRow, 34);

        card.add(valueRow);
        card.add(Box.createVerticalStrut(4));

        card.add(graph);

        card.add(Box.createVerticalStrut(4));
        card.add(graphCaption);

        alignLeft(card);

        return card;
    }

    private JLabel sectionHeading(String text) { return bold(text, 15, TEXT); }

    private JPanel createBestCard() {
        JPanel cards = new JPanel(new GridLayout(1, 2, 8, 0));
        cards.setOpaque(false);
        cards.add(bestMetric(bestTitle, bestWeight));
        cards.add(bestMetric(label("한 세트 최다 반복", 12, MUTED), bestReps));
        fullWidth(cards, 75);
        return cards;
    }

    private JPanel bestMetric(JLabel title, JLabel value) {
        RoundedPanel card = new RoundedPanel(CARD, CARD_ARC);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(12, 12, 10, 12));
        card.add(title);
        card.add(Box.createVerticalStrut(5));
        card.add(value);
        return card;
    }

    private JPanel createRecentCard() {
        JPanel outer = vertical();
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(sectionHeading("최근 운동"), BorderLayout.WEST);
        recentToggle.setForeground(MUTED);
        recentToggle.setBackground(BG);
        recentToggle.addActionListener(e -> { showAllRecent = !showAllRecent; renderRecent(); });
        header.add(recentToggle, BorderLayout.EAST);
        fullWidth(header, 30);
        outer.add(header);
        outer.add(Box.createVerticalStrut(6));
        RoundedPanel card = new RoundedPanel(CARD, CARD_ARC);
        card.setLayout(new BorderLayout());
        card.setBorder(new EmptyBorder(6, 12, 6, 12));
        card.add(recentRows);
        outer.add(card);
        outer.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        return outer;
    }

    private void renderRecent() {
        recentRows.removeAll();
        if (recentSection != null) recentSection.setVisible(!recentSessions.isEmpty());
        recentToggle.setVisible(recentSessions.size() > 3);
        recentToggle.setText(showAllRecent ? "접기" : "전체 보기  ›");
        if (recentSessions.isEmpty()) {
            JLabel empty = label("선택한 기간에 운동 기록이 없어요.", 12, MUTED);
            empty.setBorder(new EmptyBorder(14, 0, 14, 0));
            recentRows.add(empty);
        } else {
            int limit = showAllRecent ? recentSessions.size() : Math.min(3, recentSessions.size());
            String unit = recentBodyweight ? "회" : "kg";
            for (int i=0; i<limit; i++) {
                Session session = recentSessions.get(i);
                if (i > 0) recentRows.add(divider());
                JButton row = button("");
                row.setLayout(new BorderLayout(8,0));
                row.setBorder(new EmptyBorder(9, 4, 9, 4));
                JPanel left = vertical();
                left.add(bold(session.date().format(DateTimeFormatter.ofPattern("yyyy.MM.dd")), 13, TEXT));
                left.add(label(session.sets().size() + "세트", 11, MUTED));
                JPanel right = vertical();
                JLabel value = bold(number(metricValue(session, recentBodyweight)) + " " + unit, 14, TEXT);
                value.setAlignmentX(Component.RIGHT_ALIGNMENT);
                right.add(value);
                if (i+1 < recentSessions.size()) {
                    double delta = metricValue(session, recentBodyweight) - metricValue(recentSessions.get(i+1), recentBodyweight);
                    JLabel change = label((delta > 0 ? "+" : "") + number(delta) + " " + unit,
                            11, delta > 0 ? GREEN : delta < 0 ? RED : MUTED);
                    change.setAlignmentX(Component.RIGHT_ALIGNMENT);
                    right.add(change);
                }
                JPanel end = new JPanel(new BorderLayout(8,0));
                end.setOpaque(false);
                end.add(right, BorderLayout.CENTER);
                end.add(label("›", 19, MUTED), BorderLayout.EAST);
                row.add(left, BorderLayout.CENTER);
                row.add(end, BorderLayout.EAST);
                row.setToolTipText("이 운동의 상세 기록 열기");
                row.getAccessibleContext().setAccessibleName(session.date() + " 운동 상세 기록");
                row.addActionListener(e -> openRecord.accept(session.recordId()));
                fullWidth(row, 56);
                recentRows.add(row);
            }
        }
        recentRows.revalidate();
        recentRows.repaint();
        revalidate();
    }

    // 통계 갱신

    private void refresh() {

        List<Session> filtered = sessions.stream()
                .filter(session -> inPeriod(session.date()))
                .toList();

        long days = filtered.stream()
                .map(Session::date)
                .distinct()
                .count();

        long totalSets = filtered.stream()
                .mapToLong(session -> session.sets().size())
                .sum();

        long totalExercises = filtered.stream()
                .map(session ->
                        session.exercise().getExerciseId())
                .distinct()
                .count();

        daysValue.setText(Long.toString(days));
        setsValue.setText(Long.toString(totalSets));
        exercisesValue.setText(Long.toString(totalExercises));

        styleActive(weekButton, period == 7);
        styleActive(monthButton, period == 30);
        styleActive(allButton, period == 0);

        styleActive(weightButton, !volumeMode);
        styleActive(volumeButton, volumeMode);

        Exercise exercise =
                (Exercise) exerciseCombo.getSelectedItem();

        exercisePicker.setText(exercise == null ? "운동 선택" : exercise.getExerciseName());
        exercisePicker.setEnabled(exercise != null);
        exercisePicker.setToolTipText(exercise == null ? null : exercise.getExerciseName());
        if (exercise == null) {
            unitLabel.setText("");
            recentSessions = List.of();
            renderRecent();
            graphTitle.setText("운동 기록");
            currentValue.setText("—");
            difference.setText("");
            graphCaption.setText("");

            bestTitle.setText("최고 중량");
            bestWeight.setText("—");
            bestReps.setText("—");

            weightButton.setEnabled(false);
            volumeButton.setEnabled(false);

            graph.setData(List.of(), "kg");

            return;
        }

        weightButton.setEnabled(true);
        volumeButton.setEnabled(true);

        boolean bodyweight = WorkoutDayDialog.isBodyweight(
                exercise.getExerciseName());

        weightButton.setText(
                bodyweight ? "최다 반복" : "최고 중량");

        volumeButton.setText(
                bodyweight ? "총 반복" : "운동량");

        List<Session> exerciseSessions = sessions.stream()
                .filter(session ->
                        session.exercise().getExerciseId()
                                == exercise.getExerciseId())
                .toList();

        List<Session> periodSessions =
                exerciseSessions.stream()
                        .filter(session -> inPeriod(session.date()))
                        .toList();

        List<Point> points = new ArrayList<>();

        for (Session session : periodSessions) {

            points.add(new Point(
                    session.recordId(), session.date(),
                    metricValue(session, bodyweight)));
        }

        String unit = bodyweight ? "회" : "kg";

        String metricName = bodyweight
                ? volumeMode ? "총 반복" : "최다 반복"
                : volumeMode ? "운동량" : "최고 중량";

        unitLabel.setText(points.isEmpty() ? "" : unit);
        List<Session> newest = new ArrayList<>(periodSessions);
        Collections.reverse(newest);
        recentSessions = newest;
        recentBodyweight = bodyweight;
        showAllRecent = false;
        renderRecent();
        if (points.isEmpty()) {

            graphTitle.setText(metricName);
            currentValue.setText("—");
            difference.setText("");

            graphCaption.setText("");

        } else {

            Point first = points.get(0);
            Point last = points.get(points.size() - 1);

            graphTitle.setText("최근 " + metricName + " · "
                    + last.date().format(
                    DateTimeFormatter.ofPattern("M/d")));

            currentValue.setText(
                    number(last.value()));

            double change = last.value() - first.value();

            if (points.size() == 1) {

                difference.setText("첫 기록");
                difference.setForeground(MUTED);

            } else if (Math.abs(change) < 0.000001) {

                difference.setText("변화 없음");
                difference.setForeground(MUTED);

            } else {

                difference.setText(
                        (change > 0 ? "+" : "")
                                + number(change) + " " + unit);

                difference.setForeground(
                        change > 0 ? GREEN : RED);
            }

            graphCaption.setText(
                    "기간 첫 기록 대비 · "
                            + points.size() + "회 운동");
        }

        graph.setData(points, unit);

        // 역대 최고 기록은 기간 선택과 무관하게 계산

        BigDecimal maxWeight = BigDecimal.ZERO;
        int maxReps = 0;

        for (Session session : exerciseSessions) {

            for (SetRecord set : session.sets()) {

                maxWeight = maxWeight.max(set.getWeightKg());

                maxReps = Math.max(maxReps, set.getReps());
            }
        }

        if (bodyweight) {

            bestTitle.setText("최고 추가 중량");

            bestWeight.setText(
                    maxWeight.signum() == 0
                            ? "맨몸"
                            : "+" + number(maxWeight.doubleValue())
                              + " kg");

        } else {

            bestTitle.setText("최고 중량");

            bestWeight.setText(
                    number(maxWeight.doubleValue()) + " kg");
        }

        bestReps.setText(maxReps + "회");

        revalidate();
        repaint();
    }

    private boolean inPeriod(LocalDate date) {

        if (period == 0) return true;

        LocalDate start =
                LocalDate.now().minusDays(period - 1);

        return !date.isBefore(start);
    }

    private double metricValue(
            Session session, boolean bodyweight) {

        double value = 0;

        for (SetRecord set : session.sets()) {

            double weight = set.getWeightKg().doubleValue();
            int reps = set.getReps();

            if (bodyweight) {

                if (volumeMode)
                    value += reps;
                else
                    value = Math.max(value, reps);

            } else {

                if (volumeMode)
                    value += weight * reps;
                else
                    value = Math.max(value, weight);
            }
        }

        return value;
    }

    // 성장 그래프

    private static class Graph extends JPanel {

        private List<Point> points = List.of();
        private String unit = "kg";
        private LongConsumer onOpen = id -> {};
        private int[] hitX = new int[0], hitY = new int[0];
        private int hovered = -1;

        private int hit(java.awt.Point mouse) {
            int closest = -1;
            double distance = 14;
            for (int i=0; i<hitX.length && i<points.size(); i++) {
                double d = mouse.distance(hitX[i], hitY[i]);
                if (d <= distance) { distance = d; closest = i; }
            }
            return closest;
        }

        @Override public String getToolTipText(MouseEvent e) {
            int i = hit(e.getPoint());
            if (i < 0) return null;
            Point p = points.get(i);
            return p.date() + " · " + number(p.value()) + " " + unit + " · 클릭하여 기록 보기";
        }

        Graph() {

            setOpaque(false);
            setForeground(MUTED);

            setPreferredSize(new Dimension(300, 190));
            setMaximumSize(
                    new Dimension(Integer.MAX_VALUE, 190));

            setAlignmentX(Component.LEFT_ALIGNMENT);
            setToolTipText(" ");
            addMouseMotionListener(new MouseMotionAdapter() {
                @Override public void mouseMoved(MouseEvent e) {
                    int i = hit(e.getPoint());
                    if (hovered != i) { hovered = i; repaint(); }
                    setCursor(Cursor.getPredefinedCursor(i < 0 ? Cursor.DEFAULT_CURSOR : Cursor.HAND_CURSOR));
                }
            });
            addMouseListener(new MouseAdapter() {
                @Override public void mouseExited(MouseEvent e) { hovered = -1; repaint(); }
                @Override public void mouseClicked(MouseEvent e) {
                    int i = hit(e.getPoint());
                    if (i >= 0 && SwingUtilities.isLeftMouseButton(e)) onOpen.accept(points.get(i).recordId());
                }
            });
        }

        void setData(List<Point> points, String unit) {

            this.points = List.copyOf(points);
            this.unit = unit;
            hitX = new int[0]; hitY = new int[0]; hovered = -1;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics graphics) {

            super.paintComponent(graphics);

            Graphics2D g = (Graphics2D) graphics.create();

            try {

                g.setRenderingHint(
                        RenderingHints.KEY_ANTIALIASING,
                        RenderingHints.VALUE_ANTIALIAS_ON);

                g.setFont(AppTheme.regular(10));

                if (points.isEmpty()) {

                    g.setColor(MUTED);

                    g.setFont(AppTheme.regular(BODY));
                    String message = "선택한 기간에 운동 기록이 없어요.";
                    FontMetrics fm = g.getFontMetrics();
                    NavigationIcon icon = new NavigationIcon("STATS");
                    int top = (getHeight() - icon.getIconHeight() - 12 - fm.getHeight()) / 2;
                    icon.paintIcon(this, g, (getWidth() - icon.getIconWidth()) / 2, top);
                    g.drawString(message, (getWidth() - fm.stringWidth(message)) / 2,
                            top + icon.getIconHeight() + 12 + fm.getAscent());

                    return;
                }

                double min = points.stream()
                        .mapToDouble(Point::value)
                        .min().orElse(0);

                double max = points.stream()
                        .mapToDouble(Point::value)
                        .max().orElse(0);

                double rawStep;

                if (max == min) {

                    rawStep = Math.max(1, max * 0.1);

                } else {

                    rawStep = (max - min) / 3.0;
                }

                double step = niceStep(rawStep);

                if (unit.equals("회"))
                    step = Math.max(1, step);

                double lower = Math.max(
                        0, Math.floor(min / step) * step);

                if (lower == min && lower >= step)
                    lower -= step;

                while (lower + step * 4 < max) {

                    step = niceStep(step * 1.01);

                    lower = Math.max(
                            0, Math.floor(min / step) * step);
                }

                double upper = lower + step * 4;

                FontMetrics fm = g.getFontMetrics();

                int left = Math.max(34,
                        fm.stringWidth(number(upper)) + 10);

                int right = getWidth() - 22;

                int top = 27;
                int bottom = getHeight() - 28;

                if (right <= left || bottom <= top)
                    return;

                g.setColor(MUTED);
                g.drawString(unit, 2, 11);

                // Y축 및 점선

                for (int i = 0; i <= 4; i++) {

                    int y = top
                            + (bottom - top) * i / 4;

                    double value = upper - step * i;

                    String text = number(value);

                    g.setColor(MUTED);

                    g.drawString(text,
                            left - fm.stringWidth(text) - 7,
                            y + 4);

                    g.setColor(LINE);

                    g.setStroke(new BasicStroke(
                            1f,
                            BasicStroke.CAP_BUTT,
                            BasicStroke.JOIN_MITER,
                            10f,
                            new float[]{3f, 4f},
                            0f));

                    g.drawLine(left, y, right, y);
                }

                LocalDate first = points.get(0).date();

                LocalDate last =
                        points.get(points.size() - 1).date();

                long span = ChronoUnit.DAYS.between(first, last);

                int[] xs = new int[points.size()];
                int[] ys = new int[points.size()];

                for (int i = 0; i < points.size(); i++) {

                    Point point = points.get(i);

                    double fraction = span == 0
                            ? 0.5
                            : (double) ChronoUnit.DAYS.between(
                            first, point.date()) / span;

                    xs[i] = left + (int) Math.round(
                            fraction * (right - left));

                    ys[i] = bottom - (int) Math.round(
                            (point.value() - lower)
                                    / (upper - lower)
                                    * (bottom - top));
                }

                hitX = xs;
                hitY = ys;
                // 그래프 선
                g.setColor(GREEN);

                g.setStroke(new BasicStroke(
                        2f,
                        BasicStroke.CAP_ROUND,
                        BasicStroke.JOIN_ROUND));

                for (int i = 1; i < points.size(); i++) {

                    g.drawLine(
                            xs[i - 1], ys[i - 1],
                            xs[i], ys[i]);
                }

                // 데이터 표시

                for (int i = 0; i < points.size(); i++) {

                    boolean latest = i == points.size() - 1 || i == hovered;

                    g.setColor(GREEN);

                    int radius = latest ? 5 : 3;

                    g.fillOval(
                            xs[i] - radius,
                            ys[i] - radius,
                            radius * 2,
                            radius * 2);
                }

                // 적은 데이터는 수치를 직접 표시하고 밀집한 점은 툴팁으로 확인한다.
                if (points.size() <= 6) {
                    g.setFont(AppTheme.regular(11));
                    FontMetrics values = g.getFontMetrics();
                    List<Rectangle> placed = new ArrayList<>();
                    for (int i=0; i<points.size(); i++) {
                        String text = number(points.get(i).value());
                        int width = values.stringWidth(text);
                        int x = Math.max(left, Math.min(getWidth()-width-2, xs[i]-width/2));
                        int y = ys[i]-9;
                        Rectangle area = new Rectangle(x-3, y-values.getAscent(), width+6, values.getHeight());
                        if (placed.stream().anyMatch(area::intersects)) continue;
                        placed.add(area);
                        g.setColor(TEXT);
                        g.drawString(text,x,y);
                    }
                }

                // X축 날짜
                g.setFont(AppTheme.regular(10));

                DateTimeFormatter formatter =
                        DateTimeFormatter.ofPattern("M/d");

                g.setColor(MUTED);

                if (points.size() == 1) {

                    drawDate(g,
                            first.format(formatter),
                            xs[0], bottom + 20);

                } else {

                    drawDate(g,
                            first.format(formatter),
                            xs[0], bottom + 20);

                    if (points.size() >= 3) {

                        int middle = points.size() / 2;

                        if (xs[middle] - xs[0] > 45
                                && xs[points.size() - 1]
                                - xs[middle] > 45) {

                            drawDate(g,
                                    points.get(middle)
                                            .date().format(formatter),
                                    xs[middle],
                                    bottom + 20);
                        }
                    }

                    drawDate(g,
                            last.format(formatter),
                            xs[points.size() - 1],
                            bottom + 20);
                }

            } finally {

                g.dispose();
            }
        }

        private void drawDate(
                Graphics2D g, String text, int x, int y) {

            FontMetrics fm = g.getFontMetrics();

            int position = x - fm.stringWidth(text) / 2;

            position = Math.max(0,
                    Math.min(position,
                            getWidth() - fm.stringWidth(text)));

            g.drawString(text, position, y);
        }

        private static double niceStep(double value) {

            if (value <= 0) return 1;

            double power = Math.pow(
                    10, Math.floor(Math.log10(value)));

            double normalized = value / power;

            if (normalized <= 1) return power;
            if (normalized <= 2) return 2 * power;
            if (normalized <= 5) return 5 * power;

            return 10 * power;
        }
    }

    // 공통 디자인

    private static String number(double value) {

        return new DecimalFormat("#,##0.##").format(value);
    }

    private static JPanel vertical() {

        JPanel panel = new JPanel();

        panel.setOpaque(false);

        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));

        panel.setAlignmentX(Component.LEFT_ALIGNMENT);

        return panel;
    }

    private static JLabel label(
            String text, int size, Color color) {

        JLabel label = new JLabel(text);

        label.setFont(AppTheme.regular(size));
        label.setForeground(color);

        label.setAlignmentX(Component.LEFT_ALIGNMENT);

        return label;
    }

    private static JLabel bold(
            String text, int size, Color color) {

        JLabel label = label(text, size, color);

        label.setFont(AppTheme.bold(size));

        return label;
    }

    private static JButton button(String text) {

        JButton button = new JButton(text);

        button.setFont(AppTheme.regular(12));

        button.setBackground(CARD);
        button.setForeground(MUTED);

        button.setBorderPainted(false);

        button.setMargin(new Insets(0, 0, 0, 0));

        button.putClientProperty(
                "JButton.buttonType", "roundRect");

        button.setCursor(Cursor.getPredefinedCursor(
                Cursor.HAND_CURSOR));

        return button;
    }

    private static void styleActive(
            JButton button, boolean active) {

        button.setBackground(active ? TEXT :
                (button.getParent() instanceof RoundedPanel panel ? panel.color : CARD));

        button.setForeground(active ? BG : MUTED);

        button.setFont(active
                ? AppTheme.bold(11)
                : AppTheme.regular(11));
    }

    // 종목 선택 버튼: Look & Feel에 관계없이 동일한 둥근 배경을 그린다.
    private static final class ExercisePickerButton extends JButton {
        ExercisePickerButton() {
            super("운동 선택");
            setFont(AppTheme.regular(13));
            setForeground(TEXT);
            setOpaque(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                int w = getWidth(), h = getHeight();
                int arc = Math.min(28, h);
                ButtonModel model = getModel();
                g.setColor(isEnabled() && (model.isRollover() || model.isPressed()) ? FIELD : CARD);
                g.fillRoundRect(0, 0, w, h, arc, arc);
                if (isFocusOwner()) {
                    g.setColor(MUTED);
                    g.drawRoundRect(1, 1, w - 3, h - 3, arc, arc);
                }
                g.setFont(getFont());
                FontMetrics fm = g.getFontMetrics();
                String text = getText() == null ? "" : getText();
                int available = Math.max(0, w - 38);
                if (fm.stringWidth(text) > available) {
                    String ellipsis = "…";
                    int end = text.length();
                    while (end > 0 && fm.stringWidth(text.substring(0, end) + ellipsis) > available)
                        end = text.offsetByCodePoints(end, -1);
                    text = fm.stringWidth(ellipsis) <= available ? text.substring(0, end) + ellipsis : "";
                }
                g.setColor(isEnabled() ? TEXT : MUTED);
                g.drawString(text, 11, (h - fm.getHeight()) / 2 + fm.getAscent());
                g.setColor(MUTED);
                g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                int x = w - 17, y = h / 2;
                g.drawPolyline(new int[]{x - 4, x, x + 4}, new int[]{y - 2, y + 2, y - 2}, 3);
            } finally {
                g.dispose();
            }
        }
    }

    private static void styleCombo(JComboBox<?> combo) {

        combo.setFont(AppTheme.regular(13));
        combo.setBackground(CARD);
        combo.setForeground(TEXT);

        combo.putClientProperty(
                "JComponent.roundRect", null);

        combo.putClientProperty(
                "FlatLaf.style",
                "arc: 28; " +
                        "buttonStyle: none; " +
                        "buttonBackground: #272A2F; " +
                        "buttonArrowColor: #B4B4B4; " +
                        "borderColor: #272A2F; " +
                        "padding: 0,10,0,8; " +
                        "selectionArc: 12"
        );
    }

    private static void fullWidth(
            JComponent component, int height) {

        component.setPreferredSize(
                new Dimension(300, height));

        component.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, height));

        component.setAlignmentX(Component.LEFT_ALIGNMENT);
    }

    private static void alignLeft(JPanel panel) {

        for (Component component : panel.getComponents()) {

            if (component instanceof JComponent jc) {

                jc.setAlignmentX(Component.LEFT_ALIGNMENT);
            }
        }
    }

    private static JComponent divider() {

        JPanel line = new JPanel();

        line.setBackground(LINE);

        fullWidth(line, 1);

        return line;
    }

    // 둥근 카드

    private static class RoundedPanel extends JPanel {

        private final Color color;
        private final int arc;

        RoundedPanel(Color color, int arc) {

            this.color = color;
            this.arc = arc;

            setOpaque(false);

            setAlignmentX(Component.LEFT_ALIGNMENT);
        }

        @Override
        protected void paintComponent(Graphics graphics) {

            Graphics2D g = (Graphics2D) graphics.create();

            g.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);

            g.setColor(color);

            g.fillRoundRect(
                    0, 0,
                    getWidth(), getHeight(),
                    arc, arc);

            g.dispose();

            super.paintComponent(graphics);
        }

        @Override
        public Dimension getMaximumSize() {

            return new Dimension(
                    Integer.MAX_VALUE,
                    getPreferredSize().height);
        }
    }

    // 가로 공간을 모두 사용하는 스크롤 화면

    private static class ScrollContent extends JPanel
            implements Scrollable {

        ScrollContent() {

            setBackground(BG);

            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));

            setBorder(new EmptyBorder(0, 0, 0, 3));
        }

        public Dimension getPreferredScrollableViewportSize() {

            return new Dimension(400, 520);
        }

        public int getScrollableUnitIncrement(
                Rectangle visibleRect,
                int orientation,
                int direction) {

            return 20;
        }

        public int getScrollableBlockIncrement(
                Rectangle visibleRect,
                int orientation,
                int direction) {

            return Math.max(20, visibleRect.height - 40);
        }

        public boolean getScrollableTracksViewportWidth() {

            return true;
        }

        public boolean getScrollableTracksViewportHeight() {

            return false;
        }
    }
}