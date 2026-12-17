package com.unical.view;

import com.unical.model.AdditionalSessionRequest;
import com.unical.model.AvailabilityChangeRequest;
import com.unical.model.OccurrenceCancellationRequest;
import com.unical.model.ProposedAvailabilitySlot;
import com.unical.model.Request;
import com.unical.model.RequestStatus;
import com.unical.model.RequestStatusHistory;
import com.unical.model.RequestValidationRecord;
import com.unical.model.ReplacementSessionRequest;
import com.unical.model.ResourceChangeRequest;
import com.unical.model.SessionModificationRequest;
import com.unical.model.SessionRequest;
import com.unical.service.FinalValidationResult;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Screen 15 presentation. All navigation and request operations are supplied by its controller. */
public final class RequestsManagementView {
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm");
    private static final DateTimeFormatter DATE_ONLY = DateTimeFormatter.ofPattern("MMM d");
    private static final int PAGE_SIZE = 5;
    private final BorderPane root = new BorderPane();
    private final AdminSidebar sidebar;
    private final VBox body = new VBox(12);
    private final TableView<Request> requests = new TableView<>();
    private final Label message = new Label();
    private final Label activeSemester = new Label("Active Semester: Unavailable");
    private final Label profileInitial = new Label("A");
    private final Label pendingCount = new Label("0");
    private final Label typeCount = new Label("0");
    private final Label validationCount = new Label("0");
    private final Label actionCount = new Label("0");
    private final Label detailTitle = new Label("Select a request");
    private final Label listHeading = new Label("Submitted requests");
    private final Label detailSummary = new Label();
    private final VBox historyRows = new VBox(5);
    private final VBox validationRows = new VBox(5);
    private final TextArea decisionNotes = new TextArea();
    private final TextField search = new TextField();
    private final ComboBox<String> typeFilter = new ComboBox<>();
    private final ComboBox<String> statusFilter = new ComboBox<>();
    private final Label pageSummary = new Label();
    private final HBox pageButtons = new HBox(8);
    private final Button validateButton = new Button("Validate");
    private final Button approveButton = new Button("Approve");
    private final Button rejectButton = new Button("Reject");
    private List<Request> allRequests = List.of();
    private List<Request> filteredRequests = List.of();
    private int pageIndex;
    private Consumer<String> navigation = ignored -> { };
    private Runnable logout = () -> { };
    private Consumer<Request> selection = ignored -> { };
    private Consumer<Integer> validate = ignored -> { };
    private BiConsumer<Integer, String> approve = (id, notes) -> { };
    private BiConsumer<Integer, String> reject = (id, notes) -> { };

    public RequestsManagementView() {
        root.getStyleClass().add("admin-dashboard");
        root.getStylesheets().add(WelcomeView.stylesheet());
        root.getStylesheets().add(RequestsManagementView.class
                .getResource("/com/unical/admin-dashboard.css").toExternalForm());
        sidebar = new AdminSidebar(root.widthProperty(), "Requests Management",
                destination -> navigation.accept(destination), () -> logout.run());
        root.setLeft(sidebar);

        configureTable();
        requests.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> {
            displayRequest(newValue);
            selection.accept(newValue);
        });
        configureFilters();

        Label title = new Label("Request Management");
        title.getStyleClass().add("dashboard-title");
        Label subtitle = new Label("Review submitted requests, validation results, and admin decisions.");
        subtitle.getStyleClass().add("dashboard-subtitle");
        Label diamond = new Label("◇");
        diamond.getStyleClass().add("dashboard-icon-button");
        profileInitial.getStyleClass().add("dashboard-avatar-letter");
        StackPane avatar = new StackPane(profileInitial);
        avatar.getStyleClass().add("dashboard-avatar");
        HBox headerActions = new HBox(12, activeSemester, diamond, avatar);
        headerActions.setAlignment(Pos.CENTER_RIGHT);
        HBox header = new HBox(20, new VBox(3, title, subtitle), headerActions);
        header.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(header.getChildren().getFirst(), Priority.ALWAYS);

        HBox metrics = new HBox(10,
                metric("Pending requests", pendingCount, "Awaiting admin decision", "◌"),
                metric("Request types", typeCount, "Types in current results", "▦"),
                metric("Validation records", validationCount, "Recorded for selected request", "✓"),
                metric("Decision actions", actionCount, "Approve or reject", "⇄"));
        metrics.getChildren().forEach(node -> HBox.setHgrow(node, Priority.ALWAYS));

        Button refresh = new Button("Refresh");
        refresh.setOnAction(event -> navigation.accept("Refresh Requests"));
        search.setPromptText("Search request ID or requester...");
        typeFilter.setPromptText("All request types");
        statusFilter.setPromptText("All statuses");
        HBox filters = new HBox(8, search, typeFilter, statusFilter, refresh);
        filters.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(search, Priority.ALWAYS);

        VBox listPanel = new VBox(10);
        listPanel.getStyleClass().add("dashboard-panel");
        listPanel.setPadding(new Insets(12));
        listHeading.getStyleClass().add("dashboard-section-title");
        HBox footer = new HBox(12, pageSummary, pageButtons);
        footer.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(pageSummary, Priority.ALWAYS);
        listPanel.getChildren().addAll(listHeading, requests, footer);
        VBox.setVgrow(requests, Priority.ALWAYS);

        validateButton.setOnAction(event -> selectedRequestId().ifPresent(validate));
        approveButton.setOnAction(event -> selectedRequestId().ifPresent(id -> approve.accept(id, decisionNotes.getText())));
        rejectButton.setOnAction(event -> selectedRequestId().ifPresent(id -> reject.accept(id, decisionNotes.getText())));
        detailTitle.getStyleClass().add("dashboard-section-title");
        detailSummary.setWrapText(true);
        VBox historyPanel = informationPanel("Status history", historyRows);
        VBox validationPanel = informationPanel("Validation results", validationRows);
        decisionNotes.setPromptText("Add a note for this decision...");
        decisionNotes.setWrapText(true);
        decisionNotes.setPrefRowCount(3);
        HBox decisionButtons = new HBox(8, approveButton, rejectButton);
        VBox detailsPanel = new VBox(10, detailTitle, detailSummary, historyPanel,
                validationPanel, sectionLabel("Decision notes"), decisionNotes, decisionButtons,
                validateButton);
        detailsPanel.getStyleClass().add("dashboard-panel");
        detailsPanel.setPadding(new Insets(12));

        HBox main = new HBox(10, listPanel, detailsPanel);
        HBox.setHgrow(listPanel, Priority.ALWAYS);
        HBox.setHgrow(detailsPanel, Priority.ALWAYS);
        listPanel.prefWidthProperty().bind(root.widthProperty().subtract(310).multiply(.60));
        detailsPanel.prefWidthProperty().bind(root.widthProperty().subtract(310).multiply(.40));

        message.setWrapText(true);
        message.getStyleClass().add("dashboard-subtitle");
        body.setPadding(new Insets(28, 24, 22, 22));
        body.getChildren().addAll(header, metrics, filters, message, main);
        VBox.setVgrow(main, Priority.ALWAYS);
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setPannable(true);
        scroll.getStyleClass().add("dashboard-scroll");
        root.setCenter(scroll);
        setRequests(List.of());
        displayRequest(null);
    }

    private void configureTable() {
        requests.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        requests.getStyleClass().add("request-table");
        requests.setPlaceholder(new Label("No requests match these filters."));
        requests.getColumns().add(column("Request ID", request -> "#" + text(request.requestId())));
        requests.getColumns().add(column("Type", RequestsManagementView::requestType));
        requests.getColumns().add(column("Submitted by", request -> request.submittedBy().fullName()));
        requests.getColumns().add(column("Date", request -> DATE_ONLY.format(request.submittedAt())));
        requests.getColumns().add(column("Status", request -> request.status().name()));
        requests.setPrefHeight(560);
    }

    private void configureFilters() {
        typeFilter.setItems(FXCollections.observableArrayList("All request types"));
        typeFilter.setValue("All request types");
        statusFilter.setItems(FXCollections.observableArrayList("All statuses",
                RequestStatus.Pending.name(), RequestStatus.Approved.name(), RequestStatus.Rejected.name(),
                RequestStatus.Cancelled.name()));
        statusFilter.setValue(RequestStatus.Pending.name());
        search.textProperty().addListener((observable, oldValue, newValue) -> applyFilters());
        typeFilter.setOnAction(event -> applyFilters());
        statusFilter.setOnAction(event -> applyFilters());
    }

    private static TableColumn<Request, String> column(String heading,
                                                        java.util.function.Function<Request, String> value) {
        TableColumn<Request, String> column = new TableColumn<>(heading);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        return column;
    }

    private VBox metric(String title, Label value, String caption, String glyph) {
        Label icon = new Label(glyph);
        icon.getStyleClass().add("metric-icon");
        Label heading = new Label(title);
        heading.getStyleClass().add("metric-title");
        value.getStyleClass().add("metric-value");
        Label detail = new Label(caption);
        detail.getStyleClass().add("metric-caption");
        detail.setWrapText(true);
        VBox text = new VBox(1, heading, value, detail);
        HBox row = new HBox(8, icon, text);
        row.setAlignment(Pos.CENTER_LEFT);
        VBox card = new VBox(row);
        card.getStyleClass().addAll("dashboard-panel", "metric-card");
        card.setMinHeight(82);
        card.setPrefHeight(84);
        card.setMaxHeight(96);
        card.setPadding(new Insets(8));
        HBox.setHgrow(text, Priority.ALWAYS);
        return card;
    }

    private static VBox informationPanel(String title, VBox content) {
        Label heading = sectionLabel(title);
        VBox panel = new VBox(6, heading, content);
        panel.setPadding(new Insets(8));
        panel.setStyle("-fx-background-color: #f3f7fc; -fx-background-radius: 10;");
        return panel;
    }

    private static Label sectionLabel(String value) {
        Label label = new Label(value);
        label.getStyleClass().add("dashboard-section-title");
        return label;
    }

    private java.util.Optional<Integer> selectedRequestId() {
        Request selected = requests.getSelectionModel().getSelectedItem();
        if (selected == null || selected.requestId() == null) return java.util.Optional.empty();
        return java.util.Optional.of(selected.requestId());
    }

    private void displayRequest(Request request) {
        boolean pending = request != null && request.status() == RequestStatus.Pending;
        validateButton.setDisable(!pending);
        approveButton.setDisable(!pending);
        rejectButton.setDisable(!pending);
        actionCount.setText(pending ? "2" : "0");
        if (request == null) {
            detailTitle.setText("Select a request");
            detailSummary.setText("");
            decisionNotes.clear();
            historyRows.getChildren().setAll(new Label("No request selected."));
            validationRows.getChildren().setAll(new Label("No validation results."));
            validationCount.setText("0");
            return;
        }
        detailTitle.setText("Request #" + request.requestId() + "  ·  " + request.status());
        String summary=requestType(request) + "\n" + request.submittedBy().fullName()
                + " · " + DATE_TIME.format(request.submittedAt()) + "\n" + safe(request.reason());
        if(request instanceof AvailabilityChangeRequest availability){
            String effectiveDate=availability.effectiveFromDate()==null?"—":availability.effectiveFromDate()
                    .format(DateTimeFormatter.ofPattern("MMM d, yyyy",Locale.ENGLISH));
            String proposedSlots=availability.proposedSlots().stream()
                    .sorted(Comparator.comparing((ProposedAvailabilitySlot slot)->slot.day().ordinal())
                            .thenComparing(ProposedAvailabilitySlot::startTime))
                    .map(slot->slot.day().databaseValue()+" · "+slot.startTime()+"–"+slot.endTime())
                    .reduce((left,right)->left+"\n"+right).orElse("No proposed availability slots recorded.");
            summary+="\nEffective From Date: "+effectiveDate+"\nProposed availability:\n"+proposedSlots;
        }
        detailSummary.setText(summary);
        decisionNotes.setText(request.decisionNotes() == null ? "" : request.decisionNotes());
        validationCount.setText("…");
        historyRows.getChildren().setAll(new Label("Loading status history…"));
        validationRows.getChildren().setAll(new Label("Loading validation results…"));
    }

    private void applyFilters() {
        String query = search.getText() == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
        String selectedType = typeFilter.getValue();
        String selectedStatus = statusFilter.getValue();
        filteredRequests = allRequests.stream()
                .filter(request -> query.isEmpty() || ("#" + request.requestId()).toLowerCase(Locale.ROOT).contains(query)
                        || request.submittedBy().fullName().toLowerCase(Locale.ROOT).contains(query))
                .filter(request -> selectedType == null || "All request types".equals(selectedType)
                        || requestType(request).equals(selectedType))
                .filter(request -> selectedStatus == null || "All statuses".equals(selectedStatus)
                        || request.status().name().equals(selectedStatus))
                .sorted(Comparator.comparing(Request::submittedAt).reversed())
                .toList();
        pageIndex = 0;
        renderPage();
    }

    private void renderPage() {
        int pageCount = Math.max(1, (filteredRequests.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        if (pageIndex >= pageCount) pageIndex = pageCount - 1;
        int from = Math.min(pageIndex * PAGE_SIZE, filteredRequests.size());
        int to = Math.min(from + PAGE_SIZE, filteredRequests.size());
        requests.getItems().setAll(filteredRequests.subList(from, to));
        pageSummary.setText(filteredRequests.isEmpty() ? "Showing 0 requests"
                : "Showing " + (from + 1) + "–" + to + " of " + filteredRequests.size() + " requests");
        pageButtons.getChildren().clear();
        for (int page = 0; page < pageCount; page++) {
            int target = page;
            Button button = new Button(Integer.toString(page + 1));
            button.setDisable(page == pageIndex);
            button.setOnAction(event -> { pageIndex = target; renderPage(); });
            pageButtons.getChildren().add(button);
        }
    }

    private static String requestType(Request request) {
        if (!(request instanceof SessionRequest session)) return "Availability Change";
        return switch (session.requestType()) {
            case AdditionalSession -> "Additional Session";
            case SessionModification -> "Session Modification";
            case ResourceChange -> "Resource Change";
            case OccurrenceCancellation -> "Occurrence Cancellation";
            case ReplacementSession -> "Replacement Session";
        };
    }

    private static String text(Object value) { return value == null ? "—" : value.toString(); }
    private static String safe(String value) { return value == null || value.isBlank() ? "No reason provided" : value; }

    public Parent root() { return root; }
    public void setAdminName(String fullName) { sidebar.setAdmin(fullName); profileInitial.setText(fullName == null || fullName.isBlank()
            ? "A" : fullName.substring(0, 1).toUpperCase(Locale.ROOT)); }
    public void setActiveSemesterName(String name) {
        activeSemester.setText("Active Semester: " + (name == null || name.isBlank() ? "Unavailable" : name));
    }

    public void setActions(Consumer<String> navigation, Runnable logout, Consumer<Request> selection,
                           Consumer<Integer> validate, BiConsumer<Integer, String> approve,
                           BiConsumer<Integer, String> reject) {
        this.navigation = navigation;
        this.logout = logout;
        this.selection = selection;
        this.validate = validate;
        this.approve = approve;
        this.reject = reject;
    }

    public void setRequests(List<Request> values) {
        allRequests = List.copyOf(values);
        pendingCount.setText(Long.toString(allRequests.stream().filter(item -> item.status() == RequestStatus.Pending).count()));
        listHeading.setText("Submitted requests  " + pendingCount.getText() + " pending");
        typeCount.setText(Long.toString(allRequests.stream().map(RequestsManagementView::requestType).distinct().count()));
        List<String> types = new ArrayList<>();
        types.add("All request types");
        allRequests.stream().map(RequestsManagementView::requestType).distinct().sorted().forEach(types::add);
        String selected = typeFilter.getValue();
        typeFilter.setItems(FXCollections.observableArrayList(types));
        typeFilter.setValue(types.contains(selected) ? selected : "All request types");
        applyFilters();
    }

    public void selectRequest(Integer requestId) {
        if (requestId == null) return;
        requests.getItems().stream().filter(request -> requestId.equals(request.requestId())).findFirst()
                .ifPresent(requests.getSelectionModel()::select);
    }

    public void setSelectedRequest(Request request, List<RequestStatusHistory> history,
                                   List<RequestValidationRecord> validations) {
        displayRequest(request);
        historyRows.getChildren().clear();
        if (history.isEmpty()) historyRows.getChildren().add(new Label("No status history recorded."));
        else history.forEach(item -> historyRows.getChildren().add(new Label(
                item.oldStatus() + " → " + item.newStatus() + " · " + DATE_TIME.format(item.changedAt())
                        + " · " + safe(item.notes()))));
        validationCount.setText(Integer.toString(validations.size()));
        validationRows.getChildren().clear();
        if (validations.isEmpty()) validationRows.getChildren().add(new Label("No validation results recorded."));
        else validations.forEach(item -> validationRows.getChildren().add(new Label(
                item.validationStage() + " · " + item.validationResult() + " · "
                        + DATE_TIME.format(item.checkedAt()) + " · " + safe(item.details()))));
    }

    public void showDetailLoadError(String error) {
        historyRows.getChildren().setAll(new Label(error));
        validationRows.getChildren().setAll(new Label(error));
    }

    public void setRequestsLoading() {
        allRequests = List.of();
        filteredRequests = List.of();
        pendingCount.setText("0");
        typeCount.setText("0");
        requests.getItems().clear();
        renderPage();
        displayRequest(null);
        message.setText("Loading requests…");
    }
    public void setMessage(String value) { message.setText(value == null ? "" : value); }
    public void showValidation(FinalValidationResult result) {
        message.setText(result.outcome() + (result.reasons().isEmpty() ? "" : ": " + String.join("; ", result.reasons())));
    }
    public void showError(String value) { message.setText(value == null ? "Request operation failed." : value); }
}
