package workout_management.view;

import workout_management.controller.WorkoutController;
import workout_management.domain.*;
import workout_management.util.AppTheme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.*;
import java.awt.*;
import java.awt.event.*;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

import static workout_management.util.AppTheme.*;

public class HistoryDialog extends JPanel {

    private final WorkoutController controller;
    private final JFrame owner;
    private final Consumer<WorkoutRecord> onEditRecord;
    private final Map<Long, ArrayList<SetRecord>> daySets = new HashMap<>();
    private final Set<Long> collapsedRecords = new HashSet<>();
    private final DayContent dayContent = new DayContent();
    private final Consumer<Long> onOpen;
    private final Consumer<LocalDate> onEditDay;
    private LocalDate openedDate;
    private int listScroll;
    private int visibleDayCount;
    private final Map<Row, LocalDate> dayDates = new HashMap<>();
    private final JLabel pageTitle = bold("운동 기록", PAGE_TITLE, TEXT);
    private final JButton backButton = textButton("←");
    private JPanel searchRow;
    private JScrollPane scroll;

    private final ArrayList<WorkoutRecord> records;
    private final Map<Long, Exercise> exercises = new HashMap<>();
    private final Map<Long, Integer> setCounts = new HashMap<>();

    private final Set<Long> selected = new HashSet<>();
    private final List<Long> visibleIds = new ArrayList<>();
    private final Map<Row, List<Long>> dayIds = new HashMap<>();

    private final JTextField search = new JTextField();

    private final CalendarField dateField =
            new CalendarField(null, true);

    private final JComboBox<String> partCombo =
            new JComboBox<>(new String[]{
                    "전체 부위", "가슴", "등",
                    "하체", "어깨", "팔", "복근"
            });

    private final JLabel count = label("", 12, MUTED);

    private final JButton selectButton = textButton("선택");
    private final JButton allButton = textButton("전체 선택");
    private final JButton filterButton = button("필터", false);
    private final JButton deleteButton = button("삭제", false);

    private final JPanel filterPanel = new RoundedPanel(CARD);
    private final JPanel deletePanel = new JPanel(new BorderLayout());

    private final DefaultListModel<Row> model =
            new DefaultListModel<>();

    private final JList<Row> list = new JList<>(model);

    private boolean selectionMode;
    private boolean shown;
    private boolean queued;

    private Long selectedRecordId;

    private record Row(
            int type,
            String name,
            String meta,
            WorkoutRecord record,
            boolean first,
            boolean last) {

        @Override
        public String toString() {
            return name + " " + meta;
        }
    }

    public HistoryDialog(
            JFrame owner,
            ArrayList<WorkoutRecord> records,
            ArrayList<Exercise> exercises,
            Consumer<Long> onOpen,
            Consumer<LocalDate> onEditDay,
            Consumer<WorkoutRecord> onEditRecord,
            WorkoutController controller) throws SQLException {

        super(new BorderLayout(0, 10));

        this.controller = controller;
        this.owner = owner;
        this.onEditRecord = onEditRecord;
        this.onOpen = onOpen;
        this.onEditDay = onEditDay;
        this.records = new ArrayList<>(records);

        for (Exercise exercise : exercises) {

            this.exercises.put(
                    exercise.getExerciseId(), exercise);
        }

        loadSetCounts();

        setBackground(BG);

        JPanel top = vertical();

        // 상단 제목

        JPanel title = new JPanel(new BorderLayout());
        title.setOpaque(false);

        backButton.setFont(AppTheme.regular(24));
        backButton.setForeground(TEXT);
        backButton.setPreferredSize(new Dimension(34, 44));
        backButton.setToolTipText("날짜 목록으로 돌아가기");
        backButton.getAccessibleContext().setAccessibleName("날짜 목록으로 돌아가기");
        backButton.addActionListener(e -> closeDay());
        backButton.setVisible(false);
        title.add(backButton, BorderLayout.WEST);
        title.add(pageTitle, BorderLayout.CENTER);

        selectButton.setPreferredSize(new Dimension(65, 44));

        selectButton.addActionListener(e -> {
            if (openedDate != null && !selectionMode) showDayMenu();
            else setSelectionMode(!selectionMode);
        });

        title.add(selectButton, BorderLayout.EAST);

        top.add(title);
        top.add(Box.createVerticalStrut(10));

        // 검색창

        searchRow = new JPanel(new BorderLayout(8, 0));

        searchRow.setOpaque(false);

        search.setFont(AppTheme.body());
        search.setBackground(CARD);
        search.setForeground(TEXT);
        search.setCaretColor(TEXT);

        search.setMargin(new Insets(8, 14, 8, 14));

        search.putClientProperty(
                "JTextField.placeholderText", "운동 검색");

        search.putClientProperty(
                "JTextField.showClearButton", true);

        search.putClientProperty(
                "JComponent.roundRect", true);

        search.getAccessibleContext()
                .setAccessibleName("운동 검색");
        ViewSupport.clearSearchOnEscape(search);

        filterButton.setPreferredSize(new Dimension(76, 44));

        filterButton.addActionListener(e -> {

            filterPanel.setVisible(!filterPanel.isVisible());

            updateFilterButton();

            revalidate();
            repaint();
        });

        searchRow.add(search, BorderLayout.CENTER);
        searchRow.add(filterButton, BorderLayout.EAST);

        fullWidth(searchRow, 44);

        top.add(searchRow);
        top.add(Box.createVerticalStrut(8));

        // 필터

        setupFilters();

        top.add(filterPanel);

        filterPanel.setVisible(false);

        // 기록 개수

        JPanel countRow = new JPanel(new BorderLayout());

        countRow.setOpaque(false);

        countRow.add(count, BorderLayout.WEST);

        allButton.setVisible(false);

        allButton.addActionListener(e -> toggleAll());

        countRow.add(allButton, BorderLayout.EAST);

        fullWidth(countRow, 32);

        top.add(countRow);

        // 기존에 발생했던 좌우 정렬 문제 방지

        alignLeft(top);

        add(top, BorderLayout.NORTH);

        // 운동 기록 목록

        setupList();

        scroll = new JScrollPane(list);

        scroll.setBorder(null);
        scroll.getViewport().setBackground(BG);

        scroll.setHorizontalScrollBarPolicy(
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

        scroll.getVerticalScrollBar().setUnitIncrement(20);

        add(scroll, BorderLayout.CENTER);

        // 다중 선택 삭제

        deletePanel.setOpaque(false);

        deleteButton.setBackground(RED_BG);
        deleteButton.setForeground(RED);

        deleteButton.setPreferredSize(new Dimension(300, 48));

        deleteButton.addActionListener(e -> deleteSelected());

        deletePanel.add(deleteButton, BorderLayout.CENTER);

        deletePanel.setVisible(false);

        add(deletePanel, BorderLayout.SOUTH);

        watch(search, this::refresh);

        watch(dateField, this::refreshLater);

        partCombo.addActionListener(e -> refresh());

        // 다른 화면에서 돌아오면 최신 기록 반영

        addHierarchyListener(e -> {

            if ((e.getChangeFlags()
                    & HierarchyEvent.SHOWING_CHANGED) == 0
                    || !isShowing()) return;

            if (!shown) {

                shown = true;
                return;
            }

            try {

                reloadData();
                refreshKeepingScroll();

            } catch (SQLException ex) {

                error(ex.getMessage());
            }
        });

        refresh();
    }

    // 최신 운동 정보 조회

    private void reloadData() throws SQLException {

        ArrayList<WorkoutRecord> updatedRecords =
                controller.getRecords();

        ArrayList<Exercise> updatedExercises =
                controller.getExercises();

        Map<Long, Integer> updatedCounts = controller.getSetCounts();
        Map<Long, ArrayList<SetRecord>> updatedSets = openedDate == null
                ? Map.of() : controller.getAllSets();

        records.clear();
        records.addAll(updatedRecords);

        exercises.clear();

        for (Exercise exercise : updatedExercises) {

            exercises.put(
                    exercise.getExerciseId(), exercise);
        }

        setCounts.clear();
        setCounts.putAll(updatedCounts);
        daySets.clear();
        daySets.putAll(updatedSets);
    }

    private void loadSetCounts() throws SQLException {

        Map<Long, Integer> counts = controller.getSetCounts();
        setCounts.clear();
        setCounts.putAll(counts);
    }

    // 필터 화면

    private void setupFilters() {

        filterPanel.setLayout(
                new BoxLayout(filterPanel, BoxLayout.Y_AXIS));

        filterPanel.setBorder(
                new EmptyBorder(14, 14, 14, 14));

        filterPanel.add(label("운동 날짜", 12, MUTED));
        filterPanel.add(Box.createVerticalStrut(6));

        dateField.setBackground(FIELD);

        dateField.putClientProperty(
                "JTextField.placeholderText", "전체 날짜");

        fullWidth(dateField, 44);

        filterPanel.add(dateField);
        filterPanel.add(Box.createVerticalStrut(12));

        filterPanel.add(label("운동 부위", 12, MUTED));
        filterPanel.add(Box.createVerticalStrut(6));

        partCombo.setBackground(FIELD);
        partCombo.setFont(AppTheme.body());

        fullWidth(partCombo, 44);

        filterPanel.add(partCombo);
        filterPanel.add(Box.createVerticalStrut(12));

        JPanel actions = new JPanel(new GridLayout(1, 2, 8, 0));

        actions.setOpaque(false);

        fullWidth(actions, 40);

        JButton reset = button("초기화", false);

        reset.setBackground(FIELD);

        reset.addActionListener(e -> {

            dateField.setDate(null);
            partCombo.setSelectedIndex(0);

            refreshLater();
        });

        JButton done = button("완료", true);

        done.addActionListener(e -> {

            filterPanel.setVisible(false);

            updateFilterButton();

            revalidate();
            repaint();
        });

        actions.add(reset);
        actions.add(done);

        filterPanel.add(actions);

        alignLeft(filterPanel);
    }

    // 날짜별 운동 카드 렌더링

    private void setupList() {

        list.setBackground(BG);
        list.setForeground(TEXT);

        list.setSelectionMode(
                ListSelectionModel.SINGLE_SELECTION);

        list.getAccessibleContext().setAccessibleName(
                "날짜별 운동 기록");

        list.setCellRenderer(
                (view, row, index, active, focused) ->
                        renderRow(row, active, focused));

        list.addMouseListener(new MouseAdapter() {

            @Override
            public void mouseClicked(MouseEvent e) {

                if (!SwingUtilities.isLeftMouseButton(e)
                        || e.getClickCount() != 1) return;

                int index = list.locationToIndex(e.getPoint());

                if (index < 0) return;

                Rectangle bounds = list.getCellBounds(index, index);

                if (bounds != null && bounds.contains(e.getPoint())) {

                    activate(model.get(index));
                }
            }
        });

        list.getInputMap().put(
                KeyStroke.getKeyStroke("ENTER"), "open");

        list.getActionMap().put("open", new AbstractAction() {

            public void actionPerformed(ActionEvent e) {

                activate(list.getSelectedValue());
            }
        });

        list.getInputMap().put(
                KeyStroke.getKeyStroke("SPACE"), "toggle");

        list.getActionMap().put("toggle", new AbstractAction() {

            public void actionPerformed(ActionEvent e) {

                if (selectionMode)
                    activate(list.getSelectedValue());
            }
        });

        moveKey("UP", -1);
        moveKey("DOWN", 1);
    }

    private Component renderRow(
            Row row, boolean active, boolean focused) {

        // 카드 사이 여백

        if (row.type() == 3) {

            JPanel gap = new JPanel();

            gap.setBackground(BG);
            gap.setPreferredSize(new Dimension(300, 12));

            return gap;
        }

        // 기록이 없는 화면

        if (row.type() == 4) {

            JPanel empty = new JPanel(new GridBagLayout());

            empty.setBackground(BG);
            empty.setPreferredSize(new Dimension(300, 120));

            empty.add(ViewSupport.emptyState("HISTORY", row.name()));

            return empty;
        }

        // 날짜 카드: 날짜, 부위, 현재 필터에 맞는 종목·세트 수를 표시합니다.
        if (row.type() == 0) {
            GroupRow panel = new GroupRow(
                    active && focused ? FIELD : CARD, true, row.last());
            panel.setLayout(new BorderLayout(10, 0));
            panel.setBorder(new EmptyBorder(12, 14, 12, 14));
            panel.setPreferredSize(new Dimension(300, row.last() ? 88 : 52));

            JPanel info = vertical();
            info.add(bold(row.name(), 15, TEXT));
            if (row.last()) {
                info.add(Box.createVerticalStrut(6));
                for (String detail : row.meta().split("\n")) {
                    info.add(label(detail, 12, MUTED));
                }
            }
            JPanel middle = new JPanel(new GridBagLayout());
            middle.setOpaque(false);
            GridBagConstraints gbc = new GridBagConstraints();
            gbc.weightx = 1;
            gbc.fill = GridBagConstraints.HORIZONTAL;
            gbc.anchor = GridBagConstraints.WEST;
            middle.add(info, gbc);
            panel.add(middle, BorderLayout.CENTER);

            if (selectionMode) {
                List<Long> ids = dayIds.getOrDefault(row, List.of());
                boolean all = !ids.isEmpty() && selected.containsAll(ids);
                boolean partial = !all && ids.stream().anyMatch(selected::contains);
                JLabel check = new JLabel(new SelectionIcon(all, partial));
                check.setPreferredSize(new Dimension(22, 22));
                panel.add(check, BorderLayout.WEST);
            }
            if (!row.last()) {
                panel.add(label(row.meta(), 12, MUTED), BorderLayout.EAST);
            } else if (!selectionMode) {
                panel.add(label("›", 22, MUTED), BorderLayout.EAST);
            }
            return panel;
        }

        // 운동 부위

        if (row.type() == 1) {

            GroupRow panel = new GroupRow(
                    CARD, row.first(), row.last());

            panel.setLayout(new BorderLayout());

            panel.setBorder(
                    new EmptyBorder(7, 14, 5, 14));

            panel.setPreferredSize(new Dimension(300, 32));

            panel.add(bold(row.name(), 13, MUTED),
                    BorderLayout.WEST);

            panel.add(label(row.meta(), 11, MUTED),
                    BorderLayout.EAST);

            return panel;
        }

        // 운동 종목

        boolean checked = selected.contains(
                row.record().getRecordId());

        GroupRow panel = new GroupRow(
                checked || (active && focused)
                        ? FIELD : CARD,
                false, row.last());

        panel.setLayout(new BorderLayout(8, 0));

        panel.setBorder(
                new EmptyBorder(8, 14,
                        row.last() ? 13 : 8, 14));

        panel.setPreferredSize(new Dimension(
                300, row.last() ? 49 : 44));

        JLabel name = label(row.name(), 15, TEXT);

        panel.add(name, BorderLayout.CENTER);

        if (selectionMode) {

            JLabel check = new JLabel(
                    new SelectionIcon(checked));

            check.setPreferredSize(new Dimension(22, 22));

            panel.add(check, BorderLayout.WEST);
        }

        JPanel right = new JPanel();
        right.setLayout(new BoxLayout(right, BoxLayout.X_AXIS));
        right.setOpaque(false);
        JLabel meta = label(row.meta(), 12, MUTED);
        meta.setAlignmentY(Component.CENTER_ALIGNMENT);
        right.add(meta);
        if (!selectionMode) {
            JLabel arrow = label("›", 20, MUTED);
            arrow.setAlignmentY(Component.CENTER_ALIGNMENT);
            right.add(Box.createHorizontalStrut(8));
            right.add(arrow);
        }

        panel.add(right, BorderLayout.EAST);

        return panel;
    }

    // 키보드로 운동 종목 선택

    private void moveKey(String key, int direction) {

        String action = "move-" + key;

        list.getInputMap().put(
                KeyStroke.getKeyStroke(key), action);

        list.getActionMap().put(action, new AbstractAction() {

            public void actionPerformed(ActionEvent e) {

                int index = list.getSelectedIndex();

                if (index < 0)
                    index = direction > 0 ? -1 : model.size();

                for (index += direction;
                     index >= 0 && index < model.size();
                     index += direction) {

                    Row row = model.get(index);
                    if (row.record() != null
                            || row.type() == 0) {

                        list.setSelectedIndex(index);
                        list.ensureIndexIsVisible(index);

                        break;
                    }
                }
            }
        });
    }

    private void activate(Row row) {

        if (row == null) return;

        if (row.type() == 0 && !selectionMode) {
            LocalDate date = dayDates.get(row);
            if (date != null) openDay(date);
            return;
        }

        if (selectionMode && row.type() == 0) {
            List<Long> ids = dayIds.getOrDefault(row, List.of());
            if (ids.isEmpty()) return;
            if (selected.containsAll(ids)) selected.removeAll(ids);
            else selected.addAll(ids);
            updateSelection();
            return;
        }

        if (row.record() == null) return;

        long id = row.record().getRecordId();

        if (!selectionMode) {

            selectedRecordId = id;

            onOpen.accept(id);

            return;
        }

        if (!selected.add(id))
            selected.remove(id);

        updateSelection();
    }

    public Long getSelectedRecordId() {

        return selectedRecordId;
    }

    // 검색 및 날짜별 그룹화

    private void refreshLater() {

        if (queued) return;

        queued = true;

        SwingUtilities.invokeLater(() -> {

            queued = false;

            refresh();
        });
    }

    private void openDay(LocalDate date) {
        try {
            Map<Long, ArrayList<SetRecord>> loaded = controller.getAllSets();
            daySets.clear();
            daySets.putAll(loaded);
        } catch (SQLException ex) {
            error(ex.getMessage());
            return;
        }
        listScroll = scroll.getVerticalScrollBar().getValue();
        collapsedRecords.clear();
        openedDate = date;
        filterPanel.setVisible(false);
        setSelectionMode(false);
        refresh();
        restoreScroll(0);
    }

    private void closeDay() {
        openedDate = null;
        collapsedRecords.clear();
        daySets.clear();
        setSelectionMode(false);
        refresh();
        restoreScroll(listScroll);
    }

    private void refreshKeepingScroll() {
        LocalDate before = openedDate;
        int position = scroll.getVerticalScrollBar().getValue();
        refresh();
        restoreScroll(Objects.equals(before, openedDate) ? position : listScroll);
    }

    private void restoreScroll(int position) {
        LocalDate date = openedDate;
        SwingUtilities.invokeLater(() -> {
            if (Objects.equals(date, openedDate)) {
                scroll.getVerticalScrollBar().setValue(position);
            }
        });
    }

    private String dateTitle(LocalDate date) {
        return date.format(DateTimeFormatter.ofPattern(
                date.getYear() == LocalDate.now().getYear()
                        ? "M월 d일 EEEE" : "yyyy년 M월 d일 EEEE",
                Locale.KOREAN));
    }

    private void refresh() {

        dateField.setRecordedDates(CalendarField.recordedDates(records, setCounts));

        String keyword = normalize(search.getText());

        String part = (String) partCombo.getSelectedItem();

        LocalDate date = dateField.getDate();

        Map<LocalDate, Map<String, List<WorkoutRecord>>> groups =
                new TreeMap<>(Comparator.reverseOrder());

        List<WorkoutRecord> sorted = records.stream()
                .sorted(Comparator.comparingLong(
                        WorkoutRecord::getRecordId))
                .toList();

        selected.clear();
        visibleIds.clear();
        dayIds.clear();
        dayDates.clear();
        model.clear();

        for (WorkoutRecord record : sorted) {

            Exercise exercise =
                    exercises.get(record.getExerciseId());

            if (exercise == null) continue;

            if (date != null
                    && !date.equals(record.getWorkoutDate()))
                continue;

            if (!"전체 부위".equals(part)
                    && !exercise.getBodyPart().equals(part))
                continue;

            boolean matches =
                    normalize(exercise.getExerciseName())
                            .contains(keyword)
                            || normalize(exercise.getBodyPart())
                            .contains(keyword);

            if (!matches) continue;

            groups.computeIfAbsent(
                            record.getWorkoutDate(),
                            key -> new LinkedHashMap<>())
                    .computeIfAbsent(
                            exercise.getBodyPart(),
                            key -> new ArrayList<>())
                    .add(record);

        }

        // 날짜 상세는 현재 검색·필터 조건에 맞는 기록만 표시합니다.
        if (openedDate != null) {
            if (groups.containsKey(openedDate)) {
                var day = groups.get(openedDate);
                groups.clear();
                groups.put(openedDate, day);
            } else {
                // 마지막 종목 삭제 또는 날짜 이동으로 비어 있으면 목록 복귀
                openedDate = null;
                collapsedRecords.clear();
                daySets.clear();
                selectionMode = false;
            }
        }

        visibleDayCount = groups.size();
        boolean expanded = openedDate != null || !keyword.isEmpty();
        int dayCount = 0;

        for (var day : groups.entrySet()) {
            if (dayCount++ > 0) {
                model.addElement(new Row(3, "", "", null, false, false));
            }

            LocalDate workoutDate = day.getKey();
            List<WorkoutRecord> dayRecords = day.getValue().values().stream()
                    .flatMap(Collection::stream).toList();

            List<Long> ids = dayRecords.stream()
                    .map(WorkoutRecord::getRecordId).toList();
            visibleIds.addAll(ids);

            int totalSets = dayRecords.stream()
                    .mapToInt(r -> setCounts.getOrDefault(r.getRecordId(), 0))
                    .sum();
            String parts = String.join(" · ", day.getValue().keySet());

            if (openedDate == null) {
                Row dayRow = new Row(0, dateTitle(workoutDate),
                        expanded ? totalSets + "세트" : parts + "\n"
                                + dayRecords.size() + "종목 · " + totalSets + "세트",
                        null, true, !expanded);
                dayIds.put(dayRow, ids);
                dayDates.put(dayRow, workoutDate);
                model.addElement(dayRow);
            }

            if (!expanded) continue;

            int current = 0;
            boolean firstGroup = true;
            for (var group : day.getValue().entrySet()) {
                List<WorkoutRecord> items = group.getValue();
                model.addElement(new Row(1, group.getKey(),
                        items.size() + "종목", null,
                        openedDate != null && firstGroup, false));
                firstGroup = false;

                for (WorkoutRecord record : items) {
                    current++;
                    Exercise exercise = exercises.get(record.getExerciseId());
                    int sets = setCounts.getOrDefault(record.getRecordId(), 0);
                    model.addElement(new Row(2, exercise.getExerciseName(),
                            sets == 0 ? "미기록" : sets + "세트",
                            record, false, current == dayRecords.size()));
                }
            }
        }

        if (visibleIds.isEmpty()) {

            model.addElement(new Row(
                    4,
                    records.isEmpty()
                            ? "아직 운동 기록이 없어요."
                            : "일치하는 기록이 없어요.",
                    "", null, false, false));
        }

        list.clearSelection();
        backButton.setVisible(openedDate != null);
        pageTitle.setText(openedDate == null ? "운동 기록" : dateTitle(openedDate));
        pageTitle.setFont(AppTheme.bold(openedDate == null ? PAGE_TITLE : 21));
        searchRow.setVisible(openedDate == null);
        if (openedDate != null) filterPanel.setVisible(false);
        updateFilterButton();
        if (openedDate != null) rebuildDayContent();
        updateSelection();
    }

    // 날짜 상세: 읽기 전용 세트 표와 실제 버튼을 사용합니다.
    // 검색 결과와 다중 삭제는 기존 리스트를 그대로 사용합니다.
    private void rebuildDayContent() {
        dayContent.removeAll();
        for (int i = 0; i < model.size(); i++) {
            Row row = model.get(i);
            if (row.type() == 1) {
                JPanel heading = new JPanel(new BorderLayout());
                heading.setOpaque(false);
                heading.setBorder(new EmptyBorder(0, 2, 0, 2));
                heading.add(bold(row.name(), 13, MUTED), BorderLayout.WEST);
                heading.add(label(row.meta(), 11, MUTED), BorderLayout.EAST);
                fullWidth(heading, 22);
                dayContent.add(heading);
                dayContent.add(Box.createVerticalStrut(6));
            } else if (row.type() == 2) {
                dayContent.add(createDayCard(row));
                dayContent.add(Box.createVerticalStrut(10));
            }
        }
        dayContent.revalidate();
        dayContent.repaint();
    }

    private JPanel createDayCard(Row row) {
        WorkoutRecord record = row.record();
        long id = record.getRecordId();
        List<SetRecord> sets = setsFor(id);
        boolean bodyweight = WorkoutDayDialog.isBodyweight(row.name());
        RoundedPanel card = new RoundedPanel(CARD);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(10, 12, 10, 12));

        JPanel header = new JPanel(new BorderLayout(4, 0));
        header.setOpaque(false);
        JButton title = textButton(row.name());
        title.setFont(AppTheme.bold(15));
        title.setForeground(TEXT);
        title.setHorizontalAlignment(SwingConstants.LEFT);
        title.setMargin(new Insets(0, 0, 0, 0));
        title.setToolTipText(row.name() + " · 접기/펼치기");
        header.add(title, BorderLayout.CENTER);

        JPanel actions = new JPanel();
        actions.setOpaque(false);
        actions.setLayout(new BoxLayout(actions, BoxLayout.X_AXIS));
        JLabel countLabel = label(sets.size() + "세트", 11, MUTED);
        JButton toggle = textButton("⌄");
        toggle.setFont(AppTheme.regular(19));
        toggle.setMargin(new Insets(0, 0, 0, 0));
        toggle.setPreferredSize(new Dimension(28, 32));
        JButton menu = textButton("···");
        menu.setFont(AppTheme.regular(20));
        menu.setMargin(new Insets(0, 0, 0, 0));
        menu.setPreferredSize(new Dimension(30, 32));
        menu.setToolTipText(row.name() + " 기록 메뉴");
        menu.getAccessibleContext().setAccessibleName(row.name() + " 기록 메뉴");
        menu.addActionListener(e -> showExerciseMenu(menu, row, sets));
        actions.add(countLabel);
        actions.add(Box.createHorizontalStrut(4));
        actions.add(toggle);
        actions.add(menu);
        header.add(actions, BorderLayout.EAST);
        fullWidth(header, 36);
        card.add(header);

        JPanel table = vertical();
        JSeparator line = new JSeparator();
        line.setForeground(LINE);
        line.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
        table.add(line);
        table.add(Box.createVerticalStrut(4));
        table.add(setTableRow(new String[]{"세트", bodyweight ? "추가 kg" : "kg", "횟수", "휴식"}, true));
        for (SetRecord set : sets) {
            Integer rest = set.getRestSeconds();
            table.add(setTableRow(new String[]{
                    Integer.toString(set.getSetNo()),
                    WorkoutDayDialog.formatWeight(set.getWeightKg(), bodyweight),
                    Integer.toString(set.getReps()),
                    rest == null ? "—" : String.format(Locale.ROOT, "%d:%02d", rest / 60, rest % 60)
            }, false));
        }
        if (sets.isEmpty()) {
            JLabel empty = label("저장된 세트가 없어요.", 12, MUTED);
            empty.setHorizontalAlignment(SwingConstants.CENTER);
            fullWidth(empty, 30);
            table.add(empty);
        }
        card.add(table);
        Runnable apply = () -> {
            boolean expanded = !collapsedRecords.contains(id);
            table.setVisible(expanded);
            toggle.setText(expanded ? "⌃" : "⌄");
            toggle.setToolTipText(expanded ? "접기" : "펼치기");
            toggle.getAccessibleContext().setAccessibleName(row.name() + (expanded ? " 접기" : " 펼치기"));
            card.revalidate();
            dayContent.revalidate();
            dayContent.repaint();
        };
        ActionListener change = e -> {
            if (!collapsedRecords.add(id)) collapsedRecords.remove(id);
            apply.run();
        };
        title.addActionListener(change);
        toggle.addActionListener(change);
        apply.run();
        return card;
    }

    private JPanel setTableRow(String[] values, boolean heading) {
        JPanel row = new JPanel(new GridLayout(1, 4, 4, 0));
        row.setOpaque(false);
        for (int i = 0; i < values.length; i++) {
            boolean main = !heading && (i == 1 || i == 2);
            JLabel cell = main ? bold(values[i], 14, TEXT) : label(values[i], heading ? 11 : 12, MUTED);
            cell.setHorizontalAlignment(SwingConstants.CENTER);
            row.add(cell);
        }
        fullWidth(row, heading ? 27 : 32);
        return row;
    }

    private List<SetRecord> setsFor(long id) {
        List<SetRecord> sets = daySets.get(id);
        return sets == null ? List.of() : sets.stream()
                .sorted(Comparator.comparingInt(SetRecord::getSetNo)).toList();
    }

    private void showDayMenu() {
        JPopupMenu menu = ViewSupport.actionMenu();
        menu.add(ViewSupport.actionItem("이 날짜 운동 추가·수정", "edit", false, () -> {
            if (openedDate != null) onEditDay.accept(openedDate);
        }));
        menu.add(ViewSupport.actionItem("여러 기록 선택", "select", false, () -> setSelectionMode(true)));
        showMenu(menu, selectButton);
    }

    private void showExerciseMenu(JButton button, Row row, List<SetRecord> currentSets) {
        WorkoutRecord record = row.record();
        JPopupMenu menu = ViewSupport.actionMenu();
        menu.add(ViewSupport.actionItem("기록 수정", "edit", false, () -> onEditRecord.accept(record)));
        WorkoutRecord previous = records.stream()
                .filter(r -> r.getExerciseId() == record.getExerciseId()
                        && r.getWorkoutDate().isBefore(record.getWorkoutDate())
                        && !setsFor(r.getRecordId()).isEmpty())
                .max(Comparator.comparing(WorkoutRecord::getWorkoutDate)
                        .thenComparingLong(WorkoutRecord::getRecordId)).orElse(null);
        if (previous != null) {
            menu.add(ViewSupport.actionItem("이전 운동 비교", "compare", false, () -> new ComparisonDialog(owner, row.name(),
                    previous, setsFor(previous.getRecordId()), record, currentSets).setVisible(true)));
        }
        menu.add(ViewSupport.actionItem("상세 기록", "detail", false, () -> {
            selectedRecordId = record.getRecordId();
            onOpen.accept(record.getRecordId());
        }));
        ViewSupport.actionSeparator(menu);
        menu.add(ViewSupport.actionItem("기록 삭제", "delete", true, () -> deleteOne(record, row.name())));
        showMenu(menu, button);
    }

    private void showMenu(JPopupMenu menu, JButton button) {
        menu.show(button, Math.min(0, button.getWidth() - menu.getPreferredSize().width), button.getHeight() + 4);
    }

    private void deleteOne(WorkoutRecord record, String name) {
        if (!AppDialogs.confirm(this, "운동 기록 삭제", name + "의 기록과 모든 세트를 삭제할까요?",
                "취소", "삭제", true)) return;
        long id = record.getRecordId();
        try {
            controller.deleteRecord(id);
            records.removeIf(r -> r.getRecordId() == id);
            setCounts.remove(id);
            daySets.remove(id);
            collapsedRecords.remove(id);
            selectedRecordId = null;
            refreshKeepingScroll();
        } catch (SQLException ex) {
            error(ex.getMessage());
        }
    }

    private static class DayContent extends JPanel implements Scrollable {
        DayContent() {
            setBackground(BG);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setBorder(new EmptyBorder(0, 0, 0, 3));
        }
        public Dimension getPreferredScrollableViewportSize() { return new Dimension(360, 500); }
        public int getScrollableUnitIncrement(Rectangle r, int orientation, int direction) { return 20; }
        public int getScrollableBlockIncrement(Rectangle r, int orientation, int direction) { return Math.max(20, r.height - 40); }
        public boolean getScrollableTracksViewportWidth() { return true; }
        public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private void updateFilterButton() {

        int filters = 0;

        if (dateField.getDate() != null) filters++;

        if (partCombo.getSelectedIndex() > 0) filters++;

        filterButton.setText(
                filters == 0 ? "필터" : "필터 " + filters);

        boolean active =
                filters > 0 || filterPanel.isVisible();

        filterButton.setBackground(active ? TEXT : CARD);

        filterButton.setForeground(active ? BG : TEXT);
    }

    // 다중 선택 및 삭제

    private void setSelectionMode(boolean enabled) {

        selectionMode = enabled;

        selected.clear();
        list.clearSelection();

        updateSelection();
    }

    private void toggleAll() {

        if (visibleIds.isEmpty()) return;

        boolean all = selected.size() == visibleIds.size();

        selected.clear();

        if (!all)
            selected.addAll(visibleIds);

        updateSelection();
    }

    private void updateSelection() {

        boolean dayView = openedDate != null && !selectionMode;
        selectButton.setText(selectionMode ? "취소" : dayView ? "···" : "선택");
        selectButton.setFont(AppTheme.regular(dayView ? 23 : 13));
        selectButton.setToolTipText(dayView ? "날짜 기록 메뉴" : null);
        selectButton.getAccessibleContext().setAccessibleName(dayView ? "날짜 기록 메뉴" : selectButton.getText());
        allButton.setVisible(selectionMode);
        deleteButton.setVisible(selectionMode);
        deletePanel.setVisible(selectionMode);
        Component view = dayView ? dayContent : list;
        if (scroll.getViewport().getView() != view) {
            scroll.setViewportView(view);
        }

        int sets = visibleIds.stream().mapToInt(id -> setCounts.getOrDefault(id, 0)).sum();
        String summary = openedDate == null
                ? visibleDayCount + "일 · " + visibleIds.size() + "종목"
                : visibleIds.size() + "종목 · " + sets + "세트"
                    + ((!normalize(search.getText()).isEmpty() || partCombo.getSelectedIndex() > 0)
                        ? " · 필터 적용" : "");
        count.setText(selectionMode
                ? (selected.isEmpty() ? "삭제할 기록을 선택하세요" : selected.size() + "개 선택됨")
                : summary);
        count.setToolTipText(selectionMode
                ? "현재 표시된 기록만 선택됩니다." : null);

        allButton.setText(
                !selected.isEmpty()
                        && selected.size() == visibleIds.size()
                        ? "선택 해제" : "전체 선택");

        allButton.setEnabled(!visibleIds.isEmpty());

        deleteButton.setText(selected.isEmpty()
                ? "삭제할 기록 선택"
                : selected.size() + "개 기록 삭제");

        deleteButton.setEnabled(!selected.isEmpty());

        list.repaint();

        revalidate();
        repaint();
    }

    private void deleteSelected() {

        if (selected.isEmpty()) return;

        long selectedDays = records.stream()
                .filter(record -> selected.contains(record.getRecordId()))
                .map(WorkoutRecord::getWorkoutDate)
                .distinct().count();

        if (!AppDialogs.confirm(
                this,
                "운동 기록 삭제",
                selectedDays + "일의 선택된 운동 기록 " + selected.size()
                        + "개와 포함된 모든 세트를 삭제할까요?",
                "취소", "삭제", true)) return;

        int deleted = 0;

        try {

            for (long id : new ArrayList<>(selected)) {

                controller.deleteRecord(id);

                records.removeIf(
                        record -> record.getRecordId() == id);

                setCounts.remove(id);
                daySets.remove(id);
                collapsedRecords.remove(id);

                deleted++;
            }

        } catch (SQLException ex) {

            error(deleted + "개 기록 삭제 완료.\n"
                    + "나머지 삭제 중 오류가 발생했습니다.\n"
                    + ex.getMessage());
        }

        selectedRecordId = null;

        setSelectionMode(false);

        refreshKeepingScroll();
    }

    // 공통 UI

    private static String normalize(String value) {

        return value == null ? "" : value.trim()
                                    .toLowerCase(Locale.ROOT)
                                    .replaceAll("\\s+", "");
    }

    private static JPanel vertical() {

        JPanel panel = new JPanel();

        panel.setOpaque(false);

        panel.setLayout(
                new BoxLayout(panel, BoxLayout.Y_AXIS));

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

    private static JButton button(
            String text, boolean primary) {

        JButton button = new JButton(text);

        button.setFont(AppTheme.bold(13));

        button.setBackground(primary ? TEXT : CARD);

        button.setForeground(primary ? BG : TEXT);

        button.setBorderPainted(false);

        button.setCursor(Cursor.getPredefinedCursor(
                Cursor.HAND_CURSOR));

        button.putClientProperty(
                "JButton.buttonType", "roundRect");

        return button;
    }

    private static JButton textButton(String text) {

        JButton button = new JButton(text);

        button.setFont(AppTheme.regular(13));

        button.setForeground(MUTED);

        button.setContentAreaFilled(false);

        button.setBorderPainted(false);

        button.setCursor(Cursor.getPredefinedCursor(
                Cursor.HAND_CURSOR));

        return button;
    }

    private static void fullWidth(
            JComponent component, int height) {

        component.setPreferredSize(
                new Dimension(300, height));

        component.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, height));

        component.setAlignmentX(
                Component.LEFT_ALIGNMENT);
    }

    private static void alignLeft(JPanel panel) {

        for (Component component : panel.getComponents()) {

            if (component instanceof JComponent jc)
                jc.setAlignmentX(Component.LEFT_ALIGNMENT);
        }
    }

    private static void watch(
            JTextField field, Runnable action) {

        field.getDocument().addDocumentListener(
                new DocumentListener() {

                    public void insertUpdate(DocumentEvent e) {
                        action.run();
                    }

                    public void removeUpdate(DocumentEvent e) {
                        action.run();
                    }

                    public void changedUpdate(DocumentEvent e) {
                        action.run();
                    }
                });
    }

    private void error(String message) {

        JOptionPane.showMessageDialog(
                this, message,
                "운동 기록 확인",
                JOptionPane.WARNING_MESSAGE);
    }

    // 선택 아이콘

    private static class SelectionIcon implements Icon {

        private final boolean checked;
        private final boolean partial;

        SelectionIcon(boolean checked) {
            this(checked, false);
        }

        SelectionIcon(boolean checked, boolean partial) {
            this.checked = checked;
            this.partial = partial;
        }

        public int getIconWidth() { return 20; }

        public int getIconHeight() { return 20; }

        public void paintIcon(
                Component c, Graphics graphics, int x, int y) {

            Graphics2D g = (Graphics2D) graphics.create();

            g.translate(x, y);

            g.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);

            g.setStroke(new BasicStroke(
                    1.6f,
                    BasicStroke.CAP_ROUND,
                    BasicStroke.JOIN_ROUND));

            if (partial) {
                g.setColor(TEXT);
                g.fillOval(1, 1, 18, 18);
                g.setColor(BG);
                g.drawLine(5, 10, 15, 10);
            } else if (checked) {

                g.setColor(TEXT);
                g.fillOval(1, 1, 18, 18);

                g.setColor(BG);

                g.drawLine(5, 10, 9, 14);
                g.drawLine(9, 14, 15, 7);

            } else {

                g.setColor(MUTED);
                g.drawOval(1, 1, 18, 18);
            }

            g.dispose();
        }
    }

    // 둥근 필터 카드

    private static class RoundedPanel extends JPanel {

        final Color color;

        RoundedPanel(Color color) {

            this.color = color;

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

            g.fillRoundRect(0, 0,
                    getWidth(), getHeight(),
                    CARD_ARC, CARD_ARC);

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

    // 하루 전체를 하나의 카드처럼 표시

    private static class GroupRow extends JPanel {

        final Color color;
        final boolean first;
        final boolean last;

        GroupRow(Color color, boolean first, boolean last) {

            this.color = color;
            this.first = first;
            this.last = last;

            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics graphics) {

            Graphics2D g = (Graphics2D) graphics.create();

            g.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);

            int width = getWidth();
            int height = getHeight();

            g.setColor(color);

            g.fillRoundRect(
                    0, 0, width, height,
                    CARD_ARC, CARD_ARC);

            if (!first)
                g.fillRect(0, 0, width, height / 2);

            if (!last)
                g.fillRect(
                        0, height / 2,
                        width, height - height / 2);

            if (first && !last) {

                g.setColor(LINE);

                g.drawLine(
                        14, height - 1,
                        width - 14, height - 1);
            }

            g.dispose();

            super.paintComponent(graphics);
        }
    }
}
