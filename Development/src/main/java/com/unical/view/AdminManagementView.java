package com.unical.view;

import com.unical.model.DayOfWeek;
import com.unical.model.SchedulingConfiguration;
import com.unical.model.SchedulingConfigurationEditorState;
import com.unical.model.SessionType;
import com.unical.util.SchedulingConfigurationTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Shared, responsive Admin shell and real-data screens for Admin screens 07–12. */
public final class AdminManagementView {
    public static final String ACADEMIC = "Academic Management";
    public static final String TEACHING = "Teaching Assignments";
    public static final String TIMETABLE = "Timetable Management";
    public static final String RESOURCES = "Resources Management";
    public static final String SCHEDULING_CONFIGURATION = "Scheduling Configuration";
    private static final List<DayOfWeek> STUDY_DAYS = List.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY,
            DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY);
    private static final DateTimeFormatter DISPLAY_TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final BorderPane root = new BorderPane();
    private AdminSidebar sidebar;
    private final BorderPane page = new BorderPane();
    private final VBox pageBody = new VBox(22);
    private BiConsumer<String, TableRowData> action = (key, row) -> { };
    private TableRowData selectedResource;
    private Label resourceDetailsLabel;
    private Label sessionDetailLabel;
    private Label profileInitial;
    private String adminNameValue;
    private BiConsumer<List<DayOfWeek>, List<LocalTime>> saveConfigurationAction = (days, times) -> { };
    private final EnumSet<DayOfWeek> selectedStudyDays = EnumSet.noneOf(DayOfWeek.class);
    private final List<LocalTime> configuredStartTimes = new ArrayList<>();
    private final List<ToggleButton> studyDayButtons = new ArrayList<>();
    private final List<Button> removeTimeButtons = new ArrayList<>();
    private Button addTimeButton;
    private Button saveConfigurationButton;
    private TextField startTimeInput;
    private FlowPane startTimesPane;
    private Label configurationMessage;
    private Label configurationStatus;
    private Label workingDaysMetricValue;
    private Label workingDaysMetricDetail;
    private boolean configurationExists;

    public AdminManagementView(Consumer<String> navigation, Runnable logout) {
        root.getStyleClass().add("admin-dashboard");
        root.getStylesheets().add(WelcomeView.stylesheet());
        root.getStylesheets().add(AdminManagementView.class.getResource("/com/unical/admin-dashboard.css").toExternalForm());
        root.getStylesheets().add(AdminManagementView.class.getResource("/com/unical/admin-management.css").toExternalForm());
        sidebar = new AdminSidebar(root.widthProperty(), ACADEMIC, navigation, logout);
        root.setLeft(sidebar);
        pageBody.setPadding(new Insets(28, 30, 28, 34)); pageBody.setFillWidth(true);
        ScrollPane scroll = new ScrollPane(pageBody); scroll.setFitToWidth(true); scroll.setPannable(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER); scroll.getStyleClass().add("dashboard-scroll");
        page.setCenter(scroll); root.setCenter(page);
    }

    public Parent root() { return root; }
    public void setAdminName(String name) {
        adminNameValue = name;
        sidebar.setAdmin(name);
        String trimmed = name == null ? "" : name.trim();
        if (profileInitial != null) profileInitial.setText(trimmed.isEmpty() ? "A" : trimmed.substring(0, 1).toUpperCase(Locale.ROOT));
    }
    public void onAction(BiConsumer<String, TableRowData> handler) { action = handler; }
    public void onSaveConfiguration(BiConsumer<List<DayOfWeek>, List<LocalTime>> handler) {
        saveConfigurationAction = handler;
    }
    public void showUnavailable(String destination) {
        new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.INFORMATION,
                destination + " is not available in the current Admin scope.").showAndWait();
    }

    public void showLoading(String screen) {
        setActiveNav(screen); pageBody.getChildren().setAll(title(screen, subtitle(screen)),
                new Label("Loading records…"));
    }

    public void showError(String screen, String message) {
        setActiveNav(screen);
        Label error = new Label(message); error.getStyleClass().add("dashboard-error"); error.setWrapText(true);
        pageBody.getChildren().setAll(title(screen, subtitle(screen)), error);
    }

    public void display(ScreenData data) {
        setActiveNav(data.screen()); pageBody.getChildren().clear();
        pageBody.getChildren().add(buildHeader(data));
        pageBody.getChildren().add(metricRow(data.metrics()));
        switch (data.screen()) {
            case ACADEMIC -> pageBody.getChildren().add(buildTabbedTable(data.title(), data.tables(),
                    data.searchPrompt(), data.filters(), "academic"));
            case TEACHING -> pageBody.getChildren().add(buildTablePanel(data.title(), data.tables().get("Assignments"),
                    data.searchPrompt(), data.filters(), "teaching"));
            case TIMETABLE -> pageBody.getChildren().add(buildTimetable(data));
            case RESOURCES -> {
                Node table = buildTabbedTable(data.title(), data.tables(), data.searchPrompt(), data.filters(), "resources");
                HBox split = new HBox(18, table, resourceDetails(data));
                HBox.setHgrow(table, Priority.ALWAYS); split.setAlignment(Pos.TOP_LEFT); pageBody.getChildren().add(split);
            }
            default -> pageBody.getChildren().add(new Label("Unknown screen"));
        }
        if (RESOURCES.equals(data.screen())) {
            TableData resources = data.tables().get("All Resources");
            setResourceDetails(resources == null || resources.rows().isEmpty() ? null : resources.rows().get(0));
        }
    }

    public void displaySchedulingConfiguration(SchedulingConfiguration configuration, String activeSemesterName) {
        setActiveNav(SCHEDULING_CONFIGURATION);
        SchedulingConfigurationEditorState state = SchedulingConfigurationEditorState.from(configuration);
        configurationExists = state.configured();
        selectedStudyDays.clear(); selectedStudyDays.addAll(state.studyDays());
        configuredStartTimes.clear(); configuredStartTimes.addAll(state.startTimes());
        studyDayButtons.clear(); removeTimeButtons.clear();
        configurationMessage = null;
        pageBody.getChildren().setAll(schedulingConfigurationHeader(activeSemesterName),
                metricRow(List.of(
                        new Metric("Working days", state.configured() ? Integer.toString(state.studyDays().size()) : "—",
                                state.configured() ? "Saved study days" : "No active configuration", "\uE787"),
                        new Metric("Session duration", "120 min", "Fixed session length", "\uE787"),
                        new Metric("Session types", Integer.toString(SessionType.values().length), "Lecture · Practical", "\uE8D5"),
                        new Metric("Active semester", activeSemesterName == null ? "Unavailable" : activeSemesterName,
                                "Context only", "\uE8C7"))),
                schedulingConfigurationPanels(), schedulingConfigurationFooter());
    }

    private Node schedulingConfigurationHeader(String activeSemesterName) {
        Label titleLabel = new Label(SCHEDULING_CONFIGURATION); titleLabel.getStyleClass().add("dashboard-title");
        Label subtitleLabel = new Label("Set the rules used when timetables are validated and published.");
        subtitleLabel.getStyleClass().add("dashboard-subtitle"); subtitleLabel.setWrapText(true);
        VBox heading = new VBox(3, titleLabel, subtitleLabel); HBox.setHgrow(heading, Priority.ALWAYS);

        Label semester = new Label("Active Semester: " + (activeSemesterName == null ? "Unavailable" : activeSemesterName));
        semester.getStyleClass().add("sc-semester-context");
        Label symbol = new Label("◇"); symbol.getStyleClass().add("sc-header-symbol");
        StackPane symbolCircle = new StackPane(symbol); symbolCircle.getStyleClass().add("sc-header-symbol-circle");
        String trimmedName = adminNameValue == null ? "" : adminNameValue.trim();
        profileInitial = new Label(trimmedName.isEmpty() ? "A" : trimmedName.substring(0, 1).toUpperCase(Locale.ROOT));
        profileInitial.getStyleClass().add("dashboard-avatar-letter");
        StackPane avatar = new StackPane(profileInitial); avatar.getStyleClass().add("dashboard-avatar");
        HBox tools = new HBox(10, semester, symbolCircle, avatar); tools.setAlignment(Pos.CENTER_RIGHT);
        HBox row = new HBox(18, heading, tools); row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private Node schedulingConfigurationPanels() {
        VBox daysPanel = new VBox(18); daysPanel.getStyleClass().addAll("dashboard-panel", "am-panel", "sc-editor-panel");
        HBox daysHeading = new HBox(9); daysHeading.setAlignment(Pos.CENTER_LEFT);
        Label daysTitle = new Label("Working days"); daysTitle.getStyleClass().add("dashboard-section-title");
        Label daysCount = new Label(selectedStudyDays.size() + " selected"); daysCount.getStyleClass().add("sc-secondary-copy");
        configurationStatus = new Label(configurationExists ? "Active configuration" : "Not Configured");
        configurationStatus.getStyleClass().addAll("sc-status", configurationExists ? "sc-status-active" : "sc-status-empty");
        Region daysSpacer = new Region(); HBox.setHgrow(daysSpacer, Priority.ALWAYS);
        daysHeading.getChildren().setAll(daysTitle, daysCount, daysSpacer, configurationStatus);
        Label description = new Label("Sessions may be scheduled on these days."); description.getStyleClass().add("sc-body-copy");
        FlowPane dayChoices = new FlowPane(8, 8); dayChoices.getStyleClass().add("sc-day-choices");
        for (DayOfWeek day : STUDY_DAYS) {
            ToggleButton choice = new ToggleButton(shortDay(day));
            choice.setAccessibleText(day.databaseValue()); choice.setSelected(selectedStudyDays.contains(day));
            choice.getStyleClass().add("sc-day-toggle");
            choice.setOnAction(event -> {
                if (choice.isSelected()) selectedStudyDays.add(day); else selectedStudyDays.remove(day);
                daysCount.setText(selectedStudyDays.size() + " selected");
                updateWorkingDaysMetric(); markConfigurationChanged();
            });
            studyDayButtons.add(choice); dayChoices.getChildren().add(choice);
        }
        HBox fridayRow = new HBox(11, new Label("Friday"), new Label("Non-working day"));
        fridayRow.getStyleClass().add("sc-friday-row"); fridayRow.setAlignment(Pos.CENTER_LEFT);
        Label daysHint = new Label("Working days are Saturday through Thursday. Friday is excluded.");
        daysHint.getStyleClass().add("sc-body-copy"); daysHint.setWrapText(true);

        Label timesTitle = new Label("Configured start times"); timesTitle.getStyleClass().add("dashboard-section-title");
        Label timesHint = new Label("Add each time at which a recurring Session may start.");
        timesHint.getStyleClass().add("sc-body-copy"); timesHint.setWrapText(true);
        startTimesPane = new FlowPane(8, 8); startTimesPane.getStyleClass().add("sc-time-list");
        renderStartTimes();
        startTimeInput = new TextField(); startTimeInput.setPromptText("HH:mm[:ss[.fraction]]");
        startTimeInput.getStyleClass().add("am-search"); startTimeInput.setAccessibleText("Start time in 24-hour format");
        startTimeInput.setOnAction(event -> addStartTime());
        addTimeButton = new Button("Add time"); addTimeButton.getStyleClass().add("am-secondary");
        addTimeButton.setOnAction(event -> addStartTime());
        HBox timeEntry = new HBox(9, startTimeInput, addTimeButton); timeEntry.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(startTimeInput, Priority.ALWAYS);
        daysPanel.getChildren().setAll(daysHeading, description, dayChoices, fridayRow, daysHint,
                timesTitle, timesHint, startTimesPane, timeEntry);

        VBox rulesPanel = new VBox(18); rulesPanel.getStyleClass().addAll("dashboard-panel", "am-panel", "sc-rules-panel");
        HBox rulesTitle = new HBox(8, new Label("Session rules"), new Label("Current configuration"));
        rulesTitle.getChildren().get(0).getStyleClass().add("dashboard-section-title");
        rulesTitle.getChildren().get(1).getStyleClass().add("sc-secondary-copy");
        VBox durationRule = new VBox(8, new Label("Standard session duration"));
        durationRule.getChildren().get(0).getStyleClass().add("sc-rule-label");
        Label duration = new Label("120 minutes"); duration.getStyleClass().add("sc-duration-value");
        Label fixed = new Label("Fixed"); fixed.getStyleClass().add("sc-fixed-pill");
        HBox durationBox = new HBox(12, duration, fixed); durationBox.setAlignment(Pos.CENTER_LEFT);
        durationBox.getStyleClass().add("sc-duration-box"); durationRule.getChildren().add(durationBox);
        Label typeTitle = new Label("Supported session types"); typeTitle.getStyleClass().add("sc-rule-label");
        FlowPane types = new FlowPane(8, 8); types.getChildren().addAll(sessionTypeChip("Lecture"), sessionTypeChip("Practical"));
        Label ruleNote = new Label("Session length follows the project scheduling rule.");
        ruleNote.getStyleClass().add("sc-secondary-copy"); ruleNote.setWrapText(true);
        rulesPanel.getChildren().setAll(rulesTitle, durationRule, typeTitle, types, ruleNote);

        HBox panels = new HBox(14, daysPanel, rulesPanel); panels.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(daysPanel, Priority.ALWAYS); HBox.setHgrow(rulesPanel, Priority.ALWAYS);
        daysPanel.setMinWidth(390); rulesPanel.setMinWidth(285); rulesPanel.setPrefWidth(370);
        return panels;
    }

    private Node schedulingConfigurationFooter() {
        Label title = new Label("Applied during timetable validation"); title.getStyleClass().add("dashboard-section-title");
        Label note = new Label("These schedule rules align with the official weekly timetable and its validation summary.");
        note.getStyleClass().add("sc-body-copy"); note.setWrapText(true);
        VBox copy = new VBox(4, title, note); HBox.setHgrow(copy, Priority.ALWAYS);
        configurationMessage = new Label(); configurationMessage.setWrapText(true);
        configurationMessage.getStyleClass().add("sc-save-message"); configurationMessage.setVisible(false);
        configurationMessage.setManaged(false);
        saveConfigurationButton = new Button("Save configuration");
        saveConfigurationButton.getStyleClass().add("am-primary");
        saveConfigurationButton.setOnAction(event -> requestConfigurationSave());
        VBox controls = new VBox(7, configurationMessage, saveConfigurationButton); controls.setAlignment(Pos.CENTER_RIGHT);
        HBox footer = new HBox(20, copy, controls); footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().addAll("dashboard-panel", "sc-footer");
        return footer;
    }

    private Node sessionTypeChip(String text) {
        Label chip = new Label(text); chip.getStyleClass().add("sc-info-chip"); return chip;
    }

    private void renderStartTimes() {
        if (startTimesPane == null) return;
        startTimesPane.getChildren().clear(); removeTimeButtons.clear();
        configuredStartTimes.sort(LocalTime::compareTo);
        for (LocalTime time : configuredStartTimes) {
            Label value = new Label(displayTime(time)); value.getStyleClass().add("sc-time-value");
            Button remove = new Button("×"); remove.getStyleClass().add("sc-time-remove");
            remove.setAccessibleText("Remove start time " + displayTime(time));
            remove.setOnAction(event -> {
                configuredStartTimes.remove(time); renderStartTimes(); markConfigurationChanged();
            });
            removeTimeButtons.add(remove);
            HBox chip = new HBox(7, value, remove); chip.setAlignment(Pos.CENTER);
            chip.getStyleClass().add("sc-time-chip"); startTimesPane.getChildren().add(chip);
        }
        if (configuredStartTimes.isEmpty()) {
            Label empty = new Label("No start times configured."); empty.getStyleClass().add("sc-secondary-copy");
            startTimesPane.getChildren().add(empty);
        }
    }

    private void addStartTime() {
        try {
            LocalTime normalized = SchedulingConfigurationTime.parse(startTimeInput.getText());
            if (configuredStartTimes.contains(normalized)) {
                setConfigurationMessage("That start time is already configured.", true); return;
            }
            configuredStartTimes.add(normalized); startTimeInput.clear(); renderStartTimes(); markConfigurationChanged();
        } catch (IllegalArgumentException e) {
            setConfigurationMessage(e.getMessage(), true);
        }
    }

    private void requestConfigurationSave() {
        if (selectedStudyDays.isEmpty()) {
            setConfigurationMessage("Select at least one study day before saving.", true); return;
        }
        if (configuredStartTimes.isEmpty()) {
            setConfigurationMessage("Add at least one start time before saving.", true); return;
        }
        setConfigurationMessage("", false);
        saveConfigurationAction.accept(STUDY_DAYS.stream().filter(selectedStudyDays::contains).toList(),
                List.copyOf(configuredStartTimes));
    }

    private void markConfigurationChanged() {
        if (configurationStatus != null) {
            configurationStatus.setText(configurationExists ? "Unsaved changes" : "Not Configured");
            configurationStatus.getStyleClass().removeAll("sc-status-active", "sc-status-empty");
            configurationStatus.getStyleClass().add("sc-status-empty");
        }
        if (configurationMessage != null) setConfigurationMessage("", false);
        if (workingDaysMetricDetail != null) workingDaysMetricDetail.setText("Selected in editor");
        updateWorkingDaysMetric();
    }

    private void updateWorkingDaysMetric() {
        if (workingDaysMetricValue != null) workingDaysMetricValue.setText(Integer.toString(selectedStudyDays.size()));
    }

    private void setConfigurationMessage(String message, boolean error) {
        if (configurationMessage == null) return;
        configurationMessage.setText(message == null ? "" : message);
        configurationMessage.setVisible(!configurationMessage.getText().isBlank());
        configurationMessage.setManaged(configurationMessage.isVisible());
        configurationMessage.getStyleClass().removeAll("sc-save-error", "sc-save-success");
        if (configurationMessage.isVisible()) configurationMessage.getStyleClass().add(error ? "sc-save-error" : "sc-save-success");
    }

    public void setConfigurationSaving(boolean saving) {
        if (saveConfigurationButton != null) saveConfigurationButton.setDisable(saving);
        if (addTimeButton != null) addTimeButton.setDisable(saving);
        if (startTimeInput != null) startTimeInput.setDisable(saving);
        studyDayButtons.forEach(button -> button.setDisable(saving));
        removeTimeButtons.forEach(button -> button.setDisable(saving));
    }

    public void showConfigurationSaved() {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, "The scheduling configuration was saved and activated.");
        alert.setHeaderText("Configuration saved"); alert.showAndWait();
    }

    public void showConfigurationSaveFailure(String message) {
        setConfigurationMessage(message == null || message.isBlank()
                ? "Could not confirm the configuration save. Review the persisted values below." : message, true);
    }

    private static String shortDay(DayOfWeek day) {
        return switch (day) {
            case SATURDAY -> "Sat"; case SUNDAY -> "Sun"; case MONDAY -> "Mon";
            case TUESDAY -> "Tue"; case WEDNESDAY -> "Wed"; case THURSDAY -> "Thu";
        };
    }

    private static String displayTime(LocalTime time) {
        return time.getSecond() == 0 && time.getNano() == 0 ? DISPLAY_TIME.format(time) : time.toString();
    }

    private void setActiveNav(String screen) { sidebar.setSelected(screen); }

    private Node buildHeader(ScreenData data) {
        Label notification = new Label("\uE7F4"); notification.getStyleClass().add("am-notification");
        String trimmedName = adminNameValue == null ? "" : adminNameValue.trim();
        profileInitial = new Label(trimmedName.isEmpty() ? "A" : trimmedName.substring(0, 1).toUpperCase(Locale.ROOT));
        profileInitial.getStyleClass().add("dashboard-avatar-letter");
        StackPane avatar = new StackPane(profileInitial); avatar.getStyleClass().add("dashboard-avatar");
        HBox top = new HBox(notification, new Label("│"), avatar); top.setAlignment(Pos.CENTER_RIGHT); top.setSpacing(12);
        Label title = new Label(data.title()); title.getStyleClass().add("dashboard-title");
        Label subtitle = new Label(data.subtitle()); subtitle.getStyleClass().add("dashboard-subtitle"); subtitle.setWrapText(true);
        VBox heading = new VBox(3, title, subtitle); HBox.setHgrow(heading, Priority.ALWAYS);
        HBox actions = new HBox(10); actions.setAlignment(Pos.CENTER_RIGHT);
        if (data.headerChoices() != null && !data.headerChoices().isEmpty()) {
            ComboBox<String> picker = new ComboBox<>(FXCollections.observableArrayList(data.headerChoices()));
            picker.setValue(data.headerSelection()); picker.getStyleClass().add("am-filter");
            if (data.screen().equals(TEACHING) || data.screen().equals(RESOURCES)) {
                picker.setDisable(true);
                picker.setTooltip(new Tooltip(data.screen().equals(TEACHING)
                        ? "Use the assignment table's Semester filter." : "Resources are not semester-scoped in the current schema."));
            }
            picker.setOnAction(e -> action.accept("semester:" + picker.getValue(), null)); actions.getChildren().add(picker);
        }
        if (TIMETABLE.equals(data.screen())) addTimetableVersionSelector(data, actions);
        if (data.headerAction() != null && !TEACHING.equals(data.screen())) {
            Button primary = primary(data.headerAction(), data.headerAction());
            primary.setOnAction(e -> action.accept(data.screen().equals(ACADEMIC) ? "add-academic:choose" :
                    data.headerAction().equals("Add Resource") ? "add-resource" : data.headerAction(), null));
            actions.getChildren().add(primary);
        }
        VBox header = new VBox(13, top, new HBox(18, heading, actions));
        ((HBox) header.getChildren().get(1)).setAlignment(Pos.CENTER_LEFT); return header;
    }

    private void addTimetableVersionSelector(ScreenData data, HBox actions) {
        TableData versions = data.tables().get("Timetable Versions");
        List<TableRowData> rows = versions == null ? List.of() : versions.rows();
        Map<String, TableRowData> choices = new LinkedHashMap<>();
        for (TableRowData row : rows) {
            if (!row.values().isEmpty()) choices.put(row.values().get(0), row);
        }
        ComboBox<String> picker = new ComboBox<>(FXCollections.observableArrayList(choices.keySet()));
        picker.getStyleClass().add("am-filter");
        picker.setAccessibleText("Timetable version selector");
        picker.setTooltip(new Tooltip("Select a timetable version for the selected Semester."));
        picker.setPromptText(rows.isEmpty() ? "No timetable versions" : "Select version");
        picker.setPrefWidth(270);
        rows.stream().filter(row -> row.id() != null && row.id().equals(data.timetableId()))
                .map(row -> row.values().get(0)).findFirst().ifPresent(picker::setValue);
        picker.setDisable(choices.isEmpty());
        picker.setOnAction(e -> {
            TableRowData selected = choices.get(picker.getValue());
            if (selected != null) action.accept("select-timetable", selected);
        });
        Label label = new Label("Timetable version");
        label.getStyleClass().add("am-detail-copy");
        actions.getChildren().addAll(label, picker);
    }

    private Node metricRow(List<Metric> metrics) {
        HBox row = new HBox(14);
        for (Metric item : metrics) {
            VBox card = new VBox(7); card.getStyleClass().addAll("dashboard-panel", "am-metric");
            Label icon = new Label(item.icon()); icon.getStyleClass().add("am-metric-icon");
            Label name = new Label(item.name()); name.getStyleClass().add("am-metric-name");
            Label value = new Label(item.value()); value.getStyleClass().add("am-metric-value");
            if ("Active semester".equals(item.name())) value.getStyleClass().add("sc-context-value");
            Label detail = new Label(item.detail()); detail.getStyleClass().add("metric-caption"); detail.setWrapText(true);
            if ("Working days".equals(item.name())) {
                workingDaysMetricValue = value;
                workingDaysMetricDetail = detail;
            }
            HBox rowContent = new HBox(12, icon, new VBox(4, name, value, detail)); rowContent.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(rowContent.getChildren().get(1), Priority.ALWAYS);
            card.getChildren().add(rowContent); HBox.setHgrow(card, Priority.ALWAYS); row.getChildren().add(card);
        }
        return row;
    }

    private Node buildTabbedTable(String title, Map<String, TableData> tables, String searchPrompt,
                                  List<FilterSpec> filters, String key) {
        TabPane tabs = new TabPane(); tabs.getStyleClass().add("am-tabs");
        tables.forEach((name, table) -> {
            Tab tab = new Tab(name); tab.setClosable(false);
            tab.setContent(buildTablePanel(title, table, searchPrompt, filters, key + ":" + name));
            tabs.getTabs().add(tab);
        });
        return tabs;
    }

    private Node buildTablePanel(String title, TableData tableData, String searchPrompt,
                                 List<FilterSpec> filters, String key) {
        VBox panel = new VBox(14); panel.getStyleClass().addAll("dashboard-panel", "am-panel");
        HBox heading = new HBox(12); heading.setAlignment(Pos.CENTER_LEFT);
        Label label = new Label(title); label.getStyleClass().add("dashboard-section-title");
        Label count = new Label(tableData == null ? "0 records" : tableData.rows().size() + " records");
        count.getStyleClass().add("users-total"); HBox.setHgrow(label, Priority.ALWAYS); heading.getChildren().addAll(label, count);
        HBox tools = new HBox(10); tools.setAlignment(Pos.CENTER_LEFT);
        TextField search = new TextField(); search.setPromptText(searchPrompt); search.getStyleClass().add("am-search"); HBox.setHgrow(search, Priority.ALWAYS); tools.getChildren().add(search);
        List<ComboBox<String>> selectors = new ArrayList<>();
        for (FilterSpec filter : filters) {
            ComboBox<String> box = new ComboBox<>(FXCollections.observableArrayList(filter.values()));
            box.setPromptText(filter.prompt()); box.setValue(filter.values().isEmpty() ? null : filter.values().get(0));
            box.getStyleClass().add("am-filter"); selectors.add(box); tools.getChildren().add(box);
        }
        TableView<TableRowData> table = new TableView<>(); table.getStyleClass().add("am-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        if (tableData != null) {
            int index = 0;
            for (String columnName : tableData.columns()) {
                final int columnIndex = index++;
                TableColumn<TableRowData, String> column = new TableColumn<>(columnName);
                column.setCellValueFactory(cell -> new javafx.beans.property.ReadOnlyStringWrapper(
                        cell.getValue().values().size() > columnIndex ? cell.getValue().values().get(columnIndex) : ""));
                if ("Status".equalsIgnoreCase(columnName) || "Availability".equalsIgnoreCase(columnName)) {
                    column.setCellFactory(col -> new javafx.scene.control.TableCell<>() {
                        private final Label badge = new Label();
                        @Override protected void updateItem(String value, boolean empty) {
                            super.updateItem(value, empty);
                            if (empty || value == null || value.isBlank()) { setGraphic(null); return; }
                            badge.setText(value); badge.getStyleClass().setAll("am-status-pill", statusStyle(value)); setGraphic(badge);
                        }
                    });
                }
                table.getColumns().add(column);
            }
            TableColumn<TableRowData, Void> actions = new TableColumn<>("Actions");
            actions.setCellFactory(col -> new javafx.scene.control.TableCell<>() {
                private final Button view = new Button("View");
                private final Button second = new Button();
                private final HBox buttons = new HBox(4, view, second);
                { view.getStyleClass().add("am-row-action"); second.getStyleClass().add("am-row-action"); }
                @Override protected void updateItem(Void item, boolean empty) {
                    super.updateItem(item, empty);
                    if (empty || getIndex() < 0 || getIndex() >= getTableView().getItems().size()) { setGraphic(null); return; }
                    TableRowData row = getTableView().getItems().get(getIndex());
                    view.setOnAction(e -> action.accept("view:" + key, row));
                    boolean review = key.startsWith("teaching") && "Pending".equalsIgnoreCase(row.status());
                    boolean academic = key.startsWith("academic");
                    boolean studentGroups = key.endsWith("Student Groups");
                    second.setText(review ? "Review" : key.startsWith("resources") ? "Edit" : studentGroups ? "Assign" : "Edit");
                    second.setVisible(review || key.startsWith("resources") || academic); second.setManaged(second.isVisible());
                    second.setDisable(academic && !studentGroups);
                    if (academic && !studentGroups) second.setTooltip(new Tooltip("AcademicAdministrationService does not expose Admin edit or archive operations."));
                    second.setOnAction(e -> action.accept(review ? "review:" + key : studentGroups ? "assign-student" : "edit-resource", row));
                    setGraphic(buttons);
                }
            }); table.getColumns().add(actions);
        }
        table.setPlaceholder(new Label("No records match your filters."));
        FilteredList<TableRowData> filtered = new FilteredList<>(FXCollections.observableArrayList(
                tableData == null ? List.of() : tableData.rows()), row -> true);
        table.setItems(FXCollections.observableArrayList());
        table.getSelectionModel().selectedItemProperty().addListener((obs, old, selected) -> {
            if (selected != null && key.startsWith("resources")) action.accept("select-resource", selected);
        });
        HBox pagination = new HBox(9); pagination.setAlignment(Pos.CENTER_RIGHT); pagination.getStyleClass().add("am-pagination");
        Label pageLabel = new Label(); pageLabel.getStyleClass().add("pagination-caption");
        Button previous = new Button("‹"); previous.getStyleClass().add("page-button"); previous.setAccessibleText("Previous page");
        Button next = new Button("›"); next.getStyleClass().add("page-button"); next.setAccessibleText("Next page");
        pagination.getChildren().addAll(pageLabel, previous, next);
        int pageSize = 5; int[] currentPage = {0};
        Runnable applyFilter = () -> filtered.setPredicate(row -> {
            String query = search.getText() == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
            boolean matchesText = query.isEmpty() || row.values().stream().anyMatch(value -> value.toLowerCase(Locale.ROOT).contains(query));
            if (!matchesText) return false;
            for (int i = 0; i < selectors.size(); i++) {
                String selected = selectors.get(i).getValue(); FilterSpec spec = filters.get(i);
                if (selected != null && !selected.equals(spec.values().get(0)) && !selected.equals(row.filterValues().getOrDefault(spec.key(), ""))) return false;
            }
            return true;
        });
        Runnable refreshPage = () -> {
            applyFilter.run(); int pageCount = Math.max(1, (filtered.size() + pageSize - 1) / pageSize);
            currentPage[0] = Math.min(currentPage[0], pageCount - 1);
            int from = currentPage[0] * pageSize, to = Math.min(from + pageSize, filtered.size());
            table.getItems().setAll(filtered.subList(from, to));
            pageLabel.setText(filtered.isEmpty() ? "Showing 0 of 0" : "Showing " + (from + 1) + "–" + to + " of " + filtered.size());
            previous.setDisable(currentPage[0] <= 0); next.setDisable(currentPage[0] >= pageCount - 1);
        };
        previous.setOnAction(e -> { currentPage[0]--; refreshPage.run(); });
        next.setOnAction(e -> { currentPage[0]++; refreshPage.run(); });
        search.textProperty().addListener((obs, old, value) -> { currentPage[0] = 0; refreshPage.run(); });
        selectors.forEach(box -> box.setOnAction(e -> { currentPage[0] = 0; refreshPage.run(); }));
        refreshPage.run();
        panel.getChildren().addAll(heading, tools, table, pagination);
        VBox.setVgrow(table, Priority.ALWAYS); return panel;
    }

    private Node buildTimetable(ScreenData data) {
        VBox outer = new VBox(16); outer.getStyleClass().addAll("dashboard-panel", "am-panel");
        HBox controls = new HBox(9); controls.setAlignment(Pos.CENTER_LEFT);
        Label state = new Label(data.timetableStatus() == null ? "No timetable" : data.timetableStatus()); state.getStyleClass().add("am-state");
        Button create = primary("Create Timetable", "Create Timetable"); create.setOnAction(e -> action.accept("create-timetable", null));
        Button addSession = primary("Add Session", "Add Session");
        addSession.setDisable(data.timetableId() == null || !"Draft".equals(data.timetableStatus()));
        addSession.setTooltip(new Tooltip("Add a weekly Session to the selected Draft timetable."));
        addSession.setOnAction(e -> action.accept("add-session",
                new TableRowData(List.of(), data.timetableId(), data.timetableStatus(), "")));
        Button edit = new Button("Edit"); edit.getStyleClass().add("am-secondary"); edit.setDisable(true);
        edit.setTooltip(new Tooltip("Timetable editing is not exposed by the existing service."));
        Button validate = new Button("Validate"); validate.getStyleClass().add("am-secondary"); validate.setDisable(true);
        validate.setTooltip(new Tooltip("Publication validation runs atomically when Publish is selected."));
        Button publish = primary("Publish", "Publish"); publish.setDisable(data.timetableId() == null || !"Draft".equals(data.timetableStatus()));
        publish.setOnAction(e -> action.accept("publish-timetable", new TableRowData(List.of(), data.timetableId(), data.timetableStatus(), "")));
        controls.getChildren().addAll(state, new Region(), create, addSession, edit, validate, publish);
        HBox.setHgrow(controls.getChildren().get(1), Priority.ALWAYS);
        Label title = new Label("Weekly Timetable"); title.getStyleClass().add("dashboard-section-title");
        GridPane grid = new GridPane(); grid.getStyleClass().add("am-week-grid"); grid.setGridLinesVisible(true);
        grid.add(new Label("Time"), 0, 0);
        for (int c = 0; c < data.days().size(); c++) { Label day = new Label(data.days().get(c)); day.getStyleClass().add("am-week-heading"); grid.add(day, c + 1, 0); }
        for (int c = 0; c <= data.days().size(); c++) { ColumnConstraints cc = new ColumnConstraints(); cc.setPercentWidth(100.0 / (data.days().size() + 1)); cc.setHgrow(Priority.ALWAYS); grid.getColumnConstraints().add(cc); }
        for (int r = 0; r < data.timeSlots().size(); r++) {
            String time = data.timeSlots().get(r); Label timeLabel = new Label(time); timeLabel.getStyleClass().add("am-time-label"); grid.add(timeLabel, 0, r + 1);
            for (int c = 0; c < data.days().size(); c++) {
                String day = data.days().get(c); List<WeekEntry> entries = data.weekEntries().stream()
                        .filter(entry -> entry.day().equalsIgnoreCase(day) && entry.time().equals(time)).toList();
                VBox cell = new VBox(4); cell.setMinHeight(66); cell.setMaxWidth(Double.MAX_VALUE);
                if (entries.isEmpty()) { Label empty = new Label(""); empty.getStyleClass().add("am-week-empty"); cell.getChildren().add(empty); }
                for (WeekEntry entry : entries) {
                    Button session = new Button(entry.label()); session.setWrapText(true); session.setMaxWidth(Double.MAX_VALUE);
                    session.getStyleClass().addAll("am-session-card", "Lecture".equals(entry.type()) ? "am-session-lecture" : "am-session-practical");
                    session.setOnAction(e -> action.accept("select-session", new TableRowData(List.of(), entry.sessionId(), "", entry.details())));
                    cell.getChildren().add(session);
                }
                grid.add(cell, c + 1, r + 1);
            }
        }
        Label detailTitle = new Label("Session Details"); detailTitle.getStyleClass().add("dashboard-section-title");
        sessionDetailLabel = new Label(data.timetableDetails()); sessionDetailLabel.setWrapText(true); sessionDetailLabel.getStyleClass().add("am-detail-copy");
        Label validationTitle = new Label("Validation Summary"); validationTitle.getStyleClass().add("dashboard-section-title");
        Label validation = new Label(data.validationSummary()); validation.setWrapText(true); validation.getStyleClass().add("am-detail-copy");
        HBox lower = new HBox(16, new VBox(10, detailTitle, sessionDetailLabel), new VBox(10, validationTitle, validation));
        lower.getStyleClass().add("am-timetable-lower"); lower.getChildren().forEach(n -> HBox.setHgrow(n, Priority.ALWAYS));
        HBox legend = new HBox(16); legend.setAlignment(Pos.CENTER_LEFT);
        if (data.weekEntries().stream().anyMatch(entry -> "Lecture".equals(entry.type()))) legend.getChildren().add(legendItem("Lecture", "am-session-lecture"));
        if (data.weekEntries().stream().anyMatch(entry -> "Practical".equals(entry.type()))) legend.getChildren().add(legendItem("Practical", "am-session-practical"));
        if (data.weekEntries().stream().anyMatch(entry -> entry.label().contains("No active resource allocation"))) legend.getChildren().add(legendItem("No active resource allocation", "am-session-unallocated"));
        outer.getChildren().addAll(controls, title, grid, legend, lower); return outer;
    }

    private Node legendItem(String text, String swatchStyle) {
        Label swatch = new Label("  "); swatch.getStyleClass().addAll("am-legend-swatch", swatchStyle);
        Label label = new Label(text); label.getStyleClass().add("am-detail-copy");
        return new HBox(6, swatch, label);
    }

    private Node resourceDetails(ScreenData data) {
        VBox detailsPanel = new VBox(12); detailsPanel.getStyleClass().addAll("dashboard-panel", "am-resource-details");
        Label title = new Label("Resource Details"); title.getStyleClass().add("dashboard-section-title");
        resourceDetailsLabel = new Label(data.resourceDetails()); resourceDetailsLabel.setWrapText(true); resourceDetailsLabel.getStyleClass().add("am-detail-copy");
        Button maintenance = new Button("Manage Maintenance"); maintenance.getStyleClass().add("am-secondary");
        maintenance.setOnAction(e -> action.accept("manage-maintenance", selectedResource));
        Button status = new Button("Change Availability"); status.getStyleClass().add("am-secondary");
        status.setOnAction(e -> action.accept("toggle-availability", selectedResource));
        Button deactivate = new Button("Deactivate Resource"); deactivate.getStyleClass().add("am-secondary");
        deactivate.setOnAction(e -> action.accept("deactivate-resource", selectedResource));
        detailsPanel.getChildren().setAll(title, resourceDetailsLabel, maintenance, status, deactivate); detailsPanel.setMinWidth(230); detailsPanel.setPrefWidth(300);
        return detailsPanel;
    }

    public void setResourceDetails(TableRowData row) {
        selectedResource = row;
        if (resourceDetailsLabel != null) resourceDetailsLabel.setText(row == null ? "Select a resource to view its details." : row.detail());
    }
    public void setSessionDetails(String details) { if (sessionDetailLabel != null) sessionDetailLabel.setText(details == null ? "" : details); }

    private Node title(String title, String subtitle) {
        Label t = new Label(title); t.getStyleClass().add("dashboard-title");
        Label s = new Label(subtitle); s.getStyleClass().add("dashboard-subtitle"); s.setWrapText(true);
        return new VBox(4, t, s);
    }
    private String subtitle(String screen) { return switch (screen) {
        case ACADEMIC -> "Manage departments, courses, academic levels, semesters, and student groups.";
        case TEACHING -> "Review instructor teaching assignments and their associated groups.";
        case TIMETABLE -> "Create, validate, and publish official semester timetables.";
        case SCHEDULING_CONFIGURATION -> "Set the rules used when timetables are validated and published.";
        default -> "Manage university rooms, laboratories, equipment, and maintenance periods.";
    }; }
    private Button primary(String text, String actionKey) {
        Button button = new Button(text); button.getStyleClass().add("am-primary"); button.setAccessibleText(actionKey); return button;
    }
    private String statusStyle(String value) {
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "active", "available", "approved" -> "am-status-good";
            case "pending" -> "am-status-pending";
            case "rejected", "inactive", "unavailable" -> "am-status-inactive";
            default -> "am-status-neutral";
        };
    }

    public record Metric(String name, String value, String detail, String icon) {
        public Metric(String name, String value, String detail) { this(name, value, detail, metricIcon(name)); }
        private static String metricIcon(String name) {
            return switch (name) {
                case "Departments", "Academic Levels" -> "\uE8D2";
                case "Courses", "Total Assignments", "Total Sessions" -> "\uE787";
                case "Student Groups", "Classrooms", "Total Resources" -> "\uE80F";
                case "Pending Review" -> "\uE715";
                case "Approved" -> "\uE73E";
                case "Rejected", "Validation Issues" -> "\uE711";
                case "Lecture Sessions" -> "\uE8D5";
                case "Practical Sessions", "Laboratories" -> "\uE8F1";
                case "Lecture Halls" -> "\uE7F4";
                default -> "\uE8F1";
            };
        }
    }
    public record FilterSpec(String key, String prompt, List<String> values) { public FilterSpec { values = List.copyOf(values); } }
    public record TableRowData(List<String> values, Integer id, String status, String detail,
                               Map<String, String> filterValues) {
        public TableRowData {
            values = List.copyOf(values);
            Map<String, String> filters = new LinkedHashMap<>(filterValues == null ? Map.of() : filterValues);
            if (status != null) filters.putIfAbsent("status", status);
            filterValues = Map.copyOf(filters);
        }
        public TableRowData(List<String> values, Integer id, String status, String detail) { this(values, id, status, detail, Map.of()); }
    }
    public record TableData(List<String> columns, List<TableRowData> rows) {
        public TableData { columns = List.copyOf(columns); rows = List.copyOf(rows); }
    }
    public record WeekEntry(String day, String time, String label, Integer sessionId, String details, String type) {
        public WeekEntry(String day, String time, String label) { this(day, time, label, null, label, ""); }
    }
    public record ScreenData(String screen, String title, String subtitle, List<Metric> metrics,
                             Map<String, TableData> tables, String searchPrompt, List<FilterSpec> filters,
                             String headerAction, List<String> headerChoices, String headerSelection,
                             String timetableStatus, Integer timetableId, List<String> days, List<String> timeSlots,
                             List<WeekEntry> weekEntries, String timetableDetails, String validationSummary,
                             String resourceDetails) {
        public ScreenData {
            metrics = List.copyOf(metrics); tables = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(tables)); filters = List.copyOf(filters);
            headerChoices = List.copyOf(headerChoices == null ? List.of() : headerChoices);
            days = List.copyOf(days == null ? List.of() : days); timeSlots = List.copyOf(timeSlots == null ? List.of() : timeSlots);
            weekEntries = List.copyOf(weekEntries == null ? List.of() : weekEntries);
        }
    }
}
