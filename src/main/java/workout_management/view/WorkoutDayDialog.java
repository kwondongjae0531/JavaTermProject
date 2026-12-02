package workout_management.view;

import workout_management.controller.WorkoutController;
import workout_management.domain.*;
import workout_management.util.AppTheme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.*;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.text.DecimalFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.prefs.Preferences;
import java.util.prefs.BackingStoreException;

import static workout_management.util.AppTheme.*;

public class WorkoutDayDialog extends JPanel {

    private static final String WORKOUT_UI_VERSION = "optimized-20261202-v1";

    private static final String[] PARTS = {
            "전체", "가슴", "등", "하체", "어깨", "팔", "복근"
    };

    private static final Set<String> BODYWEIGHT = Set.of(
            "풀업", "턱걸이", "친업", "딥스",
            "푸시업", "푸쉬업", "팔굽혀펴기",
            "행잉레그레이즈", "레그레이즈",
            "ab슬라이드", "ab롤아웃",
            "맨몸스쿼트", "맨몸딥스", "맨몸풀업",
            "중량딥스", "중량풀업", "중량턱걸이"
    );

    private static final Color EXERCISE_CARD = new Color(33, 35, 39);
    private static final Color SET_ROW = new Color(43, 46, 51);
    private static final Color CURRENT_ROW = new Color(53, 66, 59);
    private static final Color PENDING_DOT = new Color(215, 217, 218);
    private ExerciseCard activeExercise;

    // Only one visible exercise is emphasized. This is transient UI state.
    private ExerciseCard highlightedExercise() {
        if (activeExercise != null && exerciseCards.contains(activeExercise)
                && activeExercise.expanded && activeExercise.hasDraft()) return activeExercise;
        for (ExerciseCard card : exerciseCards)
            if (card.expanded && card.hasDraft()) return card;
        return null;
    }

    private void updateSetHighlights() {
        for (ExerciseCard card : exerciseCards)
            for (SetLine line : card.lines) line.updateAppearance();
    }

    private void activateExercise(ExerciseCard card) {
        if (!exerciseCards.contains(card)) return;
        if (activeExercise != card) {
            ExerciseCard previous = activeExercise;
            activeExercise = card;
            if (previous != null && exerciseCards.contains(previous) && previous.canAutoCollapse())
                previous.setExpanded(false);
            updateSetHighlights();
        }
    }

    // 이전 세트 기록은 보조 정보이므로 작고 차분하게 표시합니다.
    private static final int PREVIOUS_FONT_SIZE = 10;
    private static final Color PREVIOUS_TEXT = new Color(160, 160, 160);

    private static String lastSelectedPart = "전체";

    private final JFrame frameOwner;
    private final WorkoutController controller;
    private final LocalDate date;
    private final Runnable onFinish;

    private final ArrayList<Exercise> exercises;
    private final ArrayList<WorkoutRecord> records;
    private final ArrayList<ExerciseCard> exerciseCards =
            new ArrayList<>();

    private final CardLayout layout = new CardLayout();
    private final JPanel screens = new JPanel(layout);
    private final ScrollableCards cards = new ScrollableCards();

    private final JButton addExerciseButton = button("+ 운동 추가", true);
    private final JButton finishWorkoutButton = button("운동 완료", true);
    private final Component bottomGap = Box.createVerticalStrut(8);

    private final JLabel exerciseCount = bold("0", 23, TEXT);
    private final JLabel setCount = bold("0", 23, TEXT);
    private final JLabel volumeCount = bold("0", 23, TEXT);

    private final JTextField search = new JTextField();
    private final JLabel resultCount = label("", 12, MUTED);
    private final LinkedHashSet<Long> selectedExerciseIds = new LinkedHashSet<>();
    private final JButton confirmExercises = button("운동 추가", true);
    private boolean finishConfirmed;
    private final JPanel selectedPreview = vertical();
    private final JPanel selectedTags = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
    private final JLabel selectedLabel = label("선택한 운동", 11, MUTED);


    private final DefaultListModel<PickerRow> model =
            new DefaultListModel<>();

    private final JList<PickerRow> exerciseList =
            new JList<>(model);

    private final Map<String, JButton> partButtons =
            new LinkedHashMap<>();

    private boolean allExercisesExpanded;
    private JScrollPane workoutScroll;
    private final LinkedHashSet<Long> recentIds =
            new LinkedHashSet<>();

    private final Set<Long> favoriteIds = new HashSet<>();
    private Preferences favoritePreferences;
    private Preferences orderPreferences;
    private Preferences inputPreferences;
    private final Map<Long, Integer> restDefaults = new HashMap<>();
    private final Set<Long> clearedDefaults = new HashSet<>();
    private String weightStep = "2.5"; // legacy fallback
    private final Map<Long, String> exerciseWeightSteps = new HashMap<>();

    private Integer defaultRest(long id) {
        if (clearedDefaults.contains(id)) return null;
        if (restDefaults.containsKey(id)) return restDefaults.get(id);
        if (inputPreferences == null) return null;
        try {
            int value = inputPreferences.getInt("rest-" + id, -1);
            return value > 0 && value <= 999999 ? value : null;
        } catch (SecurityException | IllegalStateException e) { return null; }
    }

    private void setDefaultRest(long id, Integer seconds) {
        if (seconds == null) { restDefaults.remove(id); clearedDefaults.add(id); }
        else { restDefaults.put(id, seconds); clearedDefaults.remove(id); }
        try {
            if (inputPreferences == null) throw new IllegalStateException();
            if (seconds == null) inputPreferences.remove("rest-" + id);
            else inputPreferences.putInt("rest-" + id, seconds);
            inputPreferences.flush();
        } catch (SecurityException | IllegalStateException | BackingStoreException e) {
            showError("기본 휴식시간을 이 컴퓨터에 저장할 수 없어요. 현재 화면에서만 유지됩니다.");
        }
    }

    private String weightStepFor(long id) {
        if (exerciseWeightSteps.containsKey(id)) return exerciseWeightSteps.get(id);
        if (inputPreferences != null) try {
            String step = inputPreferences.get("weight-step-" + id, weightStep);
            if (Set.of("1", "2.5", "5").contains(step)) return step;
        } catch (SecurityException | IllegalStateException ignored) { }
        return weightStep;
    }

    private void rememberWeightStep(long id, String step) {
        exerciseWeightSteps.put(id, step);
        if (inputPreferences != null) try {
            inputPreferences.put("weight-step-" + id, step);
            inputPreferences.flush();
        } catch (SecurityException | IllegalStateException | BackingStoreException ignored) { }
    }

    private boolean customOrder;
    private boolean orderWarningShown;
    private boolean searchOtherParts;
    private Long newlyRegisteredId;

    private final Map<String, Routine> routines =
            new HashMap<>();

    private final JButton routineButton =
            button("불러오기", false);

    private final RoundedPanel routineCard =
            new RoundedPanel(CARD, CARD_ARC);

    private final JLabel routineDate = label("", 12, MUTED);
    private final JLabel routineName = bold("", 15, TEXT);
    private final JLabel routineCount = label("", 12, MUTED);

    private final JButton missingButton =
            button("+ 새 운동 만들기", false);

    private final JTextField newName = new JTextField();

    private final Map<String, JToggleButton> newPartButtons = new LinkedHashMap<>();
    private final ButtonGroup newPartGroup = new ButtonGroup();
    private String newExercisePart;

    private void selectNewExercisePart(String part) {
        newExercisePart = newPartButtons.containsKey(part) ? part : null;
        if (newExercisePart == null) newPartGroup.clearSelection();
        for (var entry : newPartButtons.entrySet()) {
            boolean active = entry.getKey().equals(newExercisePart);
            JToggleButton chip = entry.getValue();
            chip.setSelected(active);
            chip.setBackground(active ? TEXT : CARD);
            chip.setForeground(active ? BG : TEXT);
        }
    }

    private final JLabel newError = label(" ", 12, RED);

    private String selectedPart = lastSelectedPart;
    private boolean registering;
    private boolean initialPicker;

    private record PickerRow(Exercise exercise, String section) {

        @Override
        public String toString() {
            return exercise == null
                    ? section : exercise.getExerciseName();
        }
    }

    private record Input(
            BigDecimal weight, int reps, Integer rest) {}

    private record Routine(
            LocalDate date, List<Exercise> exercises) {}

    public WorkoutDayDialog(
            JFrame owner,
            WorkoutController controller,
            LocalDate date,
            Runnable onFinish) throws SQLException {

        super(new BorderLayout());

        System.out.println("LIFTLOG Workout UI: " + WORKOUT_UI_VERSION);
        this.frameOwner = owner;
        this.controller = controller;
        this.date = date;
        this.onFinish = onFinish;

        setBackground(BG);

        exercises = controller.getExercises();
        records = controller.getRecords();
        loadFavorites();
        try {
            orderPreferences = Preferences.userNodeForPackage(WorkoutDayDialog.class)
                    .node("workout-order").node(Long.toString(controller.getMemberId()));
        } catch (SecurityException | IllegalStateException ex) {
            orderPreferences = null;
        }

        try {
            inputPreferences = Preferences.userNodeForPackage(WorkoutDayDialog.class)
                    .node("quick-input").node(Long.toString(controller.getMemberId()));
            String step = inputPreferences.get("weight-step", "2.5");
            if (Set.of("1", "2.5", "5").contains(step)) weightStep = step;
        } catch (SecurityException | IllegalStateException ex) { inputPreferences = null; }

        screens.setBackground(BG);

        screens.add(createWorkoutPage(), "WORKOUT");
        screens.add(createPickerPage(), "EXERCISES");
        screens.add(createNewExercisePage(), "NEW");

        add(screens, BorderLayout.CENTER);

        showScreen("WORKOUT");
    }

    private static Preferences resumePrefs(long memberId) {
        return Preferences.userNodeForPackage(WorkoutDayDialog.class).node("resume-view").node(Long.toString(memberId));
    }
    static boolean hasResume(long memberId) {
        try { return LocalDate.now().toString().equals(resumePrefs(memberId).get("date", ""))
                && !isWorkoutFinished(memberId, LocalDate.now()); }
        catch (RuntimeException ex) { return false; }
    }
    static void clearResume(long memberId) {
        try { Preferences p = resumePrefs(memberId); p.remove("date"); p.flush(); }
        catch (RuntimeException | BackingStoreException ignored) { }
    }
    void rememberResume() {
        if (!date.equals(LocalDate.now()) || isWorkoutFinished(controller.getMemberId(), date)
                || exerciseCards.stream().noneMatch(c -> c.lines.stream().anyMatch(l -> l.saved))) {
            clearResume(controller.getMemberId()); return;
        }
        try {
            Preferences p = resumePrefs(controller.getMemberId());
            p.put("collapsed", exerciseCards.stream().filter(c -> !c.expanded)
                    .map(c -> Long.toString(c.exercise.getExerciseId())).collect(java.util.stream.Collectors.joining(",")));
            p.putLong("active", activeExercise == null ? -1 : activeExercise.exercise.getExerciseId());
            p.putInt("scroll", workoutScroll == null ? 0 : workoutScroll.getVerticalScrollBar().getValue());
            p.put("date", date.toString()); p.flush();
        } catch (RuntimeException | BackingStoreException ignored) { }
    }
    void restoreResume() {
        try {
            Preferences p = resumePrefs(controller.getMemberId());
            Set<String> closed = new HashSet<>(Arrays.asList(p.get("collapsed", "").split(",")));
            for (ExerciseCard c : exerciseCards) c.setExpanded(!closed.contains(Long.toString(c.exercise.getExerciseId())));
            activeExercise = findCard(p.getLong("active", -1));
            updateSetHighlights();
            int y = p.getInt("scroll", 0);
            SwingUtilities.invokeLater(() -> { if (workoutScroll != null) workoutScroll.getVerticalScrollBar().setValue(y); });
        } catch (RuntimeException ignored) { }
    }

    public boolean consumeFinishConfirmation() {
        boolean confirmed = finishConfirmed;
        finishConfirmed = false;
        return confirmed;
    }

    public static boolean isBodyweight(String name) {
        return BODYWEIGHT.contains(normalize(name));
    }

    public static String formatWeight(
            BigDecimal weight, boolean bodyweight) {

        String value = weight.stripTrailingZeros().toPlainString();

        if (bodyweight)
            return weight.signum() == 0 ? "맨몸" : "+" + value;

        return value;
    }

    private static String normalize(String text) {

        return text == null ? "" : text.trim()
                                   .toLowerCase(Locale.ROOT)
                                   .replaceAll("\\s+", "");
    }

    private static boolean matchesExercise(String rawName, String keyword) {
        String name = normalize(rawName);
        if (name.contains(keyword)) return true;
        if (Set.of("사레레", "레터럴레이즈", "lateralraise").contains(keyword) && (name.contains("사이드레터럴레이즈") || name.contains("측면레터럴레이즈") || name.contains("사이드래터럴레이즈"))) return true;
        if (Set.of("인클", "incline").contains(keyword) && (name.contains("인클라인"))) return true;
        if (Set.of("랫풀", "latpulldown", "렛풀").contains(keyword) && (name.contains("랫풀다운") || name.contains("렛풀다운"))) return true;
        if (Set.of("벤치", "benchpress").contains(keyword) && (name.contains("벤치프레스"))) return true;
        if (Set.of("데드", "deadlift").contains(keyword) && (name.contains("데드리프트"))) return true;
        if (Set.of("스쿼트", "squat").contains(keyword) && (name.contains("스쿼트"))) return true;
        if (Set.of("오버헤드", "ohp", "숄프").contains(keyword) && (name.contains("숄더프레스") || name.contains("오버헤드프레스"))) return true;
        if (Set.of("턱걸이", "pullup").contains(keyword) && (name.contains("풀업") || name.contains("턱걸이"))) return true;
        if (Set.of("딥", "dips").contains(keyword) && (name.contains("딥스"))) return true;
        if (Set.of("티바", "tbarrow").contains(keyword) && (name.contains("티바로우") || name.contains("t바로우"))) return true;
        if (Set.of("레그프", "legpress").contains(keyword) && (name.contains("레그프레스"))) return true;
        if (Set.of("페풀", "facepull").contains(keyword) && (name.contains("페이스풀"))) return true;
        if (Set.of("이두컬", "bicepscurl").contains(keyword) && (name.contains("바벨컬") || name.contains("덤벨컬") || name.contains("해머컬") || name.contains("이두컬"))) return true;
        if (Set.of("삼두", "triceps").contains(keyword) && (name.contains("트라이셉스") || name.contains("푸시다운") || name.contains("삼두") || name.contains("푸쉬다운"))) return true;
        return false;
    }

    // 날짜별 완료 상태는 계정별 로컬 설정으로만 관리합니다.
    private static Preferences workoutStatus(long memberId) {
        return Preferences.userNodeForPackage(WorkoutDayDialog.class)
                .node("workout-status").node(Long.toString(memberId));
    }
    static boolean isWorkoutFinished(long memberId, LocalDate date) {
        try { return workoutStatus(memberId).getBoolean(date.toString(), false); }
        catch (SecurityException | IllegalStateException ex) { return false; }
    }
    private void markWorkoutFinished(boolean finished) {
        try {
            Preferences pref = workoutStatus(controller.getMemberId());
            pref.putBoolean(date.toString(), finished);
            pref.flush();
        } catch (SecurityException | IllegalStateException | BackingStoreException ignored) { }
    }

    // 운동 입력 화면

    private JPanel createWorkoutPage() throws SQLException {

        JPanel page = new JPanel(new BorderLayout(0, 12));
        page.setBackground(BG);

        JPanel top = vertical();

        top.add(header(
                date.equals(LocalDate.now())
                        ? "오늘의 운동" : "운동 기록",
                date.format(DateTimeFormatter.ofPattern("yy.MM.dd")),
                onFinish));

        top.add(Box.createVerticalStrut(12));

        RoundedPanel summary = new RoundedPanel(CARD, CARD_ARC);

        summary.setLayout(new GridLayout(1, 3, 8, 0));
        summary.setBorder(new EmptyBorder(14, 14, 14, 14));

        summary.add(metric("종목", exerciseCount));
        summary.add(metric("세트", setCount));
        summary.add(metric("운동량", volumeCount));

        volumeCount.setToolTipText("입력 중량 × 반복 횟수의 합계");

        top.add(summary);
        alignLeft(top);

        page.add(top, BorderLayout.NORTH);

        for (WorkoutRecord record : records) {

            if (!record.getWorkoutDate().equals(date)) continue;

            Exercise exercise = findExercise(record.getExerciseId());

            if (exercise != null)
                exerciseCards.add(new ExerciseCard(exercise, record));
        }

        restoreExerciseOrder();
        rebuildCards();
        refreshSummary();

        workoutScroll = scroll(cards);
        page.add(workoutScroll, BorderLayout.CENTER);

        JPanel bottom = vertical();

        addExerciseButton.addActionListener(e ->
                runAction(this::openPicker));

        fullWidth(finishWorkoutButton, 48);
        finishWorkoutButton.addActionListener(e -> runAction(() -> {

            long pending = exerciseCards.stream().flatMap(card -> card.lines.stream())
                    .filter(line -> !line.saved && line.dirty).count();
            if (pending > 0 && !AppDialogs.confirm(this, "운동 완료",
                    "직접 입력했지만 완료하지 않은 세트가 " + pending + "개 있어요. 저장하고 운동을 완료할까요?",
                    "계속 기록", "저장 및 완료", false)) return;
            savePending();
            finishConfirmed = exerciseCards.stream()
                    .flatMap(card -> card.lines.stream()).anyMatch(line -> line.saved);
            if (!finishConfirmed) { showError("완료한 세트가 없어요."); return; }
            markWorkoutFinished(true);
            onFinish.run();
        }));

        bottom.add(addExerciseButton);
        bottom.add(bottomGap);
        bottom.add(finishWorkoutButton);

        page.add(bottom, BorderLayout.SOUTH);
        updateBottomActions();

        return page;
    }

    // 운동 선택 화면

    private JPanel createPickerPage() {

        JPanel page = new JPanel(new BorderLayout(0, 8));
        page.setBackground(BG);

        JPanel top = vertical();

        JPanel heading = header(
                "운동 선택", "",
                this::backFromPicker);

        top.add(heading);
        top.add(Box.createVerticalStrut(10));

        styleField(search);

        search.putClientProperty(
                "JTextField.placeholderText", "운동 검색");

        search.putClientProperty(
                "JTextField.showClearButton", true);

        search.getAccessibleContext().setAccessibleName("운동 검색");
        ViewSupport.clearSearchOnEscape(search);
        JPanel searchRow = new JPanel(new BorderLayout(8, 0));
        searchRow.setOpaque(false);
        fullWidth(searchRow, BUTTON_HEIGHT);
        search.setMinimumSize(new Dimension(0, BUTTON_HEIGHT));
        JButton create = button("+ 새 운동 등록", false);
        create.setFont(AppTheme.bold(12));
        create.setMargin(new Insets(0, 8, 0, 8));
        create.setPreferredSize(new Dimension(116, BUTTON_HEIGHT));
        create.setToolTipText("목록에 없는 운동 종목을 등록합니다.");
        create.addActionListener(e -> openNewExercise());
        searchRow.add(search, BorderLayout.CENTER);
        searchRow.add(create, BorderLayout.EAST);

        top.add(searchRow);
        top.add(Box.createVerticalStrut(10));

        JPanel filters = new JPanel(new GridLayout(1, 7, 4, 0));

        filters.setOpaque(false);

        fullWidth(filters, 38);

        for (String part : PARTS) {

            JButton chip = button(part, false);

            chip.setFont(AppTheme.regular(12));
            chip.setMargin(new Insets(0, 0, 0, 0));

            chip.addActionListener(e -> {

                selectedPart = part;
                lastSelectedPart = part;

                filterExercises();
            });

            partButtons.put(part, chip);
            filters.add(chip);
        }

        top.add(filters);
        top.add(Box.createVerticalStrut(8));

        // 이전 운동 종목을 한 번에 불러오기

        routineCard.setLayout(new BorderLayout(12, 0));
        routineCard.setBorder(new EmptyBorder(12, 14, 12, 12));

        JPanel routineInfo = vertical();
        routineInfo.add(routineDate);
        routineInfo.add(Box.createVerticalStrut(4));
        routineInfo.add(routineName);
        routineInfo.add(Box.createVerticalStrut(3));
        routineInfo.add(routineCount);
        alignLeft(routineInfo);

        routineButton.setBackground(FIELD);
        routineButton.setFont(AppTheme.bold(13));
        routineButton.setPreferredSize(new Dimension(90, 36));
        routineButton.setMargin(new Insets(0, 0, 0, 0));
        routineButton.addActionListener(e ->
                runAction(this::loadPreviousRoutine));

        JPanel routineAction = new JPanel(new GridBagLayout());
        routineAction.setOpaque(false);
        routineAction.add(routineButton);

        routineCard.add(routineInfo, BorderLayout.CENTER);
        routineCard.add(routineAction, BorderLayout.EAST);
        routineCard.setVisible(false);
        top.add(routineCard);

        JPanel countRow = new JPanel(new BorderLayout());

        countRow.setOpaque(false);

        JButton manage = textButton("내 운동 관리 ›");

        manage.setPreferredSize(new Dimension(110, 36));

        manage.addActionListener(e ->
                runAction(this::manageExercises));

        countRow.add(resultCount, BorderLayout.WEST);
        countRow.add(manage, BorderLayout.EAST);

        top.add(countRow);

        alignLeft(top);

        page.add(top, BorderLayout.NORTH);

        exerciseList.setBackground(BG);
        exerciseList.setForeground(TEXT);

        exerciseList.setSelectionMode(
                ListSelectionModel.SINGLE_SELECTION);

        exerciseList.setCursor(Cursor.getPredefinedCursor(
                Cursor.HAND_CURSOR));

        exerciseList.setCellRenderer(
                (list, item, index, selected, focused) -> {

                    if (item.exercise() == null) {

                        JLabel title = bold(item.section(), 12, MUTED);

                        title.setBorder(new EmptyBorder(10, 4, 6, 4));

                        title.setPreferredSize(new Dimension(300, 32));

                        return title;
                    }

                    Exercise exercise = item.exercise();

                    JPanel wrapper = new JPanel(new BorderLayout());

                    wrapper.setBackground(BG);
                    wrapper.setBorder(new EmptyBorder(2, 0, 2, 0));
                    wrapper.setPreferredSize(new Dimension(300, 58));

                    boolean chosen = selectedExerciseIds.contains(exercise.getExerciseId());
                    RoundedPanel card = new RoundedPanel(
                            chosen || selected ? FIELD : CARD, 20);

                    card.setLayout(new BorderLayout(8, 0));
                    card.setBorder(new EmptyBorder(9, 14, 9, 14));

                    JPanel info = vertical();

                    info.add(bold(exercise.getExerciseName(), 15, TEXT));
                    info.add(Box.createVerticalStrut(3));

                    String description = exercise.getBodyPart();

                    if (exercise.getRegisteredMemberId() != null)
                        description += " · 내 운동";

                    boolean added = findCard(exercise.getExerciseId()) != null;

                    if (added) description += " · 추가됨";

                    info.add(label(description, 12, MUTED));

                    card.add(info, BorderLayout.CENTER);

                    JPanel actions = new JPanel(new GridLayout(1, 2, 4, 0));
                    actions.setOpaque(false);
                    actions.setPreferredSize(new Dimension(60, 32));
                    JLabel star = centered(favoriteIds.contains(exercise.getExerciseId())
                            ? "★" : "☆", 18,
                            favoriteIds.contains(exercise.getExerciseId()) ? TEXT : MUTED);
                    actions.add(star);
                    JLabel selectionMark = new JLabel(
                            new SetCompletionIcon(added || chosen, !added && !chosen),
                            SwingConstants.CENTER);
                    selectionMark.getAccessibleContext().setAccessibleName(
                            added ? "추가됨" : chosen ? "선택됨" : "선택 안 됨");
                    actions.add(selectionMark);
                    card.add(actions, BorderLayout.EAST);

                    wrapper.add(card);

                    return wrapper;
                });

        exerciseList.addMouseListener(new MouseAdapter() {

            @Override
            public void mouseClicked(MouseEvent e) {

                if (!SwingUtilities.isLeftMouseButton(e)
                        || e.getClickCount() != 1) return;

                int index = exerciseList.locationToIndex(e.getPoint());

                if (index < 0) return;

                Rectangle bounds =
                        exerciseList.getCellBounds(index, index);

                if (bounds == null || !bounds.contains(e.getPoint())) return;
                PickerRow item = model.get(index);
                int fromRight = bounds.x + bounds.width - e.getX();
                // Renderer: 14px right inset, 28px add, 4px gap, 28px star.
                if (item.exercise() != null && fromRight > 46 && fromRight <= 74) {
                    toggleFavorite(item.exercise());
                } else {
                    activatePickerRow(item);
                }
            }
        });

        exerciseList.getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke("ENTER"), "selectExercise");

        exerciseList.getActionMap().put(
                "selectExercise", new AbstractAction() {

                    @Override
                    public void actionPerformed(ActionEvent e) {
                        activatePickerRow(exerciseList.getSelectedValue());
                    }
                });

        exerciseList.getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke("F"), "toggleFavorite");
        exerciseList.getActionMap().put("toggleFavorite", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                PickerRow item = exerciseList.getSelectedValue();
                if (item != null && item.exercise() != null) toggleFavorite(item.exercise());
            }
        });
        exerciseList.setToolTipText("종목을 눌러 선택·해제 · 별 또는 F 키로 즐겨찾기");

        search.addActionListener(e -> {

            List<Exercise> matches = Collections.list(model.elements())
                    .stream()
                    .map(PickerRow::exercise)
                    .filter(Objects::nonNull)
                    .toList();

            if (matches.size() == 1) {

                toggleExerciseSelection(matches.get(0));

            } else if (matches.isEmpty()
                    && !search.getText().isBlank()) {

                if (searchOtherParts) searchAllParts();
                else openNewExercise();

            } else {

                for (int i = 0; i < model.size(); i++) {

                    if (model.get(i).exercise() != null) {

                        exerciseList.setSelectedIndex(i);
                        exerciseList.requestFocusInWindow();

                        break;
                    }
                }
            }
        });

        watch(search, this::filterExercises);

        page.add(scroll(exerciseList), BorderLayout.CENTER);

        missingButton.setPreferredSize(new Dimension(300, 44));

        missingButton.addActionListener(e -> {
            if (searchOtherParts) searchAllParts();
            else openNewExercise();
        });

        JPanel pickerBottom = vertical();
        fullWidth(missingButton, 44);
        fullWidth(confirmExercises, 48);
        confirmExercises.addActionListener(e -> runAction(this::addSelectedExercises));
        pickerBottom.add(missingButton);
        selectedTags.setOpaque(false);
        JPanel previewHeader = new JPanel(new BorderLayout());
        previewHeader.setOpaque(false);
        previewHeader.add(selectedLabel, BorderLayout.WEST);
        JButton clearSelection = textButton("전체 해제");
        clearSelection.addActionListener(e -> { selectedExerciseIds.clear(); updatePickerSelection(); updateRoutineButton(); });
        previewHeader.add(clearSelection, BorderLayout.EAST);
        selectedPreview.add(previewHeader);
        // 가로로만 스크롤하여 목록 높이를 일정하게 유지합니다.
        JPanel tagLine = new JPanel();
        tagLine.setOpaque(false);
        tagLine.setLayout(new BoxLayout(tagLine, BoxLayout.X_AXIS));
        selectedTags.setLayout(new BoxLayout(selectedTags, BoxLayout.X_AXIS));
        tagLine.add(selectedTags);
        JScrollPane tagScroll = new JScrollPane(tagLine, JScrollPane.VERTICAL_SCROLLBAR_NEVER, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        tagScroll.setBorder(null);
        tagScroll.setOpaque(false);
        tagScroll.getViewport().setOpaque(false);
        tagScroll.getHorizontalScrollBar().setUnitIncrement(30);
        fullWidth(tagScroll, 48);
        selectedPreview.add(tagScroll);
        selectedPreview.setVisible(false);
        pickerBottom.add(selectedPreview);
        pickerBottom.add(confirmExercises);
        page.add(pickerBottom, BorderLayout.SOUTH);

        filterExercises();

        return page;
    }

    private void activatePickerRow(PickerRow item) {

        if (item != null && item.exercise() != null) toggleExerciseSelection(item.exercise());
        else if (item != null && item.section().startsWith("전체 운동  ")) {
            allExercisesExpanded = !allExercisesExpanded;
            filterExercises();
        }
    }

    private void toggleExerciseSelection(Exercise exercise) {
        long id = exercise.getExerciseId();
        if (findCard(id) != null) return;
        if (!selectedExerciseIds.remove(id)) selectedExerciseIds.add(id);
        updatePickerSelection();
        updateRoutineButton();
    }

    private void updatePickerSelection() {
        int count = selectedExerciseIds.size();
        confirmExercises.setText(count == 0 ? "운동 추가" : count + "종목 추가");
        confirmExercises.setEnabled(count > 0);
        exerciseList.repaint();
        selectedLabel.setText("선택한 운동 · " + count);
        selectedTags.removeAll();
        for (long id : selectedExerciseIds) {
            Exercise exercise = findExercise(id);
            if (exercise == null) continue;
            JButton tag = button(exercise.getExerciseName() + "  ×", false);
            tag.setFont(AppTheme.regular(12));
            tag.setToolTipText(exercise.getExerciseName() + " 선택 해제");
            tag.addActionListener(e -> { selectedExerciseIds.remove(id); updatePickerSelection(); updateRoutineButton(); });
            selectedTags.add(tag);
            selectedTags.add(Box.createHorizontalStrut(5));
        }
        selectedPreview.setVisible(count > 0);
        selectedPreview.revalidate();
        selectedPreview.repaint();
    }

    private void addSelectedExercises() throws SQLException {
        if (selectedExerciseIds.isEmpty()) return;
        List<Exercise> selected = selectedExerciseIds.stream().map(this::findExercise)
                .filter(Objects::nonNull).toList();
        addExercises(selected);
    }

    // 계정별 즐겨찾기: DB 스키마는 변경하지 않음
    private void loadFavorites() {
        try {
            favoritePreferences = Preferences.userNodeForPackage(WorkoutDayDialog.class)
                    .node("favorites").node(Long.toString(controller.getMemberId()));
            for (Exercise exercise : exercises) {
                long id = exercise.getExerciseId();
                if (favoritePreferences.getBoolean(Long.toString(id), false)) favoriteIds.add(id);
            }
        } catch (SecurityException | IllegalStateException ex) {
            favoritePreferences = null;
        }
    }

    private void toggleFavorite(Exercise exercise) {
        long id = exercise.getExerciseId();
        boolean active = !favoriteIds.contains(id);
        if (active) favoriteIds.add(id); else favoriteIds.remove(id);
        if (favoritePreferences != null) {
            try {
                String key = Long.toString(id);
                if (active) favoritePreferences.putBoolean(key, true);
                else favoritePreferences.remove(key);
                favoritePreferences.flush();
            } catch (SecurityException | IllegalStateException | BackingStoreException ex) {
                favoritePreferences = null;
                showError("즐겨찾기를 이 컴퓨터에 저장할 수 없어요. 현재 화면에서만 유지됩니다.");
            }
        }
        filterExercises();
        for (int i = 0; i < model.size(); i++) {
            Exercise candidate = model.get(i).exercise();
            if (candidate != null && candidate.getExerciseId() == id) {
                exerciseList.setSelectedIndex(i);
                exerciseList.ensureIndexIsVisible(i);
                break;
            }
        }
    }

    // 최근 운동과 이전 루틴 조회

    private void loadPickerData() throws SQLException {

        recentIds.clear();
        routines.clear();

        ArrayList<WorkoutRecord> sorted =
                new ArrayList<>(records);

        sorted.sort(Comparator
                .comparing(WorkoutRecord::getWorkoutDate)
                .reversed()
                .thenComparingLong(WorkoutRecord::getRecordId));

        Map<Long, Integer> counts = controller.getSetCounts();
        for (WorkoutRecord record : sorted) {

            LocalDate workoutDate = record.getWorkoutDate();

            if (record.getRecordId() == 0
                    || workoutDate.isAfter(date)) continue;

            Exercise exercise = findExercise(record.getExerciseId());

            if (exercise == null) continue;

            boolean recentNeeded = recentIds.size() < 5
                    && !recentIds.contains(exercise.getExerciseId());

            boolean earlier = workoutDate.isBefore(date);

            boolean allNeeded = earlier
                    && needsRoutine("전체", workoutDate);

            boolean partNeeded = earlier
                    && needsRoutine(exercise.getBodyPart(), workoutDate);

            if (!recentNeeded && !allNeeded && !partNeeded)
                continue;

            if (counts.getOrDefault(record.getRecordId(), 0) == 0)
                continue;

            if (recentNeeded)
                recentIds.add(exercise.getExerciseId());

            if (allNeeded)
                addRoutineExercise("전체", workoutDate, exercise);

            if (partNeeded)
                addRoutineExercise(
                        exercise.getBodyPart(), workoutDate, exercise);
        }
        // 이전 루틴도 해당 컴퓨터에 저장한 종목 순서가 있으면 적용합니다.
        for (Routine routine : routines.values()) {
            Map<Long, Integer> order = readOrder(routine.date());
            routine.exercises().sort(Comparator.comparingInt(e ->
                    order.getOrDefault(e.getExerciseId(), Integer.MAX_VALUE)));
        }
    }

    private boolean needsRoutine(String part, LocalDate workoutDate) {

        Routine routine = routines.get(part);

        return routine == null || routine.date().equals(workoutDate);
    }

    private void addRoutineExercise(
            String part, LocalDate date, Exercise exercise) {

        Routine routine = routines.computeIfAbsent(part,
                key -> new Routine(date, new ArrayList<>()));

        boolean exists = routine.exercises().stream().anyMatch(
                e -> e.getExerciseId() == exercise.getExerciseId());

        if (!exists) routine.exercises().add(exercise);
    }

    private void updateRoutineButton() {

        Routine routine = routines.get(selectedPart);

        if (routine == null || !search.getText().isBlank()) {
            routineCard.setVisible(false);
            return;
        }

        List<Exercise> available = routine.exercises().stream()
                .filter(e -> findCard(e.getExerciseId()) == null
                        && !selectedExerciseIds.contains(e.getExerciseId()))
                .toList();

        if (available.isEmpty()) {
            routineCard.setVisible(false);
            return;
        }

        String day = routine.date().format(
                DateTimeFormatter.ofPattern("M월 d일"));

        String part = selectedPart.equals("전체")
                ? available.stream().map(Exercise::getBodyPart)
                .distinct().count() == 1
                  ? available.get(0).getBodyPart() : "여러 부위"
                : selectedPart;

        routineDate.setText("지난 운동 · " + day + " · " + part);

        String first = available.get(0).getExerciseName();
        routineName.setText(first + (available.size() > 1
                ? " 외 " + (available.size() - 1) + "종목" : ""));
        routineName.setToolTipText(String.join(", ", available.stream()
                .map(Exercise::getExerciseName).toList()));
        routineButton.setText(selectedExerciseIds.isEmpty() ? "불러오기" : "선택");
        routineCount.setText(available.size() + (selectedExerciseIds.isEmpty() ? "종목 추가" : "종목 선택"));
        routineCard.setVisible(true);
    }

    private void loadPreviousRoutine() throws SQLException {
        Routine routine = routines.get(selectedPart);
        if (routine == null) return;
        if (selectedExerciseIds.isEmpty()) {
            addExercises(routine.exercises());
            return;
        }
        for (Exercise exercise : routine.exercises()) {
            if (findCard(exercise.getExerciseId()) == null)
                selectedExerciseIds.add(exercise.getExerciseId());
        }
        filterExercises();
    }

    // 운동 목록 검색

    private void searchAllParts() {
        selectedPart = "전체";
        lastSelectedPart = selectedPart;
        filterExercises();
        search.requestFocusInWindow();
    }

    private void filterExercises() {

        String keyword = normalize(search.getText());

        ArrayList<Exercise> matches = new ArrayList<>();

        for (Exercise exercise : exercises) {

            boolean partMatch = selectedPart.equals("전체")
                    || selectedPart.equals(exercise.getBodyPart());

            boolean nameMatch =
                    matchesExercise(exercise.getExerciseName(), keyword);

            if (partMatch && nameMatch) matches.add(exercise);
        }

        boolean otherPartResults = matches.isEmpty() && !keyword.isEmpty() && !selectedPart.equals("전체");
        if (otherPartResults) {
            for (Exercise exercise : exercises)
                if (matchesExercise(exercise.getExerciseName(), keyword)) matches.add(exercise);
        }
        matches.sort(Comparator.comparing(
                Exercise::getExerciseName));

        model.clear();

        Set<Long> shown = new HashSet<>();

        if (newlyRegisteredId != null) {
            for (Exercise exercise : matches) {
                if (exercise.getExerciseId() == newlyRegisteredId) {
                    model.addElement(new PickerRow(null, "방금 등록한 운동"));
                    model.addElement(new PickerRow(exercise, ""));
                    shown.add(exercise.getExerciseId());
                    break;
                }
            }
        }

        List<Exercise> frequent = new ArrayList<>();
        for (Exercise exercise : matches)
            if (favoriteIds.contains(exercise.getExerciseId()) && !shown.contains(exercise.getExerciseId())) frequent.add(exercise);
        for (long id : recentIds)
            for (Exercise exercise : matches)
                if (exercise.getExerciseId() == id && !shown.contains(id) && !frequent.contains(exercise)) frequent.add(exercise);
        if (keyword.isEmpty() && !frequent.isEmpty()) {
            model.addElement(new PickerRow(null, "자주 사용하는 운동"));
            for (Exercise exercise : frequent.stream().limit(5).toList()) {
                model.addElement(new PickerRow(exercise, ""));
                shown.add(exercise.getExerciseId());
            }
        }
        List<Exercise> remaining = matches.stream().filter(e -> !shown.contains(e.getExerciseId())).toList();
        if (!remaining.isEmpty()) {
            boolean foldable = keyword.isEmpty() && !shown.isEmpty();
            model.addElement(new PickerRow(null, foldable ? "전체 운동  " + (allExercisesExpanded ? "▴" : "▾") + "  (" + remaining.size() + ")" : "전체 운동"));
            if (!foldable || allExercisesExpanded)
                for (Exercise exercise : remaining) model.addElement(new PickerRow(exercise, ""));
        }

        searchOtherParts = false;
        resultCount.setText(matches.isEmpty() ? "일치하는 운동이 없어요."
                : (otherPartResults ? "전체 부위 · " : "") + matches.size() + "개 운동");

        missingButton.setText(searchOtherParts ? "전체 부위에서 검색" : "+ 새 운동 등록");
        missingButton.setVisible(matches.isEmpty() && !keyword.isEmpty());

        for (var entry : partButtons.entrySet()) {

            boolean active =
                    entry.getKey().equals(selectedPart);

            entry.getValue().setBackground(active ? TEXT : CARD);

            entry.getValue().setForeground(active ? BG : MUTED);
        }

        updatePickerSelection();
        updateRoutineButton();

        revalidate();
        repaint();
    }

    private void reloadExercises() throws SQLException {

        ArrayList<Exercise> updated = controller.getExercises();

        exercises.clear();
        exercises.addAll(updated);
        selectedExerciseIds.removeIf(id -> findExercise(id) == null || findCard(id) != null);
    }

    // 홈에서 새 운동을 시작할 때 빈 입력 화면을 건너뜁니다.
    public void openInitialPickerIfEmpty() throws SQLException {
        if (!exerciseCards.isEmpty()) return;
        openPicker();
        initialPicker = true;
    }

    // 이전 날짜의 실제 완료 종목과 저장된 종목 순서만 가져옵니다.
    public boolean startFromRoutine(LocalDate source) throws SQLException {
        if (!exerciseCards.isEmpty() || !source.isBefore(date)) return false;
        Map<Long, Integer> counts = controller.getSetCounts();
        Map<Long, Integer> order = readOrder(source);
        List<Exercise> list = records.stream()
                .filter(r -> source.equals(r.getWorkoutDate()) && counts.getOrDefault(r.getRecordId(), 0) > 0)
                .sorted(Comparator.comparingInt((WorkoutRecord r) -> order.getOrDefault(r.getExerciseId(), Integer.MAX_VALUE))
                        .thenComparingLong(WorkoutRecord::getRecordId))
                .map(r -> findExercise(r.getExerciseId())).filter(Objects::nonNull).distinct().toList();
        if (list.isEmpty()) return false;
        customOrder = true;
        addExercises(list);
        return !exerciseCards.isEmpty();
    }

    private void backFromPicker() {
        selectedExerciseIds.clear();
        updatePickerSelection();
        if (initialPicker && exerciseCards.isEmpty()) {
            onFinish.run();
        } else {
            showScreen("WORKOUT");
        }
    }

    private void openPicker() throws SQLException {

        newlyRegisteredId = null;
        allExercisesExpanded = false;
        selectedExerciseIds.clear();
        reloadExercises();
        loadPickerData();

        selectedPart = lastSelectedPart;

        search.setText("");

        filterExercises();
        exerciseList.clearSelection();

        showScreen("EXERCISES");

        SwingUtilities.invokeLater(() -> {
            if (search.isShowing()) search.requestFocusInWindow();
        });

        if (!model.isEmpty())
            exerciseList.ensureIndexIsVisible(0);
    }

    private void manageExercises() throws SQLException {

        Set<Long> activeIds = new HashSet<>();

        for (ExerciseCard card : exerciseCards)
            activeIds.add(card.exercise.getExerciseId());

        ExerciseManagementDialog dialog =
                new ExerciseManagementDialog(
                        frameOwner, controller, activeIds);

        dialog.setVisible(true);

        reloadExercises();
        loadPickerData();
        filterExercises();
    }

    // 개인 운동 등록

    private JPanel createNewExercisePage() {

        JPanel page = new JPanel(new BorderLayout(0, 18));
        page.setBackground(BG);

        page.add(header("새 운동 등록", "",
                () -> showScreen("EXERCISES")), BorderLayout.NORTH);

        JPanel form = vertical();

        form.add(label("운동 이름", 13, MUTED));
        form.add(Box.createVerticalStrut(8));

        styleField(newName);

        newName.putClientProperty(
                "JTextField.placeholderText", "예: 해머 하이로우");

        newName.setFont(AppTheme.regular(14));
        newName.putClientProperty("FlatLaf.style", "arc: 999; borderWidth: 0; focusWidth: 1; margin: 0,14,0,14");
        fullWidth(newName, 44);

        form.add(newName);
        form.add(Box.createVerticalStrut(18));

        form.add(label("운동 부위", 13, MUTED));
        form.add(Box.createVerticalStrut(8));

        JPanel choices = new JPanel(new GridLayout(2, 3, 8, 8));
        choices.setOpaque(false);
        for (String part : new String[]{"가슴", "등", "하체", "어깨", "팔", "복근"}) {
            JToggleButton chip = new JToggleButton(part);
            chip.setFont(AppTheme.regular(14));
            chip.setBackground(CARD);
            chip.setForeground(TEXT);
            chip.setBorderPainted(false);
            chip.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            chip.putClientProperty("JButton.buttonType", "roundRect");
            chip.putClientProperty("FlatLaf.style", "arc: 999; selectedBackground: #F5F5F5; selectedForeground: #17191D; focusWidth: 1; borderWidth: 0");
            chip.getAccessibleContext().setAccessibleName(part);
            newPartGroup.add(chip);
            newPartButtons.put(part, chip);
            chip.addActionListener(e -> { selectNewExercisePart(part); newError.setText(" "); });
            choices.add(chip);
        }
        fullWidth(choices, 96);
        form.add(choices);
        form.add(Box.createVerticalStrut(8));
        form.add(newError);

        alignLeft(form);

        page.add(form, BorderLayout.CENTER);

        JButton create = button("등록하고 선택", true);

        create.setPreferredSize(new Dimension(300, 48));

        create.addActionListener(e -> registerExercise());
        newName.addActionListener(e -> registerExercise());

        page.add(create, BorderLayout.SOUTH);

        return page;
    }

    private void openNewExercise() {

        newName.setText(search.getText().trim());
        newError.setText(" ");

        selectNewExercisePart(selectedPart);

        showScreen("NEW");

        SwingUtilities.invokeLater(
                newName::requestFocusInWindow);
    }

    private void registerExercise() {

        if (registering) return;

        registering = true;

        try {

            String name = newName.getText().trim();
            String part = newExercisePart;

            if (name.isBlank())
                throw new IllegalArgumentException("운동 이름을 입력하세요.");

            if (part == null)
                throw new IllegalArgumentException("운동 부위를 선택하세요.");

            controller.insertExercise(name, part);

            reloadExercises();

            Exercise created = exercises.stream()
                    .filter(e -> e.getExerciseName()
                            .equalsIgnoreCase(name)
                            && e.getBodyPart().equals(part))
                    .findFirst()
                    .orElseThrow(() -> new SQLException(
                            "등록한 운동을 불러오지 못했습니다."));

            selectedPart = part;
            lastSelectedPart = part;
            newlyRegisteredId = created.getExerciseId();
            selectedExerciseIds.add(created.getExerciseId());
            search.setText("");
            filterExercises();
            showScreen("EXERCISES");
            exerciseList.clearSelection();
            if (model.size() > 1) exerciseList.ensureIndexIsVisible(0);
            confirmExercises.requestFocusInWindow();

        } catch (IllegalArgumentException e) {

            newError.setText(e.getMessage());

        } catch (SQLException e) {

            showError(e.getMessage());

        } finally {

            registering = false;
        }
    }

    private void showScreen(String name) {

        if ("WORKOUT".equals(name)) initialPicker = false;
        layout.show(screens, name);

        screens.revalidate();
        screens.repaint();
    }

    // 운동 추가

    private void addExercises(List<Exercise> selected) throws SQLException {
        ArrayList<ExerciseCard> additions = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        // 먼저 모든 카드의 조회와 생성을 완료한 뒤 화면에 반영합니다.
        for (Exercise exercise : selected) {
            long id = exercise.getExerciseId();
            if (!seen.add(id) || findCard(id) != null) continue;
            WorkoutRecord record = controller.findDailyRecord(exercise, date);
            if (record == null) record = new WorkoutRecord(0, 0, id, date);
            additions.add(new ExerciseCard(exercise, record));
        }
        if (additions.isEmpty()) return;
        for (ExerciseCard card : additions) {
            exerciseCards.add(card);
            if (card.record.getRecordId() != 0 && records.stream().noneMatch(r ->
                    r.getRecordId() == card.record.getRecordId())) records.add(card.record);
        }
        selectedExerciseIds.clear();
        updatePickerSelection();
        rebuildCards();
        saveExerciseOrder();
        refreshSummary();
        showScreen("WORKOUT");
        SwingUtilities.invokeLater(() -> focusInput(additions.get(0)));
    }

    private ExerciseCard findCard(long exerciseId) {

        for (ExerciseCard card : exerciseCards)
            if (card.exercise.getExerciseId() == exerciseId)
                return card;

        return null;
    }

    private Exercise findExercise(long id) {

        for (Exercise exercise : exercises)
            if (exercise.getExerciseId() == id)
                return exercise;

        return null;
    }

    public void focusRecord(long id) {

        if (id == 0) return;

        for (ExerciseCard card : exerciseCards) {

            if (card.record.getRecordId() == id) {

                focusCard(card);
                return;
            }
        }
    }

    private void focusCard(ExerciseCard card) {

        card.setExpanded(true);
        activateExercise(card);
        updateSetHighlights();
        SwingUtilities.invokeLater(() -> {
            if (!card.isShowing()) return;
            Rectangle bounds = card.getBounds();
            bounds.height = Math.min(bounds.height, 100);
            cards.scrollRectToVisible(bounds);
        });
    }

    // 종목 선택 직후 첫 미완료 세트의 입력칸으로 이동합니다.
    private void focusInput(ExerciseCard card) {
        focusCard(card);
        SwingUtilities.invokeLater(() -> {
            for (SetLine line : card.lines) {
                if (line.saved || !line.weight.isShowing()) continue;
                Rectangle bounds = SwingUtilities.convertRectangle(
                        line.panel.getParent(), line.panel.getBounds(), cards);
                cards.scrollRectToVisible(bounds);
                line.weight.requestFocusInWindow();
                break;
            }
        });
    }

    // 순서는 운동 종목 ID를 사용해 계정·날짜별로 이 컴퓨터에 저장합니다.
    private Map<Long, Integer> readOrder(LocalDate day) {
        Map<Long, Integer> order = new HashMap<>();
        if (orderPreferences == null) return order;
        try {
            for (String value : orderPreferences.get(day.toString(), "").split(",")) {
                if (value.isBlank()) continue;
                try {
                    long id = Long.parseLong(value);
                    order.putIfAbsent(id, order.size());
                } catch (NumberFormatException ignored) { }
            }
        } catch (SecurityException | IllegalStateException ex) {
            orderPreferences = null;
        }
        return order;
    }

    private void restoreExerciseOrder() {
        Map<Long, Integer> order = readOrder(date);
        customOrder = !order.isEmpty();
        // 별도 순서가 없으면 처음 저장한 종목부터 표시합니다.
        exerciseCards.sort(Comparator
                .comparingInt((ExerciseCard c) -> order.getOrDefault(
                        c.exercise.getExerciseId(), Integer.MAX_VALUE))
                .thenComparingLong(c -> c.record.getRecordId()));
    }

    private void saveExerciseOrder() {
        if (!customOrder) return;
        try {
            if (orderPreferences == null) throw new IllegalStateException();
            String key = date.toString();
            if (exerciseCards.isEmpty()) {
                orderPreferences.remove(key);
                customOrder = false;
            } else {
                StringJoiner ids = new StringJoiner(",");
                for (ExerciseCard card : exerciseCards)
                    ids.add(Long.toString(card.exercise.getExerciseId()));
                orderPreferences.put(key, ids.toString());
            }
            orderPreferences.flush();
        } catch (SecurityException | IllegalStateException | IllegalArgumentException | BackingStoreException ex) {
            if (!orderWarningShown) {
                orderWarningShown = true;
                showError("운동 순서를 이 컴퓨터에 저장할 수 없어요. 현재 화면에서는 변경된 순서를 유지합니다.");
            }
        }
    }

    private void moveExercise(ExerciseCard card, int offset) {
        int index = exerciseCards.indexOf(card);
        int next = index + offset;
        if (index < 0 || next < 0 || next >= exerciseCards.size()) return;
        Collections.swap(exerciseCards, index, next);
        customOrder = true;
        rebuildCards();
        saveExerciseOrder();
        // 펼침 상태와 입력값은 같은 카드 객체를 사용하므로 유지됩니다.
        SwingUtilities.invokeLater(() -> {
            if (!card.isShowing()) return;
            Rectangle bounds = card.getBounds();
            bounds.height = Math.min(bounds.height, 60);
            cards.scrollRectToVisible(bounds);
            card.actionButton.requestFocusInWindow();
        });
    }

    private void rebuildCards() {

        cards.removeAll();

        if (exerciseCards.isEmpty()) {

            RoundedPanel empty =
                    new RoundedPanel(CARD, CARD_ARC);

            empty.setLayout(new BorderLayout());
            empty.add(ViewSupport.emptyState("WORKOUT", "운동을 시작해 보세요."));

            cards.add(empty);

        } else {

            for (ExerciseCard card : exerciseCards) {

                cards.add(card);
                cards.add(Box.createVerticalStrut(10));
            }
        }

        cards.revalidate();
        cards.repaint();
        updateBottomActions();
        updateSetHighlights();
    }

    // 운동 종목이 있는 경우에만 완료 버튼 표시
    private void updateBottomActions() {

        boolean hasExercises = !exerciseCards.isEmpty();

        addExerciseButton.setBackground(hasExercises ? CARD : TEXT);
        addExerciseButton.setForeground(hasExercises ? TEXT : BG);
        fullWidth(addExerciseButton, hasExercises ? 44 : 48);

        bottomGap.setVisible(hasExercises);
        finishWorkoutButton.setVisible(hasExercises);
        finishWorkoutButton.setEnabled(hasExercises);

        Container parent = addExerciseButton.getParent();
        if (parent != null) {
            parent.revalidate();
            parent.repaint();
        }
    }

    // 개별 운동 카드

    private class ExerciseCard extends RoundedPanel {

        final Exercise exercise;
        final WorkoutRecord record;
        final boolean bodyweight;

        final ArrayList<SetLine> lines = new ArrayList<>();
        final JPanel setPanel = vertical();
        final JPanel entryHeader = vertical();
        final JButton collapseButton = textButton("");
        final JButton actionButton = textButton("");
        final JLabel collapsedSummary = label("", 12, MUTED);
        boolean expanded = true;

        WorkoutRecord previousRecord;

        ArrayList<SetRecord> previousSets = new ArrayList<>();

        ExerciseCard(
                Exercise exercise, WorkoutRecord record)
                throws SQLException {

            super(EXERCISE_CARD, CARD_ARC);

            this.exercise = exercise;
            this.record = record;

            this.bodyweight =
                    isBodyweight(exercise.getExerciseName());

            setLayout(new BorderLayout(0, 8));
            setBorder(new EmptyBorder(12, 12, 12, 12));

            ArrayList<WorkoutRecord> candidates =
                    new ArrayList<>();

            for (WorkoutRecord item : records) {

                if (item.getExerciseId() == exercise.getExerciseId()
                        && item.getWorkoutDate().isBefore(date)) {

                    candidates.add(item);
                }
            }

            candidates.sort(Comparator
                    .comparing(WorkoutRecord::getWorkoutDate)
                    .thenComparingLong(WorkoutRecord::getRecordId)
                    .reversed());

            for (WorkoutRecord candidate : candidates) {

                ArrayList<SetRecord> sets =
                        controller.getSets(candidate.getRecordId());

                if (!sets.isEmpty()) {

                    previousRecord = candidate;
                    sets.sort(Comparator.comparingInt(SetRecord::getSetNo));
                    previousSets = sets;

                    break;
                }
            }

            JPanel top = vertical();

            JPanel titleRow = new JPanel(new BorderLayout());

            titleRow.setOpaque(false);

            JLabel exerciseTitle = bold(exercise.getExerciseName(), 18, TEXT);
            exerciseTitle.setToolTipText(exercise.getExerciseName());
            titleRow.add(exerciseTitle, BorderLayout.CENTER);

            collapseButton.setPreferredSize(new Dimension(30, 38));
            collapseButton.setMargin(new Insets(0, 0, 0, 0));
            collapseButton.addActionListener(e -> {
                setExpanded(!expanded);
                if (expanded) activateExercise(this);
                updateSetHighlights();
            });

            actionButton.setIcon(new MoreIcon());
            actionButton.setPreferredSize(new Dimension(34, 38));
            actionButton.setToolTipText("운동 메뉴");
            actionButton.getAccessibleContext().setAccessibleName("운동 메뉴: " + exercise.getExerciseName());
            actionButton.addActionListener(e -> showActions());

            JPanel titleActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
            titleActions.setOpaque(false);
            titleActions.add(collapseButton);
            titleActions.add(actionButton);
            titleRow.add(titleActions, BorderLayout.EAST);

            top.add(titleRow);

            JPanel info = new JPanel(new BorderLayout());

            info.setOpaque(false);

            String description = exercise.getBodyPart();

            if (bodyweight) {

                description += " · 맨몸 / 중량";

            } else if (normalize(exercise.getExerciseName())
                    .contains("덤벨")) {

                description += " · 한 손 기준";
            }

            info.add(label(description, 12, MUTED),
                    BorderLayout.WEST);

            if (previousRecord != null) {

                JButton previous = textButton("이전 기록 · "
                        + previousRecord.getWorkoutDate().format(
                        DateTimeFormatter.ofPattern("M/d")) + " ›");

                previous.addActionListener(e ->
                        runAction(this::compare));

                info.add(previous, BorderLayout.EAST);
            }

            top.add(info);
            collapsedSummary.setBorder(new EmptyBorder(5, 0, 0, 0));
            top.add(collapsedSummary);
            entryHeader.add(Box.createVerticalStrut(6));

            // 입력칸과 제목의 열 정렬 유지

            entryHeader.add(row(true,
                    centered("세트", 11, MUTED),
                    centered("이전", PREVIOUS_FONT_SIZE, PREVIOUS_TEXT),
                    centered(bodyweight ? "추가 kg" : "kg",
                            11, MUTED),
                    centered("횟수", 11, MUTED),
                    centered("휴식", 11, MUTED),
                    centered("완료", 11, MUTED),
                    new JLabel("")));
            top.add(entryHeader);
            alignLeft(entryHeader);
            alignLeft(top);

            add(top, BorderLayout.NORTH);

            if (record.getRecordId() != 0) {

                for (SetRecord set :
                        controller.getSets(record.getRecordId())) {

                    lines.add(new SetLine(
                            this, set, false, false));
                }
            }

            ensureDraft();
            rebuildLines();

            add(setPanel, BorderLayout.CENTER);
            setExpanded(true);
        }

        void showActions() {
            JPopupMenu menu = new JPopupMenu();
            int index = exerciseCards.indexOf(this);
            JMenuItem recent = new JMenuItem("최근 운동 기록");
            JMenuItem up = new JMenuItem("위로 이동");
            JMenuItem down = new JMenuItem("아래로 이동");
            JMenuItem delete = new JMenuItem("운동 삭제");
            for (JMenuItem item : List.of(recent, up, down, delete)) {
                item.setFont(AppTheme.body());
                item.setPreferredSize(new Dimension(152, 34));
            }
            up.setEnabled(index > 0);
            down.setEnabled(index >= 0 && index < exerciseCards.size() - 1);
            up.addActionListener(e -> moveExercise(this, -1));
            down.addActionListener(e -> moveExercise(this, 1));
            delete.setForeground(RED);
            delete.addActionListener(e -> runAction(this::deleteExercise));
            recent.addActionListener(e -> runAction(this::showRecentRecords));
            menu.add(recent);
            menu.addSeparator();
            menu.add(up);
            menu.add(down);
            menu.addSeparator();
            menu.add(delete);
            menu.show(actionButton, actionButton.getWidth() - menu.getPreferredSize().width,
                    actionButton.getHeight());
        }

        // 현재 운동 화면을 벗어나지 않고 최근 3회 완료 기록을 조회합니다.
        void showRecentRecords() throws SQLException {
            JPanel content = vertical();
            content.setOpaque(true);
            content.setBackground(BG);
            content.setBorder(new EmptyBorder(14, 14, 14, 14));
            content.add(bold("최근 운동 기록", 16, TEXT));
            content.add(label(exercise.getExerciseName(), 12, MUTED));
            content.add(Box.createVerticalStrut(12));
            JPanel history = vertical();
            int count = 0;
            List<WorkoutRecord> candidates = records.stream()
                    .filter(r -> r.getExerciseId() == exercise.getExerciseId() && r.getWorkoutDate().isBefore(date))
                    .sorted(Comparator.comparing(WorkoutRecord::getWorkoutDate).reversed()).toList();
            for (WorkoutRecord candidate : candidates) {
                List<SetRecord> sets = controller.getSets(candidate.getRecordId());
                if (sets.isEmpty()) continue;
                RoundedPanel card = new RoundedPanel(EXERCISE_CARD, CARD_ARC);
                card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
                card.setBorder(new EmptyBorder(10, 10, 10, 10));
                card.setAlignmentX(Component.LEFT_ALIGNMENT);
                card.add(bold(candidate.getWorkoutDate().toString(), 13, TEXT));
                JPanel table = new JPanel(new GridLayout(0, 4, 6, 6));
                table.setOpaque(false); table.setAlignmentX(Component.LEFT_ALIGNMENT);
                for (String h : new String[]{"세트", bodyweight ? "추가 kg" : "kg", "횟수", "휴식"})
                    table.add(centered(h, 11, MUTED));
                int n = 0;
                for (SetRecord set : sets) {
                    table.add(centered(String.valueOf(++n), 12, MUTED));
                    table.add(centered(formatWeight(set.getWeightKg(), bodyweight), 13, TEXT));
                    table.add(centered(String.valueOf(set.getReps()), 13, TEXT));
                    table.add(centered(set.getRestSeconds() == null ? "—" : formatRest(set.getRestSeconds()), 12, MUTED));
                }
                card.add(Box.createVerticalStrut(8)); card.add(table); history.add(card);
                history.add(Box.createVerticalStrut(8));
                if (++count == 3) break;
            }
            if (count == 0) history.add(label("이전 운동 기록이 없어요.", 13, MUTED));
            JScrollPane pane = scroll(history);
            pane.setPreferredSize(new Dimension(276, Math.min(330, Math.max(44, history.getPreferredSize().height))));
            content.add(pane);
            JPopupMenu popup = new JPopupMenu();
            JButton close = button("닫기", true); fullWidth(close, 38);
            close.addActionListener(e -> popup.setVisible(false)); content.add(close);
            popup.add(content); popup.show(actionButton, actionButton.getWidth() - popup.getPreferredSize().width, actionButton.getHeight());
        }

        void setExpanded(boolean value) {
            expanded = value;
            entryHeader.setVisible(value);
            setPanel.setVisible(value);
            collapsedSummary.setVisible(!value);
            collapseButton.setIcon(new CollapseIcon(value));
            String action = value ? "운동 접기" : "운동 펼치기";
            collapseButton.setToolTipText(action);
            collapseButton.getAccessibleContext().setAccessibleName(
                    exercise.getExerciseName() + " " + action);
            updateCollapsedSummary();
            revalidate();
            repaint();
            cards.revalidate();
            cards.repaint();
        }

        void updateCollapsedSummary() {
            long count = lines.stream().filter(line -> line.saved).count();
            boolean dirty = lines.stream().anyMatch(line -> line.dirty);
            BigDecimal max = lines.stream().filter(line -> line.saved)
                    .map(line -> line.savedWeight).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
            long totalReps = lines.stream().filter(line -> line.saved)
                    .mapToLong(line -> line.savedReps).sum();
            String summary = count == 0 ? "운동 전" : count + "세트 완료 · "
                    + (max.signum() == 0 ? totalReps + "회" : "최고 " + max.stripTrailingZeros().toPlainString() + "kg");
            if (dirty) summary += " · 미저장";
            collapsedSummary.setText(summary);
            collapsedSummary.setToolTipText(summary);
        }

        boolean canAutoCollapse() {
            return expanded && lines.stream().anyMatch(line -> line.saved)
                    && lines.stream().noneMatch(line -> line.dirty);
        }

        boolean hasDraft() {
            return lines.stream().anyMatch(line -> !line.saved);
        }

        boolean isCurrent(SetLine target) {
            if (highlightedExercise() != this) return false;
            for (SetLine line : lines) if (!line.saved) return line == target;
            return false;
        }

        SetRecord previousSet(int number) {

            for (SetRecord set : previousSets)
                if (set.getSetNo() == number)
                    return set;

            return null;
        }

        // 다음 세트 자동 준비

        void ensureDraft() {

            for (SetLine line : lines)
                if (!line.saved) return;

            int number = lines.stream()
                    .mapToInt(line -> line.setNo)
                    .max().orElse(0) + 1;

            if (number > 9999) return;

            BigDecimal weight = BigDecimal.ZERO;

            int reps = 1;
            Integer restSeconds = null;

            boolean filled = false;

            // 이전 운동의 동일한 화면상 세트 번호를 우선 준비합니다.
            // 이전 기록보다 세트가 많아지면 오늘의 직전 세트 값을 사용합니다.
            SetRecord previous = lines.size() < previousSets.size()
                    ? previousSets.get(lines.size()) : null;
            if (previous != null) {
                weight = previous.getWeightKg();
                reps = previous.getReps();
                restSeconds = previous.getRestSeconds();
                filled = true;
            } else if (!lines.isEmpty()) {
                SetLine last = lines.get(lines.size() - 1);
                weight = last.savedWeight;
                reps = last.savedReps;
                restSeconds = last.savedRest;
                filled = true;
            }

            Integer preferred = defaultRest(exercise.getExerciseId());
            if (preferred != null) restSeconds = preferred;

            SetRecord draft = new SetRecord(
                    0, record.getRecordId(), number,
                    weight, reps, restSeconds);

            lines.add(new SetLine(
                    this, draft,
                    !bodyweight && !filled, !filled));
        }

        void rebuildLines() {

            setPanel.removeAll();

            for (SetLine line : lines) {

                line.updateAppearance();
                setPanel.add(line.panel);

                setPanel.add(Box.createVerticalStrut(7));
            }

            // 삭제한 자동 세트는 다시 생성하지 않고, 필요할 때만 추가합니다.
            if (!hasDraft()) {
                JButton addSet = textButton("+ 세트 추가");
                fullWidth(addSet, 30);
                addSet.addActionListener(e -> {
                    activateExercise(this);
                    ensureDraft();
                    rebuildLines();
                    updateSetHighlights();
                });
                setPanel.add(addSet);
            }
            setPanel.revalidate();
            setPanel.repaint();

            cards.revalidate();
            cards.repaint();
        }

        void compare() throws SQLException {

            if (previousRecord == null) return;

            List<SetRecord> current = record.getRecordId() == 0
                    ? List.of()
                    : controller.getSets(record.getRecordId());

            ComparisonDialog dialog = new ComparisonDialog(
                    frameOwner,
                    exercise.getExerciseName(),
                    previousRecord,
                    controller.getSets(previousRecord.getRecordId()),
                    record,
                    current);

            dialog.setVisible(true);
        }

        void deleteExercise() throws SQLException {

            boolean persisted = record.getRecordId() != 0;

            boolean changed = lines.stream().anyMatch(l -> l.dirty);

            if (persisted || changed) {

                if (!AppDialogs.confirm(
                        WorkoutDayDialog.this,
                        "운동 삭제",
                        persisted
                                ? "이 운동의 기록을 삭제할까요?"
                                : "입력 중인 운동을 제거할까요?",
                        "취소", "삭제", true)) return;
            }

            if (persisted) {

                long id = record.getRecordId();

                controller.deleteRecord(id);
                markWorkoutFinished(false);

                records.removeIf(r -> r.getRecordId() == id);
            }

            exerciseCards.remove(this);

            rebuildCards();

            saveExerciseOrder();
            refreshSummary();
        }
    }

    // 세트 입력 및 저장

    private class SetLine {

        final ExerciseCard owner;
        int setNo;

        long setId;

        boolean saved;
        boolean dirty;

        BigDecimal savedWeight;
        int savedReps;
        Integer savedRest;

        String initialWeight;
        String initialReps;
        String initialRest;

        final JTextField weight;
        final JTextField reps;
        final JTextField rest;

        final JLabel setNumber;
        final JButton previousHint;
        boolean current;

        final JButton complete;
        final JButton delete;
        final JPanel panel;

        SetLine(ExerciseCard owner, SetRecord set,
                boolean blankWeight, boolean blankReps) {

            this.owner = owner;

            setNo = set.getSetNo();
            setId = set.getSetRecordId();

            saved = setId != 0;

            savedWeight = set.getWeightKg();
            savedReps = set.getReps();
            savedRest = set.getRestSeconds();

            weight = numberField(blankWeight ? "" :
                    formatWeight(savedWeight, owner.bodyweight));

            reps = numberField(blankReps ? "" :
                    String.valueOf(savedReps));

            rest = numberField(
                    formatRest(set.getRestSeconds()));

            rest.setFont(AppTheme.regular(13));

            weight.putClientProperty(
                    "JTextField.placeholderText",
                    owner.bodyweight ? "맨몸" : "kg");

            reps.putClientProperty(
                    "JTextField.placeholderText", "횟수");

            rest.putClientProperty(
                    "JTextField.placeholderText", "—");

            weight.getAccessibleContext()
                    .setAccessibleName(displayNumber() + "세트 중량");

            reps.getAccessibleContext()
                    .setAccessibleName(displayNumber() + "세트 횟수");

            rest.getAccessibleContext()
                    .setAccessibleName(displayNumber() + "세트 휴식시간");

            installNumberPicker(weight, true);
            installNumberPicker(reps, false);
            rest.setToolTipText("클릭하여 휴식시간 선택 · 빈칸도 저장 가능 · 직접 입력 (2:00 또는 120초)");
            rest.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            rest.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) showRestPicker();
                }
            });
            rest.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "restPicker");
            rest.getActionMap().put("restPicker", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { showRestPicker(); }
            });

            setNumber = centered(
                    String.valueOf(setNo), 13, TEXT);

            complete = button("○", false);

            complete.setFont(AppTheme.bold(14));
            complete.setMargin(new Insets(0, 0, 0, 0));
            complete.setContentAreaFilled(false);
            complete.setOpaque(false);
            complete.setBorder(new EmptyBorder(0, 0, 0, 0));
            complete.setFocusPainted(false);
            complete.addFocusListener(new FocusAdapter() {
                @Override public void focusGained(FocusEvent e) { complete.repaint(); }
                @Override public void focusLost(FocusEvent e) { complete.repaint(); }
            });
            complete.addActionListener(e -> {
                activateExercise(owner);
                runAction(() -> save(readInput(), true));
            });

            delete = textButton("×");

            delete.setFont(AppTheme.regular(22));
            delete.setMargin(new Insets(0, 0, 0, 0));
            delete.setOpaque(false);
            delete.setContentAreaFilled(false);
            delete.setFocusPainted(false);

            delete.setToolTipText("세트 삭제");

            delete.getAccessibleContext()
                    .setAccessibleName(setNo + "세트 삭제");

            delete.addActionListener(e ->
                    runAction(this::delete));

            panel = new JPanel() {
                @Override protected void paintComponent(Graphics graphics) {
                    Graphics2D g = (Graphics2D) graphics.create();
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setColor(current ? CURRENT_ROW : SET_ROW);
                    g.fillRoundRect(0, 0, getWidth(), getHeight(), 18, 18);
                    g.dispose();
                    super.paintComponent(graphics);
                }
            };
            panel.setOpaque(false);
            panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
            panel.setAlignmentX(Component.LEFT_ALIGNMENT);
            previousHint = textButton("—");
            previousHint.setFont(AppTheme.regular(PREVIOUS_FONT_SIZE));
            previousHint.setMargin(new Insets(0, 0, 0, 0));
            previousHint.setOpaque(false);
            previousHint.setContentAreaFilled(false);
            previousHint.setBorderPainted(false);
            previousHint.setFocusPainted(false);
            previousHint.addActionListener(e -> copyPrevious());
            panel.add(row(false, setNumber, previousHint,
                    weight, reps, rest, complete, delete));

            remember();

            watch(weight, this::changed);
            watch(reps, this::changed);
            watch(rest, this::changed);

            weight.addActionListener(e ->
                    reps.requestFocusInWindow());

            // 횟수 입력 후 Enter로 바로 저장

            reps.addActionListener(e ->
                    runAction(() -> save(readInput(), true)));

            rest.addActionListener(e ->
                    runAction(() -> save(readInput(), true)));

            for (JTextField field : new JTextField[]{weight, reps, rest}) {
                Insets insets = field.getInsets();
                field.setBorder(new EmptyBorder(insets) {
                    @Override public void paintBorder(Component c, Graphics graphics, int x, int y, int width, int height) {
                        // Keep the row visible even while typing; a tiny underline marks keyboard focus.
                        if (!c.isFocusOwner()) return;
                        Graphics2D g = (Graphics2D) graphics.create();
                        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g.setColor(new Color(145, 214, 172, 115));
                        g.setStroke(new BasicStroke(1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                        int half = Math.min(12, Math.max(0, (width - 6) / 2));
                        g.drawLine(x + width / 2 - half, y + height - 4, x + width / 2 + half, y + height - 4);
                        g.dispose();
                    }
                });
                // Set-row fields must not inherit the rounded field background.
                field.putClientProperty("JComponent.roundRect", false);
                field.setOpaque(false);
                field.addFocusListener(new FocusAdapter() {
                    @Override public void focusGained(FocusEvent e) { activateExercise(owner); updateAppearance(); }
                    @Override public void focusLost(FocusEvent e) { updateAppearance(); }
                });
            }
            updateAppearance();
        }

        // 입력값 변경은 기존 세트 저장 흐름을 그대로 사용합니다.
        void installNumberPicker(JTextField field, boolean isWeight) {
            field.setToolTipText("클릭하여 빠른 조절 · 직접 입력 가능 (아래 방향키)");
            field.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) showNumberPicker(field, isWeight);
                }
            });
            field.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "numberPicker");
            field.getActionMap().put("numberPicker", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { showNumberPicker(field, isWeight); }
            });
        }

        JPanel pickerContent() {
            JPanel content = vertical();
            content.setOpaque(true);
            content.setBackground(BG);
            content.setBorder(new EmptyBorder(12, 12, 12, 12));
            return content;
        }

        void showPicker(JPopupMenu popup, JPanel content, JTextField anchor) {
            popup.add(content);
            popup.show(anchor, Math.min(0, anchor.getWidth() - popup.getPreferredSize().width), anchor.getHeight() + 3);
        }

        BigDecimal quickNumber(String text, boolean isWeight) {
            String value = text.trim();
            if (isWeight && owner.bodyweight && (value.equals("맨몸") || value.equalsIgnoreCase("BW"))) value = "0";
            BigDecimal number = new BigDecimal(value);
            BigDecimal minimum = isWeight ? BigDecimal.ZERO : BigDecimal.ONE;
            BigDecimal maximum = new BigDecimal(isWeight ? "99999.99" : "99999");
            if (number.compareTo(minimum) < 0 || number.compareTo(maximum) > 0
                    || number.stripTrailingZeros().scale() > (isWeight ? 2 : 0)) throw new IllegalArgumentException();
            return number;
        }

        void showNumberPicker(JTextField field, boolean isWeight) {
            JPopupMenu popup = new JPopupMenu();
            JPanel content = pickerContent();
            content.add(bold("세트 수정", 18, TEXT));
            content.add(Box.createVerticalStrut(4));
            content.add(label(owner.exercise.getExerciseName() + " · " + displayNumber() + "세트", 12, MUTED));
            JLabel error = label(" ", 11, MUTED);
            long exerciseId = owner.exercise.getExerciseId();
            String[] step = {weightStepFor(exerciseId)};
            JTextField weightValue = numberField(weight.getText());
            JTextField repsValue = numberField(reps.getText());
            if (owner.bodyweight && weightValue.getText().equals("맨몸")) weightValue.setText("0");
            content.add(Box.createVerticalStrut(10));
            content.add(label(owner.bodyweight ? "추가 중량 (kg)" : "중량 (kg)", 13, MUTED));
            content.add(Box.createVerticalStrut(6));
            content.add(numberControl(weightValue, true, step, error));
            content.add(Box.createVerticalStrut(6));
            JPanel steps = new JPanel(new GridLayout(1, 3, 5, 0));
            steps.setOpaque(false); steps.setAlignmentX(Component.LEFT_ALIGNMENT);
            Map<String, JButton> choices = new LinkedHashMap<>();
            for (String unit : new String[]{"1", "2.5", "5"}) {
                JButton choice = button(unit + " kg", unit.equals(step[0]));
                choice.setFont(AppTheme.regular(13));
                choice.setPreferredSize(new Dimension(75, 36)); choices.put(unit, choice);
                choice.addActionListener(e -> {
                    step[0] = unit;
                    choices.forEach((key, btn) -> { btn.setBackground(key.equals(unit) ? TEXT : CARD); btn.setForeground(key.equals(unit) ? BG : TEXT); });
                });
                steps.add(choice);
            }
            content.add(steps);
            content.add(Box.createVerticalStrut(10));
            content.add(label("횟수", 13, MUTED));
            content.add(Box.createVerticalStrut(6));
            content.add(numberControl(repsValue, false, step, error));
            content.add(Box.createVerticalStrut(8));
            JTextField restValue = numberField(rest.getText());
            fullWidth(restValue, 36);
            restValue.putClientProperty("JTextField.placeholderText", "예: 2:15 또는 135");
            JCheckBox rememberRest = new JCheckBox("이 운동의 기본 휴식으로 저장");
            rememberRest.setOpaque(false); rememberRest.setFont(AppTheme.regular(12));
            JPanel restDetails = vertical(); restDetails.setOpaque(false);
            JButton restToggle = textButton(""); fullWidth(restToggle, 36);
            Runnable updateRestTitle = () -> {
                String value = restValue.getText().trim();
                restToggle.setText("휴식시간   " + (value.isEmpty() ? "미기록" : value)
                        + (restDetails.isVisible() ? "   ▴" : "   ▾"));
            };
            JPanel presets = new JPanel(new GridLayout(2, 3, 5, 5));
            presets.setOpaque(false); presets.setAlignmentX(Component.LEFT_ALIGNMENT);
            for (int seconds : new int[]{0,60,90,120,150,180}) {
                JButton choice = button(formatRest(seconds), false);
                choice.setPreferredSize(new Dimension(66, 34));
                choice.addActionListener(e -> { restValue.setText(formatRest(seconds)); if (seconds == 0) rememberRest.setSelected(false); });
                presets.add(choice);
            }
            restDetails.add(presets); restDetails.add(Box.createVerticalStrut(5));
            JButton clearRest = textButton("휴식 미기록"); fullWidth(clearRest, 30);
            clearRest.addActionListener(e -> { restValue.setText(""); rememberRest.setSelected(false); });
            restDetails.add(clearRest); restDetails.add(restValue); restDetails.add(rememberRest);
            restDetails.setVisible(false);
            restToggle.addActionListener(e -> {
                restDetails.setVisible(!restDetails.isVisible()); updateRestTitle.run();
                popup.pack();
                if (popup.isShowing()) {
                    Rectangle usable = new Rectangle(field.getGraphicsConfiguration().getBounds());
                    Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(field.getGraphicsConfiguration());
                    usable.x += insets.left; usable.y += insets.top;
                    usable.width -= insets.left + insets.right; usable.height -= insets.top + insets.bottom;
                    Point p = popup.getLocationOnScreen();
                    popup.setLocation(Math.max(usable.x, Math.min(p.x, usable.x + usable.width - popup.getWidth())),
                            Math.max(usable.y, Math.min(p.y, usable.y + usable.height - popup.getHeight())));
                }
            });
            watch(restValue, updateRestTitle); updateRestTitle.run();
            content.add(restToggle); content.add(restDetails); content.add(error);
            JButton apply = button("적용", true); fullWidth(apply, 44);
            java.util.function.Consumer<Boolean> finish = completeNow -> {
                if (!popup.isVisible()) return;
                try {
                    String w = weightValue.getText().trim(), r = repsValue.getText().trim();
                    String newWeight = w.isEmpty() ? "" : formatWeight(quickNumber(w, true), owner.bodyweight);
                    String newReps = r.isEmpty() ? "" : quickNumber(r, false).stripTrailingZeros().toPlainString();
                    if ((completeNow || saved) && ((!owner.bodyweight && w.isEmpty()) || r.isEmpty()))
                        throw new IllegalArgumentException();
                    Integer seconds = parseRest(restValue.getText());
                    if (rememberRest.isSelected() && (seconds == null || seconds == 0)) {
                        error.setText("기본 휴식은 0초보다 길게 설정해 주세요."); return;
                    }
                    rememberWeightStep(exerciseId, step[0]);
                    activateExercise(owner);
                    if (saved) {
                        Input input = new Input(w.isEmpty() ? BigDecimal.ZERO : quickNumber(w, true),
                                quickNumber(r, false).intValueExact(), seconds);
                        // Keep the completed row intact until the validated edit is persisted.
                        if (dirty || input.weight().compareTo(savedWeight) != 0 || input.reps() != savedReps
                                || !Objects.equals(input.rest(), savedRest)) {
                            String oldWeight = weight.getText(), oldReps = reps.getText(), oldRest = rest.getText();
                            weight.setText(newWeight); reps.setText(newReps); rest.setText(formatRest(seconds));
                            try { save(input, false); }
                            catch (SQLException ex) { weight.setText(oldWeight); reps.setText(oldReps); rest.setText(oldRest); throw ex; }
                        }
                    } else {
                        weight.setText(newWeight); reps.setText(newReps); rest.setText(formatRest(seconds));
                        if (completeNow) save(readInput(), true);
                    }
                    if (rememberRest.isSelected()) setDefaultRest(exerciseId, seconds);
                    popup.setVisible(false);
                } catch (IllegalArgumentException e) { error.setText("입력값을 확인해 주세요."); }
                  catch (SQLException e) { error.setText("저장하지 못했어요. 다시 시도해 주세요."); }
            };
            apply.addActionListener(e -> finish.accept(false));
            weightValue.addActionListener(e -> finish.accept(false)); repsValue.addActionListener(e -> finish.accept(false));
            if (!saved) {
                JPanel actions = new JPanel(new GridLayout(1, 2, 8, 0));
                actions.setOpaque(false); actions.setAlignmentX(Component.LEFT_ALIGNMENT);
                JButton completeNow = button("적용 및 완료", true);
                apply.setBackground(CARD); apply.setForeground(TEXT);
                apply.setPreferredSize(new Dimension(100, 44));
                completeNow.setPreferredSize(new Dimension(150, 44));
                completeNow.addActionListener(e -> finish.accept(true));
                actions.add(apply); actions.add(completeNow); content.add(actions);
            } else { apply.setText("수정 내용 저장"); content.add(apply); }
            showPicker(popup, content, field);
        }

        JPanel numberControl(JTextField value, boolean isWeight, String[] step, JLabel error) {
            value.setFont(AppTheme.regular(20));
            value.setBackground(CARD);
            value.putClientProperty("JComponent.roundRect", null);
            value.putClientProperty("FlatLaf.style", "arc: 16; borderWidth: 1; borderColor: #272a2f; focusWidth: 1; innerFocusWidth: 0");
            value.getAccessibleContext().setAccessibleName(isWeight ? "중량 직접 입력" : "횟수 직접 입력");
            JPanel controls = new JPanel(new BorderLayout(8, 0));
            controls.setOpaque(false); controls.setAlignmentX(Component.LEFT_ALIGNMENT);
            JButton minus = button("−", false), plus = button("+", false);
            for (JButton control : new JButton[]{minus, plus}) {
                control.setFont(AppTheme.regular(18));
                control.setMargin(new Insets(0, 0, 0, 0));
                control.setPreferredSize(new Dimension(44, 44));
            }
            value.setPreferredSize(new Dimension(130, 44));
            controls.add(minus, BorderLayout.WEST); controls.add(value, BorderLayout.CENTER); controls.add(plus, BorderLayout.EAST);
            java.util.function.IntConsumer adjust = direction -> {
                try {
                    BigDecimal current = value.getText().trim().isEmpty() ? BigDecimal.ZERO : quickNumber(value.getText(), isWeight);
                    BigDecimal next = current.add(new BigDecimal(isWeight ? step[0] : "1").multiply(BigDecimal.valueOf(direction)))
                            .max(isWeight ? BigDecimal.ZERO : BigDecimal.ONE).min(new BigDecimal(isWeight ? "99999.99" : "99999"));
                    value.setText(next.stripTrailingZeros().toPlainString()); error.setText(" ");
                } catch (IllegalArgumentException e) { error.setText("입력값을 확인해 주세요."); }
            };
            minus.addActionListener(e -> adjust.accept(-1)); plus.addActionListener(e -> adjust.accept(1));
            return controls;
        }

        // 0초/미기록은 개별 세트만 변경하며 기본 휴식시간은 유지합니다.
        void showRestPicker() {
            JPopupMenu popup = new JPopupMenu();
            JPanel content = pickerContent();
            long id = owner.exercise.getExerciseId();
            Integer preferred = defaultRest(id);
            content.add(bold("휴식시간", 15, TEXT));
            content.add(label(preferred == null ? "기본 휴식 미설정" : "기본 휴식 · " + formatRest(preferred), 12, MUTED));
            content.add(Box.createVerticalStrut(8));
            JTextField value = numberField(rest.getText());
            value.putClientProperty("JTextField.placeholderText", "예: 2:15 또는 135"); fullWidth(value, 38);
            JCheckBox remember = new JCheckBox("이 운동의 기본 휴식으로 저장");
            remember.setOpaque(false); remember.setFont(AppTheme.regular(12));
            JLabel error = label(" ", 11, MUTED);
            java.util.function.Consumer<String> apply = raw -> {
                try {
                    Integer seconds = parseRest(raw);
                    if (remember.isSelected() && (seconds == null || seconds == 0)) {
                        error.setText("기본 휴식은 0초보다 길게 설정해 주세요."); return;
                    }
                    String old = rest.getText();
                    rest.setText(formatRest(seconds));
                    if (saved) {
                        try { save(readInput(), false); }
                        catch (SQLException | IllegalArgumentException ex) { rest.setText(old); throw ex; }
                    }
                    if (remember.isSelected()) setDefaultRest(id, seconds);
                    popup.setVisible(false);
                } catch (IllegalArgumentException e) { error.setText("휴식시간을 확인해 주세요."); }
                  catch (SQLException e) { error.setText("저장하지 못했어요. 다시 시도해 주세요."); }
            };
            JPanel presets = new JPanel(new GridLayout(2, 3, 5, 5)); presets.setOpaque(false);
            presets.setAlignmentX(Component.LEFT_ALIGNMENT);
            Integer selected = null; try { selected = parseRest(rest.getText()); } catch (IllegalArgumentException ignored) { }
            for (int seconds : new int[]{0,60,90,120,150,180}) {
                String time = formatRest(seconds); JButton choice = button(time, Objects.equals(selected, seconds));
                choice.setPreferredSize(new Dimension(66,36)); choice.addActionListener(e -> { if (seconds == 0) remember.setSelected(false); apply.accept(time); }); presets.add(choice);
            }
            content.add(remember); content.add(Box.createVerticalStrut(5)); content.add(presets);
            content.add(Box.createVerticalStrut(6));
            JButton clear = button("휴식 미기록", rest.getText().trim().isEmpty()); fullWidth(clear,36);
            clear.addActionListener(e -> { remember.setSelected(false); apply.accept(""); }); content.add(clear);
            if (preferred != null) {
                JButton unset = textButton("기본 휴식 설정 해제"); fullWidth(unset,32);
                unset.addActionListener(e -> { setDefaultRest(id,null); popup.setVisible(false); }); content.add(unset);
            }
            content.add(Box.createVerticalStrut(5)); content.add(value); content.add(error);
            JButton direct = button("적용", true); fullWidth(direct,38);
            direct.addActionListener(e -> apply.accept(value.getText())); value.addActionListener(e -> apply.accept(value.getText()));
            content.add(direct); showPicker(popup, content, rest);
        }

        void remember() {

            initialWeight = weight.getText();
            initialReps = reps.getText();
            initialRest = rest.getText();

            dirty = false;
        }

        void changed() {

            dirty = !initialWeight.equals(weight.getText())
                    || !initialReps.equals(reps.getText())
                    || !initialRest.equals(rest.getText());

            updateAppearance();
            owner.updateCollapsedSummary();
        }

        // 완료 세트와 현재 세트의 시각적 구분

        void updateAppearance() {

            boolean completed = saved && !dirty;
            current = owner.isCurrent(this);

            Color textColor = current ? GREEN : completed ? MUTED : TEXT;

            for (JTextField field :
                    new JTextField[]{weight, reps, rest}) {

                boolean quiet = !field.isFocusOwner();
                Color rowColor = current ? CURRENT_ROW : SET_ROW;
                field.setBackground(rowColor);
                field.setOpaque(false);
                field.setForeground(completed && quiet ? MUTED : TEXT);
            }

            weight.setFont(completed
                    ? AppTheme.regular(15) : AppTheme.bold(15));

            reps.setFont(completed
                    ? AppTheme.regular(15) : AppTheme.bold(15));

            rest.setFont(AppTheme.regular(13));

            setNumber.setForeground(textColor);
            setNumber.setFont(current ? AppTheme.bold(13) : AppTheme.regular(13));
            setNumber.setToolTipText(current ? "현재 진행할 세트" : null);

            complete.setContentAreaFilled(false);
            complete.setOpaque(false);
            complete.setBackground(current ? CURRENT_ROW : SET_ROW);
            complete.setForeground(completed ? GREEN : MUTED);
            complete.setText("");
            complete.setIcon(new SetCompletionIcon(completed, current));

            String action = completed
                    ? "저장 완료" : "세트 완료 및 저장";

            complete.setToolTipText(action);

            complete.getAccessibleContext()
                    .setAccessibleName(displayNumber() + "세트 " + action);

            // 자동 생성된 미수행 세트도 삭제할 수 있습니다.
            delete.setEnabled(true);
            int displayNo = displayNumber();
            setNumber.setText(String.valueOf(displayNo));
            weight.getAccessibleContext().setAccessibleName(displayNo + "세트 중량");
            reps.getAccessibleContext().setAccessibleName(displayNo + "세트 횟수");
            rest.getAccessibleContext().setAccessibleName(displayNo + "세트 휴식시간");
            delete.getAccessibleContext().setAccessibleName(displayNo + "세트 삭제");

            // 이전 기록은 참고용으로만 표시합니다.
            updatePreviousHint();
            panel.revalidate();
            panel.repaint();
        }

        private int displayNumber() {
            int index = owner.lines.indexOf(this);
            return index < 0 ? setNo : index + 1;
        }

        private void updatePreviousHint() {
            int index = displayNumber() - 1;
            SetRecord previous = index < owner.previousSets.size() ? owner.previousSets.get(index) : null;
            previousHint.setForeground(PREVIOUS_TEXT);
            previousHint.setEnabled(previous != null && !saved);
            if (previous == null) {
                previousHint.setText("—");
                previousHint.setToolTipText("같은 세트 번호의 이전 기록 없음");
                return;
            }
            String oldWeight = formatWeight(previous.getWeightKg(), owner.bodyweight);
            String old = oldWeight + "×" + previous.getReps();
            previousHint.setText(old);
            String tooltip = "이전: " + oldWeight
                    + (owner.bodyweight && previous.getWeightKg().signum() == 0 ? "" : " kg")
                    + " × " + previous.getReps() + "회";
            previousHint.setToolTipText(tooltip + (saved ? "" : " · 클릭하여 현재 세트에 입력"));
            previousHint.getAccessibleContext().setAccessibleName(displayNumber() + "세트 " + tooltip + (saved ? "" : " 복사"));

        }

        void copyPrevious() {
            int index = displayNumber() - 1;
            if (saved || index < 0 || index >= owner.previousSets.size()) return;
            SetRecord previous = owner.previousSets.get(index);
            activateExercise(owner);
            weight.setText(formatWeight(previous.getWeightKg(), owner.bodyweight));
            reps.setText(String.valueOf(previous.getReps()));
            // 휴식과 완료 상태는 바꾸지 않습니다.
        }

        Input readInput() {

            try {

                String value = weight.getText().trim();

                BigDecimal kg;

                if (owner.bodyweight &&
                        (value.isEmpty() || value.equals("맨몸")
                                || value.equalsIgnoreCase("BW"))) {

                    kg = BigDecimal.ZERO;

                } else {

                    kg = new BigDecimal(value);
                }

                int count = Integer.parseInt(reps.getText().trim());

                if (kg.signum() < 0
                        || kg.compareTo(
                        new BigDecimal("99999.99")) > 0
                        || kg.stripTrailingZeros().scale() > 2
                        || count < 1 || count > 99999) {

                    throw new IllegalArgumentException();
                }

                return new Input(
                        kg, count, parseRest(rest.getText()));

            } catch (IllegalArgumentException e) {

                throw new IllegalArgumentException(
                        owner.exercise.getExerciseName()
                                + " " + displayNumber()
                                + "세트의 입력값을 확인하세요.");
            }
        }

        long resolveId() throws SQLException {

            if (setId != 0) return setId;

            for (SetRecord set :
                    controller.getSets(owner.record.getRecordId())) {

                if (set.getSetNo() == setNo) {

                    setId = set.getSetRecordId();

                    return setId;
                }
            }

            throw new SQLException("저장된 세트를 찾을 수 없습니다.");
        }

        void save(Input input, boolean createNext)
                throws SQLException {

            if (saved && !dirty) return;

            boolean newSet = !saved;

            SetRecord set = new SetRecord(
                    saved ? resolveId() : 0,
                    owner.record.getRecordId(),
                    setNo,
                    input.weight(),
                    input.reps(),
                    input.rest());

            if (owner.record.getRecordId() == 0) {

                long id = controller.insertFirstSet(
                        owner.exercise, date, set);

                owner.record.setRecordId(id);

                records.add(owner.record);

            } else if (saved) {

                controller.updateSet(set);

            } else {

                controller.insertSet(set);
            }

            if (newSet) markWorkoutFinished(false);
            saved = true;

            savedWeight = input.weight();
            savedReps = input.reps();
            savedRest = input.rest();

            weight.setText(
                    formatWeight(savedWeight, owner.bodyweight));

            reps.setText(String.valueOf(savedReps));

            rest.setText(formatRest(input.rest()));

            remember();
            updateAppearance();

            refreshSummary();

            if (newSet && createNext) {

                owner.ensureDraft();
                owner.rebuildLines();
                updateSetHighlights();

                SwingUtilities.invokeLater(() -> {

                    if (!owner.lines.isEmpty()) {

                        SetLine next = owner.lines.get(
                                owner.lines.size() - 1);

                        if (next.panel.getParent() == null) return;

                        Rectangle bounds =
                                SwingUtilities.convertRectangle(
                                        next.panel.getParent(),
                                        next.panel.getBounds(),
                                        cards);

                        if (!cards.getVisibleRect().contains(bounds)) {
                            cards.scrollRectToVisible(bounds);
                        }
                    }
                });
            }
        }

        void delete() throws SQLException {

            if (saved || dirty) {

                if (!AppDialogs.confirm(
                        WorkoutDayDialog.this,
                        "세트 삭제",
                        saved ? "이 세트를 삭제할까요?"
                                : "입력 중인 내용을 지울까요?",
                        "취소", "삭제", true)) return;
            }

            if (saved) {

                long id = owner.record.getRecordId();

                boolean removed =
                        controller.deleteSetAndRemoveEmptyRecord(
                                resolveId());

                if (removed) {

                    records.removeIf(r -> r.getRecordId() == id);

                    owner.record.setRecordId(0);
                }
            }

            if (saved) markWorkoutFinished(false);
            owner.lines.remove(this);

            if (saved) {
                // DB의 저장 세트는 삭제 트랜잭션에서 순서대로 재번호화됩니다.
                for (int i = 0; i < owner.lines.size(); i++) {
                    owner.lines.get(i).setNo = i + 1;
                }
            }
            // 삭제 직후 자동 생성하지 않습니다. 운동 카드와 추가 버튼은 유지합니다.
            owner.rebuildLines();
            if (!owner.hasDraft() && owner.canAutoCollapse()) owner.setExpanded(false);
            refreshSummary();
            updateSetHighlights();
        }
    }

    // 미저장 입력 저장

    private void savePending() throws SQLException {

        Map<SetLine, Input> pending =
                new LinkedHashMap<>();

        for (ExerciseCard card : exerciseCards) {

            for (SetLine line : card.lines) {

                // 자동 입력 후 변경하지 않은 세트는 제외

                if (line.dirty)
                    pending.put(line, line.readInput());
            }
        }

        for (var entry : pending.entrySet())
            entry.getKey().save(entry.getValue(), false);
    }

    public boolean prepareToLeave() {

        boolean changed = exerciseCards.stream()
                .flatMap(card -> card.lines.stream())
                .anyMatch(line -> line.dirty);

        if (!changed) return true;

        Object[] options = {
                "저장 후 나가기", "저장하지 않기", "계속 기록"
        };

        int choice = JOptionPane.showOptionDialog(
                this,
                "저장하지 않은 입력 내용이 있습니다.",
                "운동 기록",
                JOptionPane.DEFAULT_OPTION,
                JOptionPane.QUESTION_MESSAGE,
                null, options, options[2]);

        if (choice == 1) return true;

        if (choice == 0) {

            try {

                savePending();
                return true;

            } catch (SQLException | IllegalArgumentException e) {

                showError(e.getMessage());
                return false;
            }
        }

        return false;
    }

    // 휴식시간 입력 처리

    private static Integer parseRest(String input) {

        String value = input.trim();

        if (value.isEmpty() || value.equals("—"))
            return null;

        if (value.endsWith("초"))
            value = value.substring(0, value.length() - 1).trim();

        long total;

        if (value.contains(":")) {

            String[] pieces = value.split(":", -1);

            if (pieces.length != 2)
                throw new IllegalArgumentException();

            long minutes = Long.parseLong(pieces[0].trim());
            long seconds = Long.parseLong(pieces[1].trim());

            if (minutes < 0 || minutes > 16666
                    || seconds < 0 || seconds >= 60) {

                throw new IllegalArgumentException();
            }

            total = minutes * 60 + seconds;

        } else {

            total = Long.parseLong(value);
        }

        if (total < 0 || total > 999999)
            throw new IllegalArgumentException();

        return (int) total;
    }

    private static String formatRest(Integer value) {

        return value == null ? "" :
                String.format("%d:%02d", value / 60, value % 60);
    }

    // 운동 요약

    private void refreshSummary() {

        Set<Long> completed = new HashSet<>();

        long sets = 0;

        BigDecimal volume = BigDecimal.ZERO;

        for (ExerciseCard card : exerciseCards) {

            card.updateCollapsedSummary();
            for (SetLine line : card.lines) {
                line.updateAppearance();

                if (!line.saved) continue;

                completed.add(card.exercise.getExerciseId());

                sets++;

                volume = volume.add(
                        line.savedWeight.multiply(
                                BigDecimal.valueOf(line.savedReps)));
            }
        }

        setMetric(exerciseCount,
                String.valueOf(completed.size()));

        setMetric(setCount, String.valueOf(sets));

        setMetric(volumeCount,
                new DecimalFormat("#,##0.##").format(volume));
    }

    private static void setMetric(JLabel label, String value) {

        label.setText(value);

        label.setFont(AppTheme.bold(
                value.length() > 6 ? 16 : 23));
    }

    // 공통 UI

    private static JPanel header(
            String title, String subtitle, Runnable backAction) {

        JPanel panel = new JPanel(new BorderLayout(8, 0));

        panel.setOpaque(false);
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JButton back = textButton("←");

        back.setFont(AppTheme.regular(24));
        back.setForeground(TEXT);
        back.setPreferredSize(new Dimension(44, 44));

        back.addActionListener(e -> backAction.run());

        panel.add(back, BorderLayout.WEST);

        panel.add(bold(title, PAGE_TITLE, TEXT),
                BorderLayout.CENTER);

        if (!subtitle.isEmpty())
            panel.add(label(subtitle, 12, MUTED),
                    BorderLayout.EAST);

        return panel;
    }

    // 세트 번호와 입력창 및 제목 정렬

    private static JPanel row(
            boolean header, JComponent... items) {

        int height = header ? 24 : 44;
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(false);
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.setPreferredSize(new Dimension(300, height));
        panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
        // 세트 / 이전 / 중량 / 횟수 / 휴식 / 완료 / 삭제
        int[] widths = {22, 54, 55, 40, 48, 34, 22};
        double[] weights = {0, 0.15, 1.0, 0.65, 0.75, 0, 0};
        for (int i = 0; i < items.length; i++) {
            GridBagConstraints c = new GridBagConstraints();
            c.gridx = i;
            c.gridy = 0;
            c.weightx = weights[i];
            c.fill = GridBagConstraints.BOTH;
            c.insets = new Insets(header ? 0 : 3, i == 0 ? 2 : 3, header ? 0 : 3, i == items.length - 1 ? 2 : 0);
            int itemHeight = header ? height : height - 6;
            items[i].setPreferredSize(new Dimension(widths[i], itemHeight));
            items[i].setMinimumSize(new Dimension(widths[i], itemHeight));
            panel.add(items[i], c);
        }

        return panel;
    }

    private static void alignLeft(JPanel panel) {

        for (Component component : panel.getComponents()) {

            if (component instanceof JComponent jc)
                jc.setAlignmentX(Component.LEFT_ALIGNMENT);
        }
    }

    private static JPanel metric(String title, JLabel value) {

        JPanel panel = vertical();

        panel.add(label(title, 12, MUTED));

        panel.add(Box.createVerticalStrut(6));

        panel.add(value);

        return panel;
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

    private static JLabel centered(
            String text, int size, Color color) {

        JLabel label = label(text, size, color);

        label.setHorizontalAlignment(SwingConstants.CENTER);

        return label;
    }

    private static JButton button(String text, boolean primary) {

        JButton button = new JButton(text);

        button.setFont(AppTheme.bold(14));

        button.setBackground(primary ? TEXT : CARD);

        button.setForeground(primary ? BG : TEXT);

        button.setBorderPainted(false);

        button.setCursor(Cursor.getPredefinedCursor(
                Cursor.HAND_CURSOR));

        button.putClientProperty("JButton.buttonType", "roundRect");

        return button;
    }

    private static JButton textButton(String text) {

        JButton button = new JButton(text);

        button.setFont(AppTheme.regular(12));
        button.setForeground(MUTED);

        button.setContentAreaFilled(false);
        button.setBorderPainted(false);

        button.setMargin(new Insets(3, 4, 3, 4));

        button.setCursor(Cursor.getPredefinedCursor(
                Cursor.HAND_CURSOR));

        return button;
    }

    private static void fullWidth(JComponent item, int height) {

        item.setPreferredSize(new Dimension(300, height));

        item.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, height));

        item.setAlignmentX(Component.LEFT_ALIGNMENT);
    }

    private static void styleField(JTextField field) {

        field.setBackground(FIELD);
        field.setForeground(TEXT);
        field.setCaretColor(TEXT);

        field.setFont(AppTheme.body());

        field.putClientProperty("JComponent.roundRect", true);
    }

    private static JTextField numberField(String text) {

        JTextField field = new JTextField(text);

        styleField(field);

        field.setFont(AppTheme.bold(15));

        field.setHorizontalAlignment(SwingConstants.CENTER);

        field.setMargin(new Insets(2, 3, 2, 3));

        field.addFocusListener(new FocusAdapter() {

            @Override
            public void focusGained(FocusEvent e) {

                SwingUtilities.invokeLater(() -> {

                    if (field.isFocusOwner())
                        field.selectAll();
                });
            }
        });

        return field;
    }

    private static void watch(JTextField field, Runnable action) {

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

    private static JScrollPane scroll(JComponent component) {

        JScrollPane pane = new JScrollPane(component);

        pane.setBorder(null);

        pane.getViewport().setBackground(BG);

        pane.setHorizontalScrollBarPolicy(
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

        pane.getVerticalScrollBar().setUnitIncrement(20);

        return pane;
    }

    private static final class SetCompletionIcon implements Icon {
        private final boolean done, active;
        SetCompletionIcon(boolean done, boolean active) { this.done = done; this.active = active; }
        @Override public int getIconWidth() { return 16; }
        @Override public int getIconHeight() { return 16; }
        @Override public void paintIcon(Component c, Graphics graphics, int x, int y) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.translate(x, y);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (done) {
                g.setColor(GREEN); g.fillOval(1, 1, 14, 14);
                g.setColor(new Color(44, 75, 58));
                g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine(5, 8, 7, 10); g.drawLine(7, 10, 11, 6);
            } else {
                g.setColor(active ? PENDING_DOT : new Color(153, 158, 163));
                g.fillOval(1, 1, 14, 14);
            }
            if (c.isFocusOwner()) {
                g.setColor(new Color(145, 214, 172, 130));
                g.setStroke(new BasicStroke(1f));
                g.drawOval(-2, -2, 19, 19);
            }
            g.dispose();
        }
    }

    private static class CollapseIcon implements Icon {
        private final boolean expanded;
        CollapseIcon(boolean expanded) { this.expanded = expanded; }
        public int getIconWidth() { return 16; }
        public int getIconHeight() { return 16; }
        public void paintIcon(Component c, Graphics graphics, int x, int y) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(MUTED);
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND,
                    BasicStroke.JOIN_ROUND));
            int outer = expanded ? 10 : 6;
            int center = expanded ? 6 : 10;
            g.drawPolyline(new int[]{x + 4, x + 8, x + 12},
                    new int[]{y + outer, y + center, y + outer}, 3);
            g.dispose();
        }
    }

    private static class MoreIcon implements Icon {
        public int getIconWidth() { return 18; }
        public int getIconHeight() { return 18; }
        public void paintIcon(Component c, Graphics graphics, int x, int y) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(c.getForeground());
            for (int i = 0; i < 3; i++) g.fillOval(x + 3 + i * 5, y + 8, 3, 3);
            g.dispose();
        }
    }

    private static class RoundedPanel extends JPanel {

        final Color color;
        final int arc;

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

            g.fillRoundRect(0, 0,
                    getWidth(), getHeight(), arc, arc);

            g.dispose();

            super.paintComponent(graphics);
        }

        @Override
        public Dimension getMaximumSize() {

            return new Dimension(Integer.MAX_VALUE,
                    getPreferredSize().height);
        }
    }

    private static class ScrollableCards
            extends JPanel implements Scrollable {

        ScrollableCards() {

            setBackground(BG);

            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));

            setBorder(new EmptyBorder(0, 0, 0, 3));
        }

        public Dimension getPreferredScrollableViewportSize() {

            return new Dimension(400, 500);
        }

        public int getScrollableUnitIncrement(
                Rectangle r, int orientation, int direction) {

            return 20;
        }

        public int getScrollableBlockIncrement(
                Rectangle r, int orientation, int direction) {

            return Math.max(20, r.height - 40);
        }

        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    @FunctionalInterface
    private interface SqlAction {
        void run() throws SQLException;
    }

    private void runAction(SqlAction action) {

        try {

            action.run();

        } catch (SQLException | IllegalArgumentException e) {

            showError(e.getMessage());
        }
    }

    private void showError(String message) {

        JOptionPane.showMessageDialog(
                this, message,
                "운동 기록 확인",
                JOptionPane.WARNING_MESSAGE);
    }
}