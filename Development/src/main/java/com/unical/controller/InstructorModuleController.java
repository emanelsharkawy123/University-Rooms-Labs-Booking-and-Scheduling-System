package com.unical.controller;

import com.unical.model.*;
import com.unical.repository.SemesterRepository;
import com.unical.service.*;
import com.unical.view.InstructorModuleView;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import java.time.*;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Role-gated navigation and persisted workflows shared by Doctor and Lab Supervisor screens. */
public final class InstructorModuleController {
    private static final Logger LOG = Logger.getLogger(InstructorModuleController.class.getName());
    private static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");
    private final Stage stage; private final AuthorizationService authorization;
    private final PersonalAcademicService academic; private final WeeklyAvailabilityService weekly;
    private final AvailabilityChangeRequestService availabilityRequests;
    private final SessionRequestService sessionRequests; private final RequestQueryService requestQueries;
    private final com.unical.repository.ResourceRepository resources;
    private final com.unical.repository.CourseRepository courses;
    private final com.unical.repository.AcademicLevelRepository academicLevels;
    private final com.unical.repository.StudentGroupRepository groupsRepository;
    private final TeachingAssignmentService teachingAssignments;
    private final com.unical.repository.ResourceAllocationRepository allocations;
    private final SemesterRepository semesters; private final Runnable logout, login;
    private final InstructorModuleView view; private final MyRequestsNotificationsController history;
    private final boolean doctor; private Scene scene; private String current = "Dashboard"; private long generation;
    private final Integer ownerId;
    private LocalDate selectedWeekStart = startOfStudyWeek(LocalDate.now(CAIRO));
    private Integer selectedScheduleOccurrenceId;
    private final String instructorName;
    private List<AvailabilitySlot> availabilityDraft;
    private Integer availabilityDraftBaseId;
    private boolean availabilityDraftInitialized;

    public InstructorModuleController(Stage stage, AuthorizationService authorization,
            PersonalAcademicService academic, WeeklyAvailabilityService weekly,
            AvailabilityChangeRequestService availabilityRequests, SessionRequestService sessionRequests,
            RequestQueryService requestQueries, RequestWorkflowService requestWorkflow,
            NotificationService notifications, SemesterRepository semesters,
            com.unical.repository.ResourceRepository resources,
            com.unical.repository.CourseRepository courses,
            com.unical.repository.AcademicLevelRepository academicLevels,
            com.unical.repository.StudentGroupRepository groupsRepository,
            com.unical.repository.ResourceAllocationRepository allocations,
            TeachingAssignmentService teachingAssignments,
            Runnable logout, Runnable login) {
        this.stage=Objects.requireNonNull(stage); this.authorization=Objects.requireNonNull(authorization);
        this.academic=Objects.requireNonNull(academic); this.weekly=Objects.requireNonNull(weekly);
        this.availabilityRequests=Objects.requireNonNull(availabilityRequests); this.sessionRequests=Objects.requireNonNull(sessionRequests);
        this.requestQueries=Objects.requireNonNull(requestQueries); this.semesters=Objects.requireNonNull(semesters);
        this.resources=Objects.requireNonNull(resources);
        this.courses=Objects.requireNonNull(courses); this.academicLevels=Objects.requireNonNull(academicLevels);
        this.groupsRepository=Objects.requireNonNull(groupsRepository);
        this.allocations=Objects.requireNonNull(allocations);
        this.teachingAssignments=Objects.requireNonNull(teachingAssignments);
        this.logout=Objects.requireNonNull(logout); this.login=Objects.requireNonNull(login);
        User actor=authorization.requireOwnPermittedData();
        if (!(actor instanceof Doctor) && !(actor instanceof LabSupervisor)) throw new SecurityException("Instructor account required");
        if(actor.userId()==null)throw new SecurityException("A persisted instructor account is required"); ownerId=actor.userId();
        instructorName=actor.fullName();
        doctor=actor instanceof Doctor;
        view=new InstructorModuleView(doctor, actor.fullName(), this::navigate, logout);
        history=new MyRequestsNotificationsController(stage, authorization, requestQueries, requestWorkflow, notifications,
                semesters, ()->showPage("Dashboard"), ()->showPage(doctor?"My Teaching Schedule":"My Practical Schedule"),
                ()->showPage(doctor?"Session Requests":"Request Workflows"), ()->showPage("Weekly Availability"),
                ()->{ if(doctor) showPage("Availability Change Request"); else showPage("Weekly Availability"); }, logout, login);
    }

    public void show() { showPage("Dashboard"); }
    private void navigate(String destination) {
        if (destination.equals("My Requests & Notifications")) { history.show(); return; }
        showPage(destination);
    }
    private void showPage(String destination) {
        try {
            User actor=authorization.requireOwnPermittedData();
            if (doctor != (actor instanceof Doctor)) throw new SecurityException("This screen is not permitted for the signed-in role");
        } catch (RuntimeException denied) { login.run(); return; }
        current=destination; generation++;
        if(scene==null) { Scene old=stage.getScene(); scene=new Scene(view.root(), old==null?1440:old.getWidth(), old==null?1024:old.getHeight()); }
        stage.setTitle("UniCal - "+destination); stage.setScene(scene); stage.show();
        loadActiveSemester();
        if(destination.equals("Dashboard")||destination.contains("Schedule")) loadSchedule(destination);
        else if(destination.equals("Weekly Availability")) loadAvailability();
        else if(destination.equals("Teaching Assignments")) loadTeachingAssignments();
        else if(destination.equals("Availability Change Request")) loadAvailabilityChange();
        else if(destination.equals("Session Requests")||destination.equals("Request Workflows")) loadRequests(destination);
        else showError(destination,"This destination is unavailable.");
    }

    private void loadSchedule(String destination) {
        String active=destination.equals("Dashboard")?"Dashboard":(doctor?"My Teaching Schedule":"My Practical Schedule"); boolean dashboard=destination.equals("Dashboard");
        if (!dashboard && selectedWeekStart == null) selectedWeekStart = startOfStudyWeek(LocalDate.now(CAIRO));
        LocalDate requestedWeek = selectedWeekStart;
        view.setPage(active,dashboard?(doctor?"Doctor Dashboard":"Lab Supervisor Dashboard"):(doctor?"My Teaching Schedule":"My Practical Schedule"),
                dashboard?"Your assigned teaching and scheduling information.":"Published sessions assigned to your account.",progress("Loading your published schedule…"));
        long token=++generation;
        Task<ScheduleData> task=new Task<>() { protected ScheduleData call(){
            List<ScheduleEntry> sessions=academic.instructorTimetable().stream()
                    .filter(s->s.timetable().semester().active()&&s.occurrence().status()==OccurrenceStatus.Scheduled)
                    .filter(s->s.assignment().sessionType()==(doctor?SessionType.Lecture:SessionType.Practical))
                    .map(s->{
                String courseName=courses.findById(s.assignment().courseId()).map(Course::courseName).orElse("Course unavailable");
                Integer groupId=s.assignment().groups().stream().filter(g->Objects.equals(g.assignmentGroupId(),s.session().assignmentGroupId())).map(TeachingAssignmentGroup::groupId).findFirst().orElse(null);
                String groupName=groupId==null?"Group unavailable":groupsRepository.findById(groupId).map(StudentGroup::groupName).orElse("Group unavailable");
                Resource assignedResource=allocations.findActiveByOccurrenceId(s.occurrence().occurrenceId()).flatMap(a->resources.findById(a.resourceId())).orElse(null);
                String resourceName=assignedResource==null?"Resource unavailable":assignedResource.resourceName();
                String resourceCode=assignedResource==null?"Resource unavailable":assignedResource.resourceCode();
                String resourceLocation=assignedResource==null?"Location unavailable":assignedResource.location();
                return new ScheduleEntry(s,courseName,groupName,resourceName,resourceCode,resourceLocation);
            }).toList();
            List<Semester> activeSemesters=semesters.findAll().stream().filter(Semester::active).toList();
            String semester=activeSemesters.size()==1?activeSemesters.getFirst().semesterName():null;
            return new ScheduleData(sessions,semester,requestQueries.findVisibleRequests()); }};
        task.setOnSucceeded(e->{if(token!=generation||!stage.getScene().getRoot().equals(view.root()))return;
            view.setSemester(task.getValue().semester()); view.setPage(active,dashboard?(doctor?"Doctor Dashboard":"Lab Supervisor Dashboard"):(doctor?"My Teaching Schedule":"My Practical Schedule"),
                    dashboard?"Your assigned teaching and scheduling information.":"Published sessions assigned to your account.",scheduleContent(task.getValue(),dashboard,requestedWeek));});
        task.setOnFailed(e->failed(destination,task.getException(),token)); if(!start(task,"unical-instructor-schedule"))view.setPage(active,"Unable to load schedule","The background load could not be started.",new Label("Retry by selecting this section again."));
    }
    private VBox scheduleContent(ScheduleData data, boolean dashboard, LocalDate weekStart) {
        VBox box=new VBox(14); box.setFillWidth(true);
        List<ScheduleEntry> weekSessions = dashboard ? data.sessions() : sessionsInWeek(data.sessions(), weekStart);
        long teachingDays = weekSessions.stream().map(s -> s.session().occurrence().occurrenceDate().getDayOfWeek()).distinct().count();
        HBox metrics=new HBox(12);
        if (dashboard) {
            metrics.getChildren().addAll(metric(doctor?"Assigned sessions":"Practical sessions",String.valueOf(data.sessions().size())),
                    metric("Scheduled hours",String.valueOf(data.sessions().size()*2)),metric("Pending requests",String.valueOf(data.requests().stream().filter(r->r.status()==RequestStatus.Pending).count())));
        } else if (doctor) {
            metrics.getChildren().addAll(metric("Assigned sessions",String.valueOf(weekSessions.size())),
                    metric("Teaching hours",String.valueOf(weekSessions.size()*2)),
                    metric("Teaching days",String.valueOf(teachingDays)));
        } else {
            String assigned=weekSessions.stream().map(ScheduleEntry::resourceCode).filter(v->!v.equals("Resource unavailable"))
                    .distinct().reduce((a,b)->a.equals(b)?a:"Multiple labs").orElse("No assigned lab");
            metrics.getChildren().addAll(metric("Practical sessions",String.valueOf(weekSessions.size())),
                    metric("Teaching hours",String.valueOf(weekSessions.size()*2)),metric("Assigned lab",assigned));
        }
        box.getChildren().add(metrics);
        VBox panel=panel(dashboard?(doctor?"My teaching schedule":"My lab sessions"):(doctor?"Weekly schedule":"Weekly practical sessions"));
        if (dashboard) {
            if(data.sessions().isEmpty()) panel.getChildren().add(new Label("No published sessions are assigned to your account."));
            data.sessions().stream().sorted(Comparator.comparing(s->s.session().occurrence().occurrenceDate())).limit(6)
                    .forEach(entry -> panel.getChildren().add(sessionSummary(entry)));
            box.getChildren().add(panel);
            return box;
        }
        panel.getChildren().add(weekNavigation(weekStart, current));
        if (doctor) {
            panel.getChildren().add(doctorWeekGrid(weekSessions, weekStart));
            box.getChildren().add(panel);
        } else {
            VBox detail=panel("Session details");
            if (weekSessions.isEmpty()) {
                panel.getChildren().add(new Label("No practical sessions are scheduled this week."));
                detail.getChildren().add(new Label("No session selected."));
            } else {
                weekSessions.stream().sorted(Comparator.comparing((ScheduleEntry s)->s.session().occurrence().occurrenceDate())
                        .thenComparing(s->s.session().occurrence().startTime())).forEach(entry -> {
                    Button card=labSessionCard(entry);
                    card.setOnAction(event -> {
                        selectedScheduleOccurrenceId=entry.session().occurrence().occurrenceId();
                        panel.getChildren().stream().filter(Button.class::isInstance).map(Button.class::cast)
                                .forEach(button->button.getStyleClass().remove("instructor-lab-session-selected"));
                        card.getStyleClass().add("instructor-lab-session-selected");
                        showLabDetails(detail, entry);
                    });
                    panel.getChildren().add(card);
                });
                ScheduleEntry selected=weekSessions.stream().filter(s->Objects.equals(
                        s.session().occurrence().occurrenceId(),selectedScheduleOccurrenceId)).findFirst().orElse(weekSessions.getFirst());
                selectedScheduleOccurrenceId=selected.session().occurrence().occurrenceId();
                panel.getChildren().stream().filter(Button.class::isInstance).map(Button.class::cast)
                        .filter(button->button.getAccessibleText()!=null&&button.getAccessibleText().equals(String.valueOf(selected.session().occurrence().occurrenceId())))
                        .forEach(button->button.getStyleClass().add("instructor-lab-session-selected"));
                showLabDetails(detail,selected);
            }
            HBox schedule=new HBox(14,panel,detail); HBox.setHgrow(panel,Priority.ALWAYS); HBox.setHgrow(detail,Priority.ALWAYS);
            panel.setMinWidth(0); detail.setMinWidth(0);
            detail.getChildren().stream().filter(Label.class::isInstance).map(Label.class::cast).forEach(label->label.setWrapText(true));
            box.getChildren().add(schedule);
        }
        return box;
    }

    private Parent doctorWeekGrid(List<ScheduleEntry> sessions, LocalDate weekStart) {
        List<LocalDate> dates = new ArrayList<>();
        for (int i=0;i<6;i++) dates.add(weekStart.plusDays(i));
        LocalDate friday = weekStart.plusDays(6);
        List<ScheduleEntry> configuredDaySessions = sessions.stream()
                .filter(s -> !s.session().occurrence().occurrenceDate().equals(friday)).toList();
        List<ScheduleEntry> unexpectedFridaySessions = sessions.stream()
                .filter(s -> s.session().occurrence().occurrenceDate().equals(friday)).toList();
        List<LocalTime> times = new ArrayList<>(List.of(LocalTime.of(9,0),LocalTime.of(11,0),LocalTime.of(13,0),LocalTime.of(15,0)));
        configuredDaySessions.stream().map(s->s.session().occurrence().startTime()).distinct().forEach(t->{if(!times.contains(t))times.add(t);});
        times.sort(Comparator.naturalOrder());
        GridPane grid=new GridPane(); grid.getStyleClass().add("instructor-week-grid");
        grid.setMinWidth(1030); grid.setMaxWidth(Double.MAX_VALUE);
        double dayPercent=100.0/dates.size(); for(int i=0;i<dates.size();i++){ColumnConstraints dayColumn=new ColumnConstraints();dayColumn.setMinWidth(160);dayColumn.setPercentWidth(dayPercent);grid.getColumnConstraints().add(dayColumn);}
        for(int i=0;i<dates.size();i++){
            LocalDate date=dates.get(i); String day=studyDayName(date.getDayOfWeek());
            Label header=new Label(day);
            header.getStyleClass().add("instructor-grid-header"); header.setMaxWidth(Double.MAX_VALUE);header.setMaxHeight(Double.MAX_VALUE);
            grid.add(header,i,0);
        }
        for(int row=0;row<times.size();row++){
            LocalTime time=times.get(row);
            for(int col=0;col<dates.size();col++){
                LocalDate day=dates.get(col);
                List<ScheduleEntry> cellSessions=configuredDaySessions.stream().filter(s->s.session().occurrence().occurrenceDate().equals(day)
                        &&s.session().occurrence().startTime().equals(time)).toList();
                VBox cell=new VBox(5);cell.getStyleClass().add("instructor-grid-cell");cell.setMinHeight(96);cell.setMaxWidth(Double.MAX_VALUE);
                Label timeLabel=new Label(time.toString());timeLabel.getStyleClass().add("instructor-grid-time");
                cell.getChildren().add(timeLabel);
                if(cellSessions.isEmpty())cell.getChildren().add(new Label("—"));
                else cellSessions.forEach(entry->cell.getChildren().add(doctorSessionCard(entry)));
                grid.add(cell,col,row+1);
            }
        }
        ScrollPane horizontal=new ScrollPane(grid);horizontal.setFitToHeight(true);horizontal.setFitToWidth(false);
        horizontal.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);horizontal.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        horizontal.getStyleClass().add("dashboard-scroll");
        VBox content=new VBox(10,horizontal);
        if(!unexpectedFridaySessions.isEmpty()){
            VBox exceptionPanel=panel("Occurrences outside configured study days");
            exceptionPanel.getChildren().add(new Label("Friday is not a configured study day. These returned occurrences are shown separately for visibility."));
            unexpectedFridaySessions.stream().sorted(Comparator.comparing(s->s.session().occurrence().startTime()))
                    .forEach(entry->{
                        Label dateTime=new Label("Friday · "+friday+" · "+entry.session().occurrence().startTime());
                        dateTime.getStyleClass().add("instructor-grid-time");
                        exceptionPanel.getChildren().addAll(dateTime,doctorSessionCard(entry));
                    });
            content.getChildren().add(exceptionPanel);
        }
        return content;
    }

    private VBox doctorSessionCard(ScheduleEntry entry){
        var occurrence=entry.session().occurrence();
        VBox card=new VBox(3,new Label(entry.course()),new Label(entry.group()),new Label(instructorName),new Label(
                occurrence.startTime()+"–"+occurrence.startTime().plusMinutes(120)+" · 120 min"+
                (entry.resource().equals("Resource unavailable")?"":" · "+entry.resource())));
        card.getStyleClass().add("instructor-session-card");card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }
    private Button labSessionCard(ScheduleEntry entry){
        var occurrence=entry.session().occurrence();
        Button card=new Button(studyDayName(occurrence.occurrenceDate().getDayOfWeek())+" · "+occurrence.startTime()+"   "+entry.course()+"\n"+
                entry.group()+" · "+entry.resourceCode()+" · 120 min");
        card.getStyleClass().add("instructor-lab-session-card");card.setMaxWidth(Double.MAX_VALUE);card.setWrapText(true);
        card.setAccessibleText(String.valueOf(occurrence.occurrenceId()));return card;
    }
    private void showLabDetails(VBox detail,ScheduleEntry entry){
        var s=entry.session();var occurrence=s.occurrence();
        detail.getChildren().setAll(new Label("Session details"),new Label(studyDayName(occurrence.occurrenceDate().getDayOfWeek())+" · "+
                occurrence.startTime()+"–"+occurrence.startTime().plusMinutes(120)),
                new Label("Course"),new Label(entry.course()),new Label("Session type"),new Label("Practical"),
                new Label("Instructor"),new Label(instructorName),new Label("Group"),new Label(entry.group()),
                new Label("Lab"),new Label(entry.resourceCode()+" · "+entry.resource()),new Label(entry.resourceLocation()),
                new Label("120 minutes"));
    }
    private Node sessionSummary(ScheduleEntry entry){
        var o=entry.session().occurrence();Label summary=new Label(o.occurrenceDate()+" · "+o.startTime()+"–"+
                o.startTime().plusMinutes(120)+"   "+entry.course()+" · "+entry.group());summary.setWrapText(true);return summary;
    }
    private HBox weekNavigation(LocalDate weekStart,String screen){
        Button previous=new Button("‹ Previous week");previous.getStyleClass().add("small-outline-action");
        Button next=new Button("Next week ›");next.getStyleClass().add("small-outline-action");
        Label label=new Label(weekStart.format(java.time.format.DateTimeFormatter.ofPattern("MMM d"))+" – "+weekStart.plusDays(6).format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy")));
        label.getStyleClass().add("dashboard-section-title");Region spacer=new Region();HBox.setHgrow(spacer,Priority.ALWAYS);
        previous.setOnAction(e->changeWeek(-1,screen));next.setOnAction(e->changeWeek(1,screen));
        HBox row=new HBox(10,previous,spacer,label,next);row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);return row;
    }
    private void changeWeek(int amount,String screen){selectedWeekStart=selectedWeekStart.plusWeeks(amount);selectedScheduleOccurrenceId=null;loadSchedule(screen);}
    private static List<ScheduleEntry> sessionsInWeek(List<ScheduleEntry> all,LocalDate start){
        LocalDate end=start.plusDays(6);return all.stream().filter(s->{LocalDate d=s.session().occurrence().occurrenceDate();return !d.isBefore(start)&&!d.isAfter(end);}).toList();
    }
    private static LocalDate startOfStudyWeek(LocalDate date){int sinceSaturday=Math.floorMod(date.getDayOfWeek().getValue()-java.time.DayOfWeek.SATURDAY.getValue(),7);return date.minusDays(sinceSaturday);}
    private static String studyDayName(java.time.DayOfWeek day){return switch(day){case SATURDAY->"Saturday";case SUNDAY->"Sunday";case MONDAY->"Monday";case TUESDAY->"Tuesday";case WEDNESDAY->"Wednesday";case THURSDAY->"Thursday";case FRIDAY->"Friday";};}
    private void loadAvailability() {
        String description=doctor?"Choose recurring availability windows for the working week."
                :"View and manage your available weekly time periods.";
        view.setPage("Weekly Availability","Weekly Availability",description,progress("Loading persisted availability…"));
        long token=++generation; Task<Optional<WeeklyAvailability>> task=new Task<>(){protected Optional<WeeklyAvailability> call(){return weekly.findCurrentForCurrentInstructor();}};
        task.setOnSucceeded(e->{if(token!=generation||stage.getScene().getRoot()!=view.root())return;view.setPage("Weekly Availability","Weekly Availability",description,availabilityEditor(task.getValue().orElse(null)));});
        task.setOnFailed(e->failed("Weekly Availability",task.getException(),token));if(!start(task,"unical-instructor-availability"))view.setPage("Weekly Availability","Unable to load availability","The background load could not be started.",new Label("Retry by selecting this section again."));
    }

    private void loadTeachingAssignments() {
        String roleType = doctor ? "Lecture" : "Practical";
        view.setPage("Teaching Assignments", "Teaching Assignments",
                "Submit a " + roleType + " assignment for Admin review and track its status.",
                progress("Loading your assignments and academic options…"));
        long token = ++generation;
        Task<TeachingAssignmentScreenData> task = new Task<>() {
            @Override protected TeachingAssignmentScreenData call() {
                List<Course> allCourses = courses.findAll().stream()
                        .sorted(Comparator.comparing(Course::courseName, String.CASE_INSENSITIVE_ORDER)).toList();
                List<com.unical.model.AcademicLevel> allLevels = academicLevels.findAll().stream()
                        .sorted(Comparator.comparing(com.unical.model.AcademicLevel::levelName,
                                String.CASE_INSENSITIVE_ORDER)).toList();
                List<Semester> allSemesters = semesters.findAll().stream()
                        .sorted(Comparator.comparing(Semester::startDate).reversed()).toList();
                List<StudentGroup> allGroups = groupsRepository.findAll().stream()
                        .sorted(Comparator.comparing(StudentGroup::groupName, String.CASE_INSENSITIVE_ORDER)).toList();
                return new TeachingAssignmentScreenData(allCourses, allLevels, allSemesters, allGroups,
                        teachingAssignments.findForCurrentInstructor());
            }
        };
        task.setOnSucceeded(event -> {
            if (token != generation || stage.getScene() == null || stage.getScene().getRoot() != view.root()) return;
            view.setPage("Teaching Assignments", "Teaching Assignments",
                    "Submit a " + roleType + " assignment for Admin review and track its status.",
                    teachingAssignmentPage(task.getValue()));
        });
        task.setOnFailed(event -> failed("Teaching Assignments", task.getException(), token));
        if (!start(task, "unical-teaching-assignments")) {
            view.setPage("Teaching Assignments", "Unable to load Teaching Assignments",
                    "The background load could not be started.", new Label("Select Teaching Assignments to retry."));
        }
    }

    private Parent teachingAssignmentPage(TeachingAssignmentScreenData data) {
        VBox content = new VBox(14);
        content.getStyleClass().add("instructor-assignment-page");
        VBox form = panel("New Teaching Assignment");
        Label sessionType = new Label("Session Type · " + (doctor ? "Lecture" : "Practical"));
        sessionType.getStyleClass().add("weekly-feedback");
        ComboBox<Course> course = new ComboBox<>();
        course.getItems().setAll(data.courses().stream().filter(Course::active).toList());
        course.setPromptText("Select an active course");
        course.setMaxWidth(Double.MAX_VALUE);
        course.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(Course value) {
                return value == null ? "" : value.courseCode() + " · " + value.courseName();
            }
            @Override public Course fromString(String value) { return null; }
        });
        ComboBox<com.unical.model.AcademicLevel> level = new ComboBox<>();
        level.getItems().setAll(data.levels().stream().filter(com.unical.model.AcademicLevel::active).toList());
        level.setPromptText("Select an active academic level");
        level.setMaxWidth(Double.MAX_VALUE);
        level.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(com.unical.model.AcademicLevel value) {
                return value == null ? "" : value.levelName();
            }
            @Override public com.unical.model.AcademicLevel fromString(String value) { return null; }
        });
        ComboBox<Semester> semester = new ComboBox<>();
        semester.getItems().setAll(data.semesters());
        semester.setPromptText("Select a semester");
        semester.setMaxWidth(Double.MAX_VALUE);
        semester.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(Semester value) {
                return value == null ? "" : value.semesterName() + " (" + value.startDate() + " – " + value.endDate() + ")";
            }
            @Override public Semester fromString(String value) { return null; }
        });
        ListView<StudentGroup> eligibleGroups = new ListView<>();
        eligibleGroups.getSelectionModel().setSelectionMode(javafx.scene.control.SelectionMode.MULTIPLE);
        eligibleGroups.setPrefHeight(160);
        eligibleGroups.setPlaceholder(new Label("Choose a course and academic level to see eligible groups."));
        eligibleGroups.setCellFactory(list -> new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(StudentGroup group, boolean empty) {
                super.updateItem(group, empty);
                setText(empty || group == null ? null : group.groupName() + " · " + group.expectedStudentCount() + " students");
            }
        });
        Runnable refreshGroups = () -> {
            Course selectedCourse = course.getValue();
            com.unical.model.AcademicLevel selectedLevel = level.getValue();
            List<StudentGroup> matches = selectedCourse == null || selectedLevel == null ? List.of()
                    : data.groups().stream().filter(StudentGroup::active)
                            .filter(group -> group.departmentId() == selectedCourse.departmentId()
                            && group.academicLevelId() == selectedLevel.academicLevelId()).toList();
            eligibleGroups.getItems().setAll(matches);
        };
        course.valueProperty().addListener((observable, oldValue, newValue) -> refreshGroups.run());
        level.valueProperty().addListener((observable, oldValue, newValue) -> refreshGroups.run());
        Label selectionSummary = new Label("Review: select a course, academic level, semester, and one or more groups.");
        selectionSummary.setWrapText(true);
        Runnable refreshSummary = () -> {
            List<String> selectedGroups = eligibleGroups.getSelectionModel().getSelectedItems().stream()
                    .map(StudentGroup::groupName).toList();
            selectionSummary.setText("Review · " + (course.getValue() == null ? "No course" : course.getValue().courseName())
                    + " · " + (level.getValue() == null ? "No academic level" : level.getValue().levelName())
                    + " · " + (semester.getValue() == null ? "No semester" : semester.getValue().semesterName())
                    + " · Groups: " + (selectedGroups.isEmpty() ? "none selected" : String.join(", ", selectedGroups))
                    + " · " + (doctor ? "Lecture" : "Practical"));
        };
        eligibleGroups.getSelectionModel().getSelectedItems().addListener(
                (javafx.collections.ListChangeListener<StudentGroup>) change -> refreshSummary.run());
        course.valueProperty().addListener((observable, oldValue, newValue) -> refreshSummary.run());
        level.valueProperty().addListener((observable, oldValue, newValue) -> refreshSummary.run());
        semester.valueProperty().addListener((observable, oldValue, newValue) -> refreshSummary.run());
        Button submit = new Button("Submit for Admin Review");
        submit.getStyleClass().add("am-primary");
        Label feedback = new Label(); feedback.setWrapText(true); feedback.getStyleClass().add("weekly-feedback");
        Runnable updateEnabled = () -> submit.setDisable(course.getValue() == null || level.getValue() == null
                || semester.getValue() == null || eligibleGroups.getSelectionModel().getSelectedItems().isEmpty());
        course.valueProperty().addListener((observable, oldValue, newValue) -> updateEnabled.run());
        level.valueProperty().addListener((observable, oldValue, newValue) -> updateEnabled.run());
        semester.valueProperty().addListener((observable, oldValue, newValue) -> updateEnabled.run());
        eligibleGroups.getSelectionModel().getSelectedItems().addListener(
                (javafx.collections.ListChangeListener<StudentGroup>) change -> updateEnabled.run());
        updateEnabled.run();
        submit.setOnAction(event -> {
            Course selectedCourse = course.getValue();
            com.unical.model.AcademicLevel selectedLevel = level.getValue();
            Semester selectedSemester = semester.getValue();
            List<TeachingAssignmentGroup> selected = eligibleGroups.getSelectionModel().getSelectedItems().stream()
                    .map(group -> new TeachingAssignmentGroup(null, 0, group.groupId(), null)).toList();
            if (selectedCourse == null || selectedLevel == null || selectedSemester == null || selected.isEmpty()) return;
            TeachingAssignment proposal = new TeachingAssignment(null, 0, selectedCourse.courseId(),
                    selectedLevel.academicLevelId(), selectedSemester.semesterId(),
                    doctor ? SessionType.Lecture : SessionType.Practical, AssignmentStatus.Pending,
                    null, null, null, null, selected);
            submit.setDisable(true); feedback.setText("Submitting assignment…");
            long submitGeneration = generation;
            Task<Integer> write = new Task<>() {
                @Override protected Integer call() { return teachingAssignments.submit(proposal); }
            };
            write.setOnSucceeded(done -> {
                if (submitGeneration != generation || !sessionStillOwner()) return;
                loadTeachingAssignments("Teaching Assignment #" + write.getValue() + " was submitted as Pending.");
            });
            write.setOnFailed(done -> {
                if (submitGeneration != generation || !sessionStillOwner()) return;
                submit.setDisable(false);
                Throwable failure = write.getException();
                LOG.log(Level.SEVERE, "Teaching Assignment submission failed", failure);
                feedback.setText(message(failure));
                if (failure instanceof SecurityException) login.run();
            });
            if (!start(write, "unical-submit-teaching-assignment")) submit.setDisable(false);
        });
        form.getChildren().addAll(sessionType, labeledField("Course", course),
                labeledField("Academic Level", level), labeledField("Semester", semester),
                labeledField("Eligible Student Groups · select one or more", eligibleGroups), selectionSummary,
                feedback, submit);

        VBox history = panel("Your Teaching Assignments");
        Label count = new Label(data.assignments().size() + (data.assignments().size() == 1 ? " assignment" : " assignments"));
        history.getChildren().add(count);
        if (data.assignments().isEmpty()) {
            Label empty = new Label("No teaching assignments submitted yet. New submissions appear here as Pending.");
            empty.setWrapText(true); empty.getStyleClass().add("instructor-request-history-empty-copy");
            history.getChildren().add(empty);
        } else {
            data.assignments().stream().sorted(Comparator.comparing(TeachingAssignment::submittedAt).reversed())
                    .forEach(assignment -> history.getChildren().add(teachingAssignmentRow(assignment, data)));
        }
        content.getChildren().addAll(form, history);
        return content;
    }

    private Node labeledField(String caption, Node field) {
        Label label = new Label(caption); label.getStyleClass().add("instructor-request-field-label");
        VBox box = new VBox(5, label, field); box.setMaxWidth(Double.MAX_VALUE);
        return box;
    }

    private Node teachingAssignmentRow(TeachingAssignment assignment, TeachingAssignmentScreenData data) {
        VBox row = new VBox(5); row.getStyleClass().add("instructor-request-history-item");
        String courseName = data.courses().stream().filter(item -> Objects.equals(item.courseId(), assignment.courseId()))
                .map(Course::courseName).findFirst().orElse("Course #" + assignment.courseId());
        String levelName = data.levels().stream().filter(item -> Objects.equals(item.academicLevelId(), assignment.academicLevelId()))
                .map(com.unical.model.AcademicLevel::levelName).findFirst().orElse("Level #" + assignment.academicLevelId());
        String semesterName = data.semesters().stream().filter(item -> Objects.equals(item.semesterId(), assignment.semesterId()))
                .map(Semester::semesterName).findFirst().orElse("Semester #" + assignment.semesterId());
        Label title = new Label(courseName + " · " + assignment.sessionType());
        title.getStyleClass().add("instructor-request-history-target"); title.setWrapText(true);
        Label details = new Label(levelName + " · " + semesterName + " · "
                + assignment.groups().stream().map(link -> data.groups().stream()
                        .filter(group -> Objects.equals(group.groupId(), link.groupId())).map(StudentGroup::groupName)
                        .findFirst().orElse("Group #" + link.groupId())).reduce((a,b) -> a + ", " + b).orElse("No groups"));
        details.setWrapText(true);
        Label status = new Label("Status · " + assignment.status()
                + (assignment.decisionNotes() == null || assignment.decisionNotes().isBlank()
                        ? "" : " · " + assignment.decisionNotes()));
        status.setWrapText(true); status.getStyleClass().add("weekly-feedback");
        row.getChildren().addAll(title, details, status);
        return row;
    }

    private void loadTeachingAssignments(String confirmation) {
        loadTeachingAssignments();
        showSuccess(confirmation);
    }
    private Parent availabilityEditor(WeeklyAvailability persisted) {
        return doctor?doctorAvailabilityEditor(persisted):labAvailabilityEditor(persisted);
    }

    private Parent doctorAvailabilityEditor(WeeklyAvailability persisted){
        Integer baseId=persisted==null?null:persisted.availabilityId();List<AvailabilitySlot> proposed=availabilityDraft(persisted);
        VBox body=new VBox(14);body.getChildren().add(availabilitySummaryBand());
        VBox editor=panel("Add availability window");
        Label dayCaption=new Label("Select working days");dayCaption.getStyleClass().add("instructor-availability-field-label");
        HBox dayChoices=new HBox(7);List<ToggleButton> dayButtons=new ArrayList<>();
        for(com.unical.model.DayOfWeek value:com.unical.model.DayOfWeek.values()){
            ToggleButton button=new ToggleButton(value.databaseValue());button.setUserData(value);button.setAccessibleText(value.databaseValue());
            button.getStyleClass().add("instructor-availability-day");dayButtons.add(button);dayChoices.getChildren().add(button);
        }
        Label timeCaption=new Label("Availability time");timeCaption.getStyleClass().add("instructor-availability-field-label");
        ComboBox<String> start=timeChoice("Select start time"),end=timeChoice("Select end time");
        HBox timeRow=new HBox(8,start,end);HBox.setHgrow(start,Priority.ALWAYS);HBox.setHgrow(end,Priority.ALWAYS);
        Button add=new Button("Add window");add.getStyleClass().add("am-primary");
        Label windowsContext=new Label("Current saved version");windowsContext.getStyleClass().add("sc-secondary-copy");
        List<AvailabilitySlot> savedSlots=persisted==null?List.of():persisted.slots();
        Runnable saveDraft=()->{
            availabilityDraft(proposed,baseId);
            windowsContext.setText(proposed.equals(savedSlots)?"Current saved version":"Unsaved changes — save to apply.");
        };
        VBox windowRows=new VBox(7);saveDraft.run();renderDoctorAvailabilityWindows(windowRows,proposed,saveDraft);
        add.setOnAction(event->{try{
            List<com.unical.model.DayOfWeek> selectedDays=dayButtons.stream().filter(ToggleButton::isSelected)
                    .map(button->(com.unical.model.DayOfWeek)button.getUserData()).toList();
            if(selectedDays.isEmpty())throw new IllegalArgumentException("Select at least one working day.");
            LocalTime from=readTimeChoice(start),to=readTimeChoice(end);
            List<AvailabilitySlot> additions=selectedDays.stream().map(day->new AvailabilitySlot(null,day,from,to)).toList();
            List<AvailabilitySlot> next=new ArrayList<>(proposed);
            for(AvailabilitySlot candidate:additions){
                if(next.stream().anyMatch(existing->existing.day()==candidate.day()
                        &&candidate.startTime().isBefore(existing.endTime())
                        &&existing.startTime().isBefore(candidate.endTime())))
                    throw new IllegalArgumentException("Availability windows on the same day cannot overlap.");
                next.add(candidate);
            }
            proposed.clear();proposed.addAll(next);saveDraft.run();
            renderDoctorAvailabilityWindows(windowRows,proposed,saveDraft);
            start.getEditor().clear();end.getEditor().clear();start.getSelectionModel().clearSelection();end.getSelectionModel().clearSelection();
        }catch(RuntimeException failure){showError("Weekly Availability",message(failure));}});
        Label windowsHeading=new Label("Weekly windows");windowsHeading.getStyleClass().add("dashboard-section-title");
        editor.getChildren().addAll(dayCaption,dayChoices,timeCaption,timeRow,add,new Separator(),windowsHeading,windowsContext,windowRows);
        VBox rules=panel("Availability rules");rules.getChildren().addAll(
                ruleValue("Saturday–Thursday","Working days"),ruleValue("Friday is not a working day.",null),new Separator(),
                ruleValue("120 minutes","Scheduled session length"),
                ruleValue("Availability is checked when timetable sessions are validated.","Schedule validation"));
        Button save=new Button("Save availability");save.getStyleClass().add("am-primary");rules.getChildren().add(save);
        save.setOnAction(event->saveAvailability(body,save,proposed));
        body.getChildren().add(responsiveAvailabilityColumns(editor,rules));return body;
    }

    private Parent labAvailabilityEditor(WeeklyAvailability persisted){
        Integer baseId=persisted==null?null:persisted.availabilityId();List<AvailabilitySlot> proposed=availabilityDraft(persisted);
        VBox body=new VBox(14);body.getChildren().add(availabilitySummaryBand());
        VBox week=panel("Weekly availability");
        Label context=new Label(persisted==null?"No availability windows are currently configured":"Current saved version");context.getStyleClass().add("sc-secondary-copy");
        VBox dayRows=new VBox(7);ComboBox<com.unical.model.DayOfWeek> day=new ComboBox<>();
        day.getItems().setAll(com.unical.model.DayOfWeek.values());day.setPromptText("Select working day");day.setMaxWidth(Double.MAX_VALUE);
        VBox dayWindows=new VBox(6);
        Label statusValue=new Label("Choose a day");statusValue.getStyleClass().addAll("am-status-pill","am-status-neutral");
        List<AvailabilitySlot> savedSlots=persisted==null?List.of():persisted.slots();
        Runnable refreshDayRows=()->{
            renderLabAvailabilityDays(dayRows,proposed,day,baseId);
            context.setText(proposed.equals(savedSlots)?(persisted==null?"No availability windows are currently configured":"Current saved version")
                    :"Unsaved changes — save to apply.");
            boolean available=day.getValue()!=null&&proposed.stream().anyMatch(slot->slot.day()==day.getValue());
            statusValue.setText(day.getValue()==null?"Choose a day":available?"Available":"Not set");
            statusValue.getStyleClass().removeAll("am-status-neutral","am-status-good");
            statusValue.getStyleClass().add(available?"am-status-good":"am-status-neutral");
        };
        refreshDayRows.run();
        day.valueProperty().addListener((observable,oldValue,newValue)->{
            renderLabDayWindows(dayWindows,proposed,newValue,()->availabilityDraft(proposed,baseId),refreshDayRows);
            refreshDayRows.run();
        });
        week.getChildren().addAll(context,dayRows);

        VBox editor=panel("Edit availability");Label choose=new Label("Choose a day to edit its available time periods.");choose.setWrapText(true);choose.getStyleClass().add("sc-secondary-copy");
        Label dayCaption=new Label("Working day");dayCaption.getStyleClass().add("instructor-availability-field-label");
        Label statusCaption=new Label("Availability status");statusCaption.getStyleClass().add("instructor-availability-field-label");
        HBox statusRow=new HBox(statusValue);
        Label timeCaption=new Label("Time period");timeCaption.getStyleClass().add("instructor-availability-field-label");
        ComboBox<String> start=timeChoice("Select start"),end=timeChoice("Select end");
        HBox timeRow=new HBox(8,start,end);HBox.setHgrow(start,Priority.ALWAYS);HBox.setHgrow(end,Priority.ALWAYS);
        Button add=new Button("Add time period");add.getStyleClass().add("am-primary");
        add.setOnAction(event->{try{
            if(day.getValue()==null)throw new IllegalArgumentException("Select a working day.");
            LocalTime from=readTimeChoice(start),to=readTimeChoice(end);
            AvailabilitySlot candidate=new AvailabilitySlot(null,day.getValue(),from,to);
            if(proposed.stream().anyMatch(existing->existing.day()==candidate.day()
                    &&candidate.startTime().isBefore(existing.endTime())&&existing.startTime().isBefore(candidate.endTime())))
                throw new IllegalArgumentException("Availability windows on the same day cannot overlap.");
            proposed.add(candidate);availabilityDraft(proposed,baseId);
            refreshDayRows.run();
            renderLabDayWindows(dayWindows,proposed,day.getValue(),()->availabilityDraft(proposed,baseId),refreshDayRows);
            start.getEditor().clear();end.getEditor().clear();start.getSelectionModel().clearSelection();end.getSelectionModel().clearSelection();
        }catch(RuntimeException failure){showError("Weekly Availability",message(failure));}});
        editor.getChildren().addAll(choose,dayCaption,day,statusCaption,statusRow,timeCaption,timeRow,add,new Separator(),dayWindows);
        Button save=new Button("Save availability");save.getStyleClass().add("am-primary");editor.getChildren().add(save);
        save.setOnAction(event->saveAvailability(body,save,proposed));
        body.getChildren().add(responsiveAvailabilityColumns(week,editor));return body;
    }

    private HBox availabilitySummaryBand(){
        VBox days=new VBox(3,new Label("Working week"),new Label("Saturday–Thursday"));
        VBox duration=new VBox(3,new Label("Session duration"),new Label("120 minutes"));
        Label friday=new Label("Friday excluded");friday.getStyleClass().add("sc-status");friday.getStyleClass().add("sc-status-empty");
        Region spacer=new Region();HBox.setHgrow(spacer,Priority.ALWAYS);HBox row=new HBox(22,days,spacer,duration,friday);
        row.getStyleClass().add("instructor-availability-summary");return row;
    }
    private StackPane responsiveAvailabilityColumns(Region left,Region right){
        HBox wide=new HBox(14,left,right);HBox.setHgrow(left,Priority.ALWAYS);HBox.setHgrow(right,Priority.ALWAYS);
        VBox narrow=new VBox(14);StackPane container=new StackPane();
        Runnable arrange=()->{
            if(container.getWidth()<960){
                if(left.getParent()!=narrow){wide.getChildren().clear();narrow.getChildren().setAll(left,right);container.getChildren().setAll(narrow);}
            }else if(left.getParent()!=wide){
                narrow.getChildren().clear();wide.getChildren().setAll(left,right);container.getChildren().setAll(wide);
            }
        };
        container.widthProperty().addListener((observable,oldWidth,newWidth)->arrange.run());arrange.run();return container;
    }
    private VBox ruleValue(String value,String caption){
        VBox row=new VBox(4);if(caption!=null){Label label=new Label(caption);label.getStyleClass().add("sc-secondary-copy");row.getChildren().add(label);}
        Label text=new Label(value);text.setWrapText(true);text.getStyleClass().add("sc-rule-label");row.getChildren().add(text);return row;
    }
    private List<AvailabilitySlot> availabilityDraft(WeeklyAvailability persisted){
        Integer persistedId=persisted==null?null:persisted.availabilityId();
        if(!availabilityDraftInitialized||!Objects.equals(availabilityDraftBaseId,persistedId)){
            availabilityDraft=persisted==null?new ArrayList<>():new ArrayList<>(persisted.slots());
            availabilityDraftBaseId=persistedId;availabilityDraftInitialized=true;
        }
        return new ArrayList<>(availabilityDraft);
    }
    private void availabilityDraft(List<AvailabilitySlot> proposed,Integer baseId){
        availabilityDraft=new ArrayList<>(proposed);availabilityDraftBaseId=baseId;availabilityDraftInitialized=true;
    }
    private ComboBox<String> timeChoice(String prompt){
        ComboBox<String> choice=new ComboBox<>();choice.setEditable(true);choice.setPromptText(prompt);choice.setMaxWidth(Double.MAX_VALUE);
        for(int minute=0;minute<24*60;minute+=15)choice.getItems().add(String.format(java.util.Locale.ROOT,"%02d:%02d",minute/60,minute%60));
        return choice;
    }
    private LocalTime readTimeChoice(ComboBox<String> choice){
        String value=choice.getEditor().getText();if((value==null||value.isBlank())&&choice.getValue()!=null)value=choice.getValue();
        return parseTime(value);
    }
    private void renderDoctorAvailabilityWindows(VBox rows,List<AvailabilitySlot> proposed,Runnable saveDraft){
        rows.getChildren().clear();
        if(proposed.isEmpty()){rows.getChildren().add(availabilityEmpty("No windows added yet","Add a day and time range to set weekly availability."));return;}
        for(com.unical.model.DayOfWeek day:com.unical.model.DayOfWeek.values()){
            List<AvailabilitySlot> daySlots=proposed.stream().filter(slot->slot.day()==day)
                    .sorted(Comparator.comparing(AvailabilitySlot::startTime)).toList();
            for(AvailabilitySlot slot:daySlots){
                Label value=new Label(day.databaseValue()+"   "+slot.startTime()+"–"+slot.endTime());value.setWrapText(true);
                Button remove=new Button("Remove");remove.getStyleClass().add("am-row-action");
                remove.setOnAction(event->{proposed.remove(slot);saveDraft.run();renderDoctorAvailabilityWindows(rows,proposed,saveDraft);});
                HBox row=new HBox(10,value,remove);row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);HBox.setHgrow(value,Priority.ALWAYS);
                row.getStyleClass().add("instructor-availability-window");rows.getChildren().add(row);
            }
        }
    }
    private void renderLabAvailabilityDays(VBox rows,List<AvailabilitySlot> proposed,
                                           ComboBox<com.unical.model.DayOfWeek> day,Integer baseId){
        rows.getChildren().clear();
        for(com.unical.model.DayOfWeek value:com.unical.model.DayOfWeek.values()){
            List<AvailabilitySlot> daySlots=proposed.stream().filter(slot->slot.day()==value)
                    .sorted(Comparator.comparing(AvailabilitySlot::startTime)).toList();
            String intervals=daySlots.isEmpty()?"No time period recorded":daySlots.stream()
                    .map(slot->slot.startTime()+"–"+slot.endTime()).reduce((left,right)->left+" · "+right).orElse("");
            Label dayName=new Label(value.databaseValue());dayName.getStyleClass().add("instructor-availability-day-name");
            Label status=new Label(daySlots.isEmpty()?"Not set":"Available");status.getStyleClass().addAll("am-status-pill",daySlots.isEmpty()?"am-status-neutral":"am-status-good");
            Label periods=new Label(intervals);periods.setWrapText(true);periods.getStyleClass().add("instructor-availability-periods");
            Button edit=new Button("Edit windows");edit.getStyleClass().add("am-secondary");edit.setOnAction(event->day.setValue(value));
            HBox row=new HBox(10,dayName,status,periods,edit);row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);HBox.setHgrow(periods,Priority.ALWAYS);
            row.getStyleClass().add("instructor-availability-day-row");rows.getChildren().add(row);
        }
    }
    private void renderLabDayWindows(VBox rows,List<AvailabilitySlot> proposed,com.unical.model.DayOfWeek day,Runnable saveDraft,Runnable refreshOverview){
        rows.getChildren().clear();if(day==null){rows.getChildren().add(new Label("Choose a day to view its saved time periods."));return;}
        Label heading=new Label(day.databaseValue()+" time periods");heading.getStyleClass().add("sc-rule-label");rows.getChildren().add(heading);
        List<AvailabilitySlot> slots=proposed.stream().filter(slot->slot.day()==day).sorted(Comparator.comparing(AvailabilitySlot::startTime)).toList();
        if(slots.isEmpty()){rows.getChildren().add(new Label("No time period recorded."));return;}
        for(AvailabilitySlot slot:slots){
            Label value=new Label(slot.startTime()+"–"+slot.endTime());Button remove=new Button("Remove");remove.getStyleClass().add("am-row-action");
            remove.setOnAction(event->{proposed.remove(slot);saveDraft.run();refreshOverview.run();renderLabDayWindows(rows,proposed,day,saveDraft,refreshOverview);});
            HBox row=new HBox(10,value,remove);row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);HBox.setHgrow(value,Priority.ALWAYS);
            row.getStyleClass().add("instructor-availability-window");rows.getChildren().add(row);
        }
    }
    private VBox availabilityEmpty(String title,String description){
        VBox empty=new VBox(5,new Label(title),new Label(description));empty.getStyleClass().add("instructor-availability-empty");
        empty.getChildren().stream().filter(Label.class::isInstance).map(Label.class::cast).forEach(label->label.setWrapText(true));return empty;
    }
    private void saveAvailability(VBox body,Button save,List<AvailabilitySlot> proposed){
        try{
            List<AvailabilitySlot> values=List.copyOf(proposed);
            long savedOn=generation;save.setDisable(true);body.setDisable(true);
            Task<Integer> write=new Task<>(){protected Integer call(){return weekly.replaceCurrent(LocalDate.now(CAIRO),null,values);}};
            write.setOnSucceeded(event->{body.setDisable(false);save.setDisable(false);if(!sessionStillOwner())return;
                if(savedOn==generation&&"Weekly Availability".equals(current)){
                    availabilityDraftInitialized=false;availabilityDraft=null;availabilityDraftBaseId=null;
                    Alert confirmation=new Alert(Alert.AlertType.INFORMATION);confirmation.setTitle("Weekly Availability");
                    confirmation.setHeaderText(null);confirmation.setContentText("Weekly availability saved.");confirmation.show();
                    loadAvailability();
                }});
            write.setOnFailed(event->{body.setDisable(false);save.setDisable(false);LOG.log(Level.SEVERE,"Weekly availability save failed",write.getException());
                if(sessionStillOwner())showError("Weekly Availability",message(write.getException()));});
            if(!start(write,"unical-availability-save")){body.setDisable(false);save.setDisable(false);}
        }catch(RuntimeException failure){body.setDisable(false);save.setDisable(false);showError("Weekly Availability",message(failure));}
    }
    private Parent availabilityForm() {
        VBox form=panel("Request an availability change");
        Label intro=new Label("Choose the day and requested time window, then include a reason.");
        intro.setWrapText(true);intro.getStyleClass().add("sc-body-copy");
        DatePicker effective=new DatePicker(LocalDate.now(CAIRO));effective.setPromptText("Select effective from date");effective.setMaxWidth(Double.MAX_VALUE);
        List<ToggleButton> dayButtons=new ArrayList<>();FlowPane dayChoices=new FlowPane(7,7);
        for(com.unical.model.DayOfWeek value:com.unical.model.DayOfWeek.values()){
            ToggleButton button=new ToggleButton(value.databaseValue());button.setUserData(value);
            button.setAccessibleText(value.databaseValue());button.getStyleClass().add("availability-request-day");
            dayButtons.add(button);dayChoices.getChildren().add(button);
        }
        ComboBox<String> start=timeChoice("Select start time"),end=timeChoice("Select end time");
        HBox timeRow=new HBox(8,start,end);HBox.setHgrow(start,Priority.ALWAYS);HBox.setHgrow(end,Priority.ALWAYS);
        List<ProposedAvailabilitySlot> slots=new ArrayList<>();VBox rows=new VBox(6);
        Label count=new Label("No proposed windows added");count.getStyleClass().add("sc-secondary-copy");
        Button add=new Button("Add time window");add.getStyleClass().add("am-secondary");
        add.setOnAction(event->{try{
            List<com.unical.model.DayOfWeek> selected=dayButtons.stream().filter(ToggleButton::isSelected)
                    .map(button->(com.unical.model.DayOfWeek)button.getUserData()).toList();
            if(selected.isEmpty())throw new IllegalArgumentException("Select at least one day of the week.");
            LocalTime from=readTimeChoice(start),to=readTimeChoice(end);
            List<ProposedAvailabilitySlot> additions=selected.stream()
                    .map(value->new ProposedAvailabilitySlot(null,value,from,to)).toList();
            List<ProposedAvailabilitySlot> next=new ArrayList<>(slots);
            for(ProposedAvailabilitySlot candidate:additions){
                if(next.stream().anyMatch(existing->existing.day()==candidate.day()
                        &&candidate.startTime().isBefore(existing.endTime())
                        &&existing.startTime().isBefore(candidate.endTime())))
                    throw new IllegalArgumentException("Proposed windows on the same day cannot overlap.");
                next.add(candidate);
            }
            slots.clear();slots.addAll(next);renderAvailabilityChangeSlots(rows,slots,count);
            dayButtons.forEach(button->button.setSelected(false));start.getEditor().clear();end.getEditor().clear();
            start.getSelectionModel().clearSelection();end.getSelectionModel().clearSelection();
        }catch(RuntimeException failure){showError("Availability Change Request",message(failure));}});
        TextArea reason=new TextArea();reason.setPromptText("Describe the requested availability change...");
        reason.setWrapText(true);reason.setPrefRowCount(4);
        Label note=new Label("Changes require Admin review before they affect scheduling.");note.setWrapText(true);note.getStyleClass().add("sc-secondary-copy");
        Label validation=new Label();validation.setWrapText(true);validation.getStyleClass().add("availability-request-validation");
        Button submit=new Button("Submit change request");submit.getStyleClass().add("am-primary");
        submit.setOnAction(event->{try{
            LocalDate effectiveValue=effective.getValue();
            if(effectiveValue==null||effectiveValue.isBefore(LocalDate.now(CAIRO)))
                throw new IllegalArgumentException("Effective from date must be today or later.");
            if(reason.getText()==null||reason.getText().isBlank())throw new IllegalArgumentException("Enter a reason for the change.");
            List<ProposedAvailabilitySlot> slotValues=List.copyOf(slots);validateAvailabilityRequestSlots(slotValues);
            String reasonValue=reason.getText().trim();long submittedOn=generation;
            submit.setDisable(true);form.setDisable(true);validation.setText("");
            Task<Integer> task=new Task<>(){protected Integer call(){
                return availabilityRequests.submit(null,effectiveValue,reasonValue,slotValues);
            }};
            task.setOnSucceeded(done->{form.setDisable(false);submit.setDisable(false);if(!sessionStillOwner())return;
                showSuccess("Availability request #"+task.getValue()+" submitted.");
                if(submittedOn==generation&&"Availability Change Request".equals(current))loadAvailabilityChange();
            });
            task.setOnFailed(done->{form.setDisable(false);submit.setDisable(false);
                LOG.log(Level.SEVERE,"Availability change request submission failed",task.getException());
                if(sessionStillOwner())validation.setText(message(task.getException()));
            });
            if(!start(task,"unical-availability-request")){form.setDisable(false);submit.setDisable(false);}
        }catch(RuntimeException failure){validation.setText(message(failure));}});
        form.getChildren().addAll(intro,field("Effective From Date",effective),field("Day of week",dayChoices),
                field("Requested availability window",timeRow),add,count,rows,field("Reason for change",reason),note,validation,submit);
        return form;
    }
    private void loadAvailabilityChange(){
        String description="Submit a change and follow its Admin review status.";
        view.setPage("Availability Change Request","Availability Change Request",description,progress("Loading your request history…"));
        long token=++generation;Task<List<Request>> task=new Task<>(){protected List<Request> call(){return requestQueries.findVisibleRequests();}};
        task.setOnSucceeded(e->{if(token!=generation||stage.getScene().getRoot()!=view.root())return;
            List<AvailabilityChangeRequest> own=task.getValue().stream().filter(AvailabilityChangeRequest.class::isInstance)
                    .map(AvailabilityChangeRequest.class::cast)
                    .filter(request->request.submittedBy().userId()!=null&&Objects.equals(request.submittedBy().userId(),ownerId))
                    .sorted(Comparator.comparing(AvailabilityChangeRequest::submittedAt).reversed()).toList();
            VBox content=new VBox(14);content.getChildren().add(availabilityRequestSummary(own.isEmpty()?null:own.getFirst()));
            VBox historyPanel=availabilityRequestHistory(own);VBox form= (VBox)availabilityForm();
            content.getChildren().add(responsiveRequestColumns(form,historyPanel));
            view.setPage("Availability Change Request","Availability Change Request",description,content);
        });
        task.setOnFailed(e->{if(token!=generation)return;Throwable failure=task.getException();
            LOG.log(Level.SEVERE,"Unable to load availability change history",failure);
            if(failure instanceof SecurityException){login.run();return;}
            Button retry=new Button("Retry");retry.getStyleClass().add("am-primary");retry.setOnAction(action->loadAvailabilityChange());
            VBox error=panel("Unable to load request history");error.getChildren().addAll(new Label(message(failure)),retry);
            view.setPage("Availability Change Request","Unable to load request history",description,error);
        });
        if(!start(task,"unical-availability-change-history"))view.setPage("Availability Change Request","Unable to load request history",description,new Label("The background load could not be started. Select this section again to retry."));
    }

    private HBox availabilityRequestSummary(AvailabilityChangeRequest request){
        VBox requestValue=new VBox(3);Label caption=new Label("Latest request");caption.getStyleClass().add("sc-secondary-copy");
        Label title=new Label(request==null?"No availability change request":"Availability Change · #"+request.requestId());
        title.getStyleClass().add("dashboard-section-title");requestValue.getChildren().addAll(caption,title);
        Label statusCaption=new Label("Status");statusCaption.getStyleClass().add("sc-secondary-copy");
        Label status=new Label(request==null?"—":request.status().name());
        status.getStyleClass().addAll("am-status-pill",request==null?"am-status-neutral":requestStatusStyle(request.status()));
        VBox statusBox=new VBox(4,statusCaption,status);
        Label submittedCaption=new Label("Submitted");submittedCaption.getStyleClass().add("sc-secondary-copy");
        Label submitted=new Label(request==null?"—":formatRequestDate(request.submittedAt().toLocalDate()));
        VBox submittedBox=new VBox(4,submittedCaption,submitted);Region spacer=new Region();HBox.setHgrow(spacer,Priority.ALWAYS);
        HBox summary=new HBox(18,requestValue,spacer,statusBox,submittedBox);
        summary.setAlignment(javafx.geometry.Pos.CENTER_LEFT);summary.getStyleClass().add("availability-request-summary");return summary;
    }

    private StackPane responsiveRequestColumns(Region form,Region history){
        HBox wide=new HBox(14);HBox.setHgrow(form,Priority.ALWAYS);HBox.setHgrow(history,Priority.ALWAYS);
        VBox narrow=new VBox(14);StackPane container=new StackPane();
        Runnable arrange=()->{
            if(container.getWidth()<960){
                wide.getChildren().clear();narrow.getChildren().setAll(form,history);
                if(container.getChildren().isEmpty()||container.getChildren().getFirst()!=narrow)
                    container.getChildren().setAll(narrow);
            }else{
                narrow.getChildren().clear();wide.getChildren().setAll(form,history);
                if(container.getChildren().isEmpty()||container.getChildren().getFirst()!=wide)
                    container.getChildren().setAll(wide);
            }
        };
        container.widthProperty().addListener((observable,oldWidth,newWidth)->arrange.run());
        arrange.run();return container;
    }

    private VBox availabilityRequestHistory(List<AvailabilityChangeRequest> requests){
        VBox historyPanel=panel("Request history");
        if(requests.isEmpty()){
            historyPanel.getChildren().add(availabilityEmpty("No requests yet","Your submitted availability changes will appear here."));
            return historyPanel;
        }
        for(AvailabilityChangeRequest request:requests){
            VBox card=new VBox(7);card.getStyleClass().add("availability-request-history-card");
            HBox top=new HBox(8);Label heading=new Label("#"+request.requestId()+" · Availability Change");
            heading.getStyleClass().add("dashboard-section-title");Label status=new Label(request.status().name());
            status.getStyleClass().addAll("am-status-pill",requestStatusStyle(request.status()));
            Region spacer=new Region();HBox.setHgrow(spacer,Priority.ALWAYS);top.getChildren().addAll(heading,spacer,status);
            card.getChildren().addAll(top,new Label("Submitted "+formatRequestDate(request.submittedAt().toLocalDate())),
                    new Label("Effective from "+formatRequestDate(request.effectiveFromDate())),
                    new Label(requestStatusDescription(request.status())));
            if(request.reviewedAt()!=null)card.getChildren().add(new Label("Reviewed "+formatRequestDate(request.reviewedAt().toLocalDate())));
            if(request.decisionNotes()!=null&&!request.decisionNotes().isBlank()){
                Label decision=new Label(request.decisionNotes());decision.setWrapText(true);card.getChildren().add(decision);
            }
            Label proposed=new Label(request.proposedSlots().stream().sorted(Comparator
                    .comparing((ProposedAvailabilitySlot slot)->slot.day().ordinal())
                    .thenComparing(ProposedAvailabilitySlot::startTime))
                    .map(slot->slot.day().databaseValue()+" "+slot.startTime()+"–"+slot.endTime())
                    .reduce((left,right)->left+" · "+right).orElse("No proposed time windows"));
            proposed.setWrapText(true);proposed.getStyleClass().add("sc-body-copy");card.getChildren().add(proposed);
            historyPanel.getChildren().add(card);
        }
        Label note=new Label("Decision details appear here after review.");note.getStyleClass().add("sc-secondary-copy");historyPanel.getChildren().add(note);
        return historyPanel;
    }

    private void renderAvailabilityChangeSlots(VBox rows,List<ProposedAvailabilitySlot> slots,Label count){
        rows.getChildren().clear();count.setText(slots.isEmpty()?"No proposed windows added":slots.size()+" proposed window"+(slots.size()==1?"":"s"));
        if(slots.isEmpty()){
            rows.getChildren().add(availabilityEmpty("No time windows added","Select one or more days and add a requested time window."));return;
        }
        List<ProposedAvailabilitySlot> ordered=slots.stream().sorted(Comparator
                .comparing((ProposedAvailabilitySlot slot)->slot.day().ordinal())
                .thenComparing(ProposedAvailabilitySlot::startTime)).toList();
        for(ProposedAvailabilitySlot slot:ordered){
            Label value=new Label(slot.day().databaseValue()+"   "+slot.startTime()+"–"+slot.endTime());value.setWrapText(true);
            Button remove=new Button("Remove");remove.getStyleClass().add("am-row-action");
            remove.setOnAction(event->{slots.remove(slot);renderAvailabilityChangeSlots(rows,slots,count);});
            HBox row=new HBox(10,value,remove);row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);HBox.setHgrow(value,Priority.ALWAYS);
            row.getStyleClass().add("instructor-availability-window");rows.getChildren().add(row);
        }
    }

    private static void validateAvailabilityRequestSlots(List<ProposedAvailabilitySlot> slots){
        if(slots.isEmpty())throw new IllegalArgumentException("Add at least one proposed availability window.");
        for(int i=0;i<slots.size();i++)for(int j=i+1;j<slots.size();j++){
            ProposedAvailabilitySlot first=slots.get(i),second=slots.get(j);
            if(first.day()==second.day()&&first.startTime().isBefore(second.endTime())
                    &&second.startTime().isBefore(first.endTime()))
                throw new IllegalArgumentException("Proposed windows on the same day cannot overlap.");
        }
    }
    private static String formatRequestDate(LocalDate date){
        return date==null?"—":date.format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy",Locale.ENGLISH));
    }
    private void loadRequests(String destination) {
        String description=doctor?"Choose a request type and review requests for your teaching sessions."
                :"Submit a supported scheduling request related to practical sessions or resources.";
        view.setPage(destination,destination,description,progress("Loading your permitted sessions and request options…"));
        long token=++generation; Task<RequestFormData> task=new Task<>() { protected RequestFormData call() {
            List<TeachingAssignment> ownAssignments=academic.instructorApprovedAssignments().stream()
                    .filter(a->a.sessionType()==(doctor?SessionType.Lecture:SessionType.Practical)).toList();
            List<PersonalAcademicService.PersonalSession> ownSessions=academic.instructorTimetable().stream()
                    .filter(s->s.assignment().sessionType()==(doctor?SessionType.Lecture:SessionType.Practical)).toList();
            Set<Integer> replacementIneligibleIds=sessionRequests.findReplacementIneligibleOccurrenceIds(ownSessions.stream()
                    .filter(s->s.occurrence().status()==OccurrenceStatus.Cancelled)
                    .map(s->s.occurrence().occurrenceId()).filter(Objects::nonNull).toList());
            List<Semester> activeSemesters=semesters.findAll().stream().filter(Semester::active).toList();
            String activeSemester=activeSemesters.size()==1?activeSemesters.getFirst().semesterName()
                    :activeSemesters.isEmpty()?"No active semester":"Multiple active semesters";
            Map<Integer,String> assignmentGroupLabels=new HashMap<>();
            Map<Integer,String> sessionLabels=new HashMap<>();
            Map<Integer,String> occurrenceLabels=new HashMap<>();
            for(TeachingAssignment assignment:ownAssignments){
                String courseName=courses.findById(assignment.courseId()).map(Course::courseName).orElse(null);
                for(TeachingAssignmentGroup link:assignment.groups()){
                    String groupName=groupsRepository.findById(link.groupId()).map(StudentGroup::groupName).orElse(null);
                    if(link.assignmentGroupId()!=null)assignmentGroupLabels.put(link.assignmentGroupId(),requestTargetName(courseName,groupName));
                }
            }
            for(PersonalAcademicService.PersonalSession session:ownSessions){
                String label=assignmentGroupLabels.getOrDefault(session.session().assignmentGroupId(),"Session details unavailable");
                if(session.session().sessionId()!=null)sessionLabels.put(session.session().sessionId(),label);
                if(session.occurrence().occurrenceId()!=null)occurrenceLabels.put(session.occurrence().occurrenceId(),label);
            }
            return new RequestFormData(ownSessions, ownAssignments.stream().flatMap(a->a.groups().stream()).toList(),
                    resources.findAll().stream().filter(r->r.active()&&r.availabilityStatus()==ResourceAvailability.Available).toList(),
                    requestQueries.findVisibleRequests(),replacementIneligibleIds,activeSemester,
                    Map.copyOf(assignmentGroupLabels),Map.copyOf(sessionLabels),Map.copyOf(occurrenceLabels)); }};
        task.setOnSucceeded(e->{if(token!=generation||stage.getScene().getRoot()!=view.root())return;
            view.setPage(destination,destination,description,requestForm(destination,task.getValue()));
            if(doctor)javafx.application.Platform.runLater(()->{
                if(token!=generation||stage.getScene().getRoot()!=view.root())return;
                Node center=view.root().getCenter();
                if(center instanceof VBox page&&page.getChildren().size()>1
                        &&page.getChildren().get(1) instanceof ScrollPane scroll)scroll.setVvalue(scroll.getVmin());
            });});
        task.setOnFailed(e->failed(destination,task.getException(),token));if(!start(task,"unical-request-options"))view.setPage(destination,"Unable to load request options","The background load could not be started.",new Label("Retry by selecting this section again."));
    }
    private Parent requestForm(String destination,RequestFormData options) {
        List<SessionRequestType> allowedTypes=doctor?List.of(SessionRequestType.values())
                :List.of(SessionRequestType.ResourceChange,SessionRequestType.OccurrenceCancellation,SessionRequestType.ReplacementSession);
        List<Request> ownSessionRequests=options.requests().stream().filter(SessionRequest.class::isInstance)
                .filter(r->r.submittedBy().userId()!=null&&Objects.equals(r.submittedBy().userId(),ownerId))
                .sorted(Comparator.comparing(Request::submittedAt).reversed()).toList();
        long pending=ownSessionRequests.stream().filter(r->r.status()==RequestStatus.Pending).count();
        VBox root=new VBox(14);
        if(doctor){
            HBox metrics=new HBox(12,requestSummaryMetric("Requests submitted",String.valueOf(ownSessionRequests.size()),options.activeSemester(),"▦"),
                    requestSummaryMetric("Pending requests",String.valueOf(pending),"Awaiting admin decision","↻"),
                    requestSummaryMetric("Request types",String.valueOf(allowedTypes.size()),"Request categories","▤"));
            metrics.setMaxWidth(Double.MAX_VALUE);
            root.getChildren().add(metrics);
        }

        ToggleGroup selection=new ToggleGroup();
        VBox doctorCardList=new VBox(8);doctorCardList.setFillWidth(true);doctorCardList.setMaxWidth(Double.MAX_VALUE);
        TilePane cardGrid=new TilePane();cardGrid.setHgap(10);cardGrid.setVgap(10);cardGrid.setPrefColumns(3);
        cardGrid.setTileAlignment(javafx.geometry.Pos.CENTER_LEFT);cardGrid.setPrefTileWidth(340);
        Node requestOptions=doctor?doctorCardList:cardGrid;
        for(SessionRequestType type:allowedTypes){
            ToggleButton card=requestTypeCard(type,selection,canOfferRequest(type,options),options);
            if(doctor){card.setMaxHeight(Region.USE_PREF_SIZE);doctorCardList.getChildren().add(card);}
            else cardGrid.getChildren().add(card);
        }
        Button continueButton=new Button("Continue");continueButton.getStyleClass().add("am-primary");continueButton.setDisable(true);
        selection.selectedToggleProperty().addListener((observable,oldValue,newValue)->continueButton.setDisable(newValue==null||!newValue.isSelected()));
        VBox chooser=panel(doctor?"Start a session request":"Choose a practical request type");
        chooser.getChildren().addAll(new Label(doctor?"Choose the request type that matches the change you need."
                :"Select a supported request type, then continue to its form."),requestOptions,continueButton);
        StackPane formHost=new StackPane();
        if(doctor){chooser.setMaxHeight(Region.USE_PREF_SIZE);formHost.setAlignment(javafx.geometry.Pos.TOP_LEFT);}
        EnumMap<SessionRequestType,Parent> formCache=new EnumMap<>(SessionRequestType.class);
        Runnable showChooser=()->formHost.getChildren().setAll(doctor?chooser:new Label("Select a request type and choose Continue."));
        if(doctor)showChooser.run();else formHost.getChildren().add(new Label("Select a request type and choose Continue."));
        VBox historyPanel=requestHistoryPanel(ownSessionRequests,doctor,options);

        continueButton.setOnAction(event->{
            if(selection.getSelectedToggle()==null)return;
            SessionRequestType selected=(SessionRequestType)selection.getSelectedToggle().getUserData();
            if(selected==null||!canOfferRequest(selected,options))return;
            Parent requestForm=formCache.computeIfAbsent(selected,type->buildRequestTypeForm(destination,type,options,()->{
                if(doctor)showChooser.run();else formHost.getChildren().setAll(new Label("Select a request type and choose Continue."));
            }));
            formHost.getChildren().setAll(requestForm);
        });

        if(doctor){
            formHost.setMinWidth(0);historyPanel.setMinWidth(0);
            HBox columns=new HBox(14,formHost,historyPanel);HBox.setHgrow(formHost,Priority.ALWAYS);HBox.setHgrow(historyPanel,Priority.ALWAYS);
            root.getChildren().add(columns);
        }else{
            formHost.setMinWidth(0);historyPanel.setMinWidth(0);
            HBox lower=new HBox(14,formHost,historyPanel);HBox.setHgrow(formHost,Priority.ALWAYS);HBox.setHgrow(historyPanel,Priority.ALWAYS);
            VBox.setVgrow(lower,Priority.ALWAYS);root.getChildren().addAll(chooser,lower);
        }
        return root;
    }

    private ToggleButton requestTypeCard(SessionRequestType type,ToggleGroup group,boolean available,
                                         RequestFormData options){
        Label title=new Label(requestTypeLabel(type));title.getStyleClass().add("instructor-request-type-title");
        Label description=new Label(requestTypeDescription(type));description.setWrapText(true);description.getStyleClass().add("instructor-request-type-description");
        Label availability=new Label("Unavailable");availability.getStyleClass().add("instructor-request-type-unavailable");
        availability.setVisible(doctor&&!available);availability.setManaged(doctor&&!available);
        Label arrow=new Label(available?"›":"");arrow.getStyleClass().add("instructor-request-type-arrow");
        Region spacer=new Region();HBox cardBody=new HBox(10,title,description,spacer,availability,arrow);
        cardBody.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        VBox unavailableContent=null;
        String unavailableReason=null;
        if(doctor&&!available){
            unavailableReason=requestUnavailableReason(type,options);
            Label reason=new Label(unavailableReason);reason.setWrapText(true);
            reason.getStyleClass().add("doctor-request-type-unavailable-reason");
            unavailableContent=new VBox(6,cardBody,reason);
        }
        HBox.setHgrow(description,Priority.ALWAYS);HBox.setHgrow(spacer,Priority.ALWAYS);
        ToggleButton card=new ToggleButton();card.setGraphic(unavailableContent==null?cardBody:unavailableContent);
        card.setToggleGroup(group);card.setUserData(type);
        card.setAccessibleText(requestTypeLabel(type)+". "+requestTypeDescription(type));card.setMaxWidth(Double.MAX_VALUE);
        card.getStyleClass().add("instructor-request-type-card");
        if(doctor)card.getStyleClass().add("doctor-request-type-card");
        card.setDisable(!available);
        if(!available){String reason=doctor?unavailableReason
                :"No eligible assignments or occurrences are currently available for this request type.";
            card.setTooltip(new Tooltip(reason));if(doctor)card.setAccessibleHelp(reason);}
        return card;
    }

    private boolean canOfferRequest(SessionRequestType type,RequestFormData options){
        LocalDate today=LocalDate.now(CAIRO);
        boolean scheduled=options.sessions().stream().anyMatch(s->s.occurrence().status()==OccurrenceStatus.Scheduled
                &&!s.occurrence().occurrenceDate().isBefore(today));
        return switch(type){
            case AdditionalSession->!options.groups().isEmpty()&&hasCompatibleResources(options);
            case SessionModification->scheduled;
            case ResourceChange->scheduled&&hasCompatibleResources(options);
            case OccurrenceCancellation->scheduled;
            case ReplacementSession->options.sessions().stream().anyMatch(s->s.occurrence().status()==OccurrenceStatus.Cancelled
                    &&!options.replacementIneligibleOccurrenceIds().contains(s.occurrence().occurrenceId()));
        };
    }

    private String requestUnavailableReason(SessionRequestType type,RequestFormData options){
        boolean scheduled=options.sessions().stream().anyMatch(s->s.occurrence().status()==OccurrenceStatus.Scheduled
                &&!s.occurrence().occurrenceDate().isBefore(LocalDate.now(CAIRO)));
        return switch(type){
            case AdditionalSession->{
                boolean hasGroups=!options.groups().isEmpty();boolean hasResources=hasCompatibleResources(options);
                if(!hasGroups&&!hasResources)yield "No approved teaching group or compatible available resource is listed for your account.";
                if(!hasGroups)yield "No approved teaching group is listed for your account.";
                yield "No active, available classroom, lecture hall, or auditorium is listed.";
            }
            case SessionModification->"No published scheduled Lecture occurrence is dated today or later for your account.";
            case ResourceChange->scheduled?"No active, available classroom, lecture hall, or auditorium is listed."
                    :"No published scheduled Lecture occurrence is dated today or later for your account.";
            case OccurrenceCancellation->"No published scheduled Lecture occurrence is dated today or later for your account.";
            case ReplacementSession->{
                List<PersonalAcademicService.PersonalSession> cancelled=options.sessions().stream()
                        .filter(s->s.occurrence().status()==OccurrenceStatus.Cancelled).toList();
                if(cancelled.isEmpty())yield "No cancelled occurrence is listed in your published Doctor schedule.";
                yield "All listed cancelled occurrences are excluded by the existing replacement eligibility checks.";
            }
        };
    }

    private boolean hasCompatibleResources(RequestFormData options){
        return options.resources().stream().anyMatch(resource->doctor
                ?resource.resourceType()==ResourceType.Classroom||resource.resourceType()==ResourceType.LectureHall
                    ||resource.resourceType()==ResourceType.Auditorium
                :resource.resourceType()==ResourceType.Laboratory);
    }

    private Parent buildRequestTypeForm(String destination,SessionRequestType selected,
                                        RequestFormData options,Runnable back){
        VBox form=panel("Submit "+requestTypeLabel(selected));form.getStyleClass().add("instructor-request-form");
        Label description=new Label(requestTypeDescription(selected));description.setWrapText(true);
        Button backButton=new Button("‹ Back to request types");backButton.getStyleClass().add("small-outline-action");backButton.setOnAction(e->back.run());

        ComboBox<PersonalAcademicService.PersonalSession> occurrence=new ComboBox<>();
        occurrence.setPromptText(selected==SessionRequestType.ReplacementSession?"Select cancelled occurrence":"Select scheduled occurrence");
        List<PersonalAcademicService.PersonalSession> targetOptions=options.sessions().stream().filter(s->{
            if(selected==SessionRequestType.ReplacementSession)return s.occurrence().status()==OccurrenceStatus.Cancelled
                    &&!options.replacementIneligibleOccurrenceIds().contains(s.occurrence().occurrenceId());
            return s.occurrence().status()==OccurrenceStatus.Scheduled&&!s.occurrence().occurrenceDate().isBefore(LocalDate.now(CAIRO));
        }).sorted(Comparator.comparing((PersonalAcademicService.PersonalSession s)->s.occurrence().occurrenceDate())
                .thenComparing(s->s.occurrence().startTime())).toList();
        occurrence.getItems().setAll(targetOptions);occurrence.setConverter(new javafx.util.StringConverter<>(){
            public String toString(PersonalAcademicService.PersonalSession s){return s==null?"":s.occurrence().occurrenceDate()+" · "+s.occurrence().startTime()+" · occurrence "+s.occurrence().occurrenceId();}
            public PersonalAcademicService.PersonalSession fromString(String value){return null;}});

        ComboBox<TeachingAssignmentGroup> group=new ComboBox<>();group.getItems().setAll(options.groups());group.setPromptText("Select approved teaching group");
        group.setConverter(new javafx.util.StringConverter<>(){public String toString(TeachingAssignmentGroup g){return g==null?"":"Group #"+g.groupId();}public TeachingAssignmentGroup fromString(String value){return null;}});
        ComboBox<com.unical.model.Resource> resource=new ComboBox<>();resource.getItems().setAll(options.resources().stream().filter(value->doctor
                ?value.resourceType()==ResourceType.Classroom||value.resourceType()==ResourceType.LectureHall||value.resourceType()==ResourceType.Auditorium
                :value.resourceType()==ResourceType.Laboratory).toList());resource.setPromptText(selected==SessionRequestType.ReplacementSession?"Select resource (optional)":"Select resource");
        resource.setConverter(new javafx.util.StringConverter<>(){public String toString(com.unical.model.Resource r){return r==null?"":r.resourceCode()+" · "+r.resourceName();}public com.unical.model.Resource fromString(String value){return null;}});
        ComboBox<ChangeScope> scope=new ComboBox<>();scope.setPromptText("Select change scope");
        if(selected==SessionRequestType.SessionModification)scope.getItems().setAll(ChangeScope.OneOccurrence,ChangeScope.RemainingOccurrencesFromDate);
        else if(selected==SessionRequestType.ResourceChange)scope.getItems().setAll(ChangeScope.OneOccurrence,ChangeScope.RemainingOccurrencesFromDate,ChangeScope.SelectedOccurrences);
        scope.setValue(ChangeScope.OneOccurrence);

        DatePicker proposedDate=new DatePicker();proposedDate.setPromptText("Proposed date");
        DatePicker effectiveDate=new DatePicker();effectiveDate.setPromptText("Effective from date");
        TextField proposedTime=new TextField();proposedTime.setPromptText("Proposed start time (HH:mm)");
        TextArea reason=new TextArea();reason.setPromptText("Describe the requested change");reason.setPrefRowCount(3);reason.setWrapText(true);
        ListView<PersonalAcademicService.PersonalSession> selectedOccurrences=new ListView<>();
        selectedOccurrences.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);selectedOccurrences.setPrefHeight(125);
        selectedOccurrences.setCellFactory(list->new ListCell<>(){@Override protected void updateItem(PersonalAcademicService.PersonalSession session,boolean empty){super.updateItem(session,empty);setText(empty||session==null?null:session.occurrence().occurrenceDate()+" · "+session.occurrence().startTime()+" · #"+session.occurrence().occurrenceId());}});
        occurrence.valueProperty().addListener((observable,oldValue,newValue)->{
            selectedOccurrences.getItems().clear();selectedOccurrences.getSelectionModel().clearSelection();
            if(newValue!=null&&selected==SessionRequestType.ResourceChange&&scope.getValue()==ChangeScope.SelectedOccurrences)
                selectedOccurrences.getItems().setAll(targetOptions.stream().filter(s->Objects.equals(s.session().sessionId(),newValue.session().sessionId())).toList());
        });

        VBox occurrenceField=field("Target occurrence",occurrence);
        VBox groupField=field("Approved teaching group",group);
        VBox resourceField=field("Resource",resource);
        VBox scopeField=field("Change scope",scope);
        VBox effectiveField=field("Effective from",effectiveDate);
        VBox selectedOccurrenceField=field("Select affected occurrences",selectedOccurrences);
        VBox dateField=field("Proposed date",proposedDate);
        VBox timeField=field("Proposed start time",proposedTime);
        VBox reasonField=field("Reason",reason);
        boolean additional=selected==SessionRequestType.AdditionalSession;
        boolean hasTarget=selected!=SessionRequestType.AdditionalSession;
        boolean hasScope=selected==SessionRequestType.SessionModification||selected==SessionRequestType.ResourceChange;
        boolean hasResource=additional||selected==SessionRequestType.ResourceChange||selected==SessionRequestType.ReplacementSession;
        boolean hasDateTime=additional||selected==SessionRequestType.SessionModification||selected==SessionRequestType.ReplacementSession;
        if(additional)form.getChildren().add(groupField);
        if(hasTarget)form.getChildren().add(occurrenceField);
        if(hasScope)form.getChildren().add(scopeField);
        if(hasResource)form.getChildren().add(resourceField);
        if(hasDateTime)form.getChildren().addAll(dateField,timeField);
        if(selected==SessionRequestType.SessionModification||selected==SessionRequestType.ResourceChange)form.getChildren().add(effectiveField);
        if(selected==SessionRequestType.ResourceChange)form.getChildren().add(selectedOccurrenceField);
        form.getChildren().addAll(reasonField,description);
        effectiveField.setVisible(false);effectiveField.setManaged(false);selectedOccurrenceField.setVisible(false);selectedOccurrenceField.setManaged(false);
        scope.valueProperty().addListener((observable,oldValue,newValue)->{
            boolean remaining=newValue==ChangeScope.RemainingOccurrencesFromDate;
            boolean choosing=newValue==ChangeScope.SelectedOccurrences&&selected==SessionRequestType.ResourceChange;
            effectiveField.setVisible(remaining);effectiveField.setManaged(remaining);
            selectedOccurrenceField.setVisible(choosing);selectedOccurrenceField.setManaged(choosing);
            if(choosing&&occurrence.getValue()!=null){
                selectedOccurrences.getItems().setAll(targetOptions.stream().filter(s->Objects.equals(s.session().sessionId(),occurrence.getValue().session().sessionId())).toList());
            }else if(!choosing){selectedOccurrences.getSelectionModel().clearSelection();}
        });

        Button submit=new Button("Submit request");submit.getStyleClass().add("am-primary");
        submit.setOnAction(event->{try{
            String reasonValue=reason.getText()==null?"":reason.getText().trim();
            if(reasonValue.isBlank())throw new IllegalArgumentException("Enter a reason for the request.");
            PersonalAcademicService.PersonalSession target=occurrence.getValue();
            LocalDate dateValue=proposedDate.getValue();
            LocalTime timeValue=proposedTime.getText().isBlank()?null:parseTime(proposedTime.getText());
            LocalDate effectiveValue=scope.getValue()==ChangeScope.RemainingOccurrencesFromDate?effectiveDate.getValue():null;
            Integer targetSession=target==null?null:target.session().sessionId();
            Integer targetOccurrence=target==null?null:target.occurrence().occurrenceId();
            Integer groupId=group.getValue()==null?null:group.getValue().assignmentGroupId();
            Integer resourceId=resource.getValue()==null?null:resource.getValue().resourceId();
            ChangeScope selectedScope=scope.getValue();
            List<Integer> selectedIds=selectedOccurrences.getSelectionModel().getSelectedItems().stream()
                    .map(s->s.occurrence().occurrenceId()).toList();
            if(dateValue!=null&&dateValue.isBefore(LocalDate.now(CAIRO)))
                throw new IllegalArgumentException("The proposed date cannot be in the past.");
            if(additional&&(groupId==null||resourceId==null||dateValue==null||timeValue==null))
                throw new IllegalArgumentException("Select an approved group, resource, date, and start time.");
            if(selected==SessionRequestType.SessionModification&&(target==null||selectedScope==null
                    ||(selectedScope==ChangeScope.RemainingOccurrencesFromDate&&effectiveValue==null)
                    ||(dateValue==null&&timeValue==null)))
                throw new IllegalArgumentException("Select a target, scope, and proposed date or time; remaining-occurrence changes also require an effective date.");
            if(selected==SessionRequestType.ResourceChange&&(target==null||resourceId==null||selectedScope==null
                    ||(selectedScope==ChangeScope.RemainingOccurrencesFromDate&&effectiveValue==null)
                    ||(selectedScope==ChangeScope.SelectedOccurrences&&selectedIds.isEmpty())))
                throw new IllegalArgumentException("Select a target session, resource, scope, and any required effective date or occurrences.");
            if(effectiveValue!=null&&effectiveValue.isBefore(LocalDate.now(CAIRO)))
                throw new IllegalArgumentException("The effective date cannot be in the past.");
            if(selected==SessionRequestType.OccurrenceCancellation&&target==null)
                throw new IllegalArgumentException("Select the exact scheduled occurrence to cancel.");
            if(selected==SessionRequestType.ReplacementSession&&(target==null||dateValue==null||timeValue==null))
                throw new IllegalArgumentException("Select a cancelled occurrence, proposed date, and start time.");

            long submittedOn=generation;submit.setDisable(true);backButton.setDisable(true);
            Task<Integer> write=new Task<>(){protected Integer call(){
                if(selected==SessionRequestType.AdditionalSession)return sessionRequests.submitAdditionalSession(groupId,dateValue,timeValue,resourceId,reasonValue);
                if(selected==SessionRequestType.SessionModification)return sessionRequests.submitSessionModification(selectedScope,effectiveValue,dateValue,null,timeValue,targetSession,selectedScope==ChangeScope.OneOccurrence?targetOccurrence:null,reasonValue);
                if(selected==SessionRequestType.ResourceChange)return sessionRequests.submitResourceChange(targetSession,
                        selectedScope==ChangeScope.OneOccurrence?targetOccurrence:null,resourceId,selectedScope,effectiveValue,
                        selectedScope==ChangeScope.SelectedOccurrences?selectedIds:List.of(),reasonValue);
                if(selected==SessionRequestType.OccurrenceCancellation)return sessionRequests.submitOccurrenceCancellation(targetSession,targetOccurrence,reasonValue);
                return sessionRequests.submitReplacement(dateValue,timeValue,resourceId,targetOccurrence,reasonValue);
            }};
            write.setOnSucceeded(done->{submit.setDisable(false);backButton.setDisable(false);if(!sessionStillOwner())return;
                showSuccess("Request #"+write.getValue()+" submitted.");if(submittedOn==generation&&destination.equals(current))loadRequests(destination);});
            write.setOnFailed(done->{submit.setDisable(false);backButton.setDisable(false);LOG.log(Level.SEVERE,"Instructor request submission failed",write.getException());if(sessionStillOwner())showError(destination,message(write.getException()));});
            if(!start(write,"unical-request-submit")){submit.setDisable(false);backButton.setDisable(false);}
        }catch(RuntimeException ex){showError(destination,message(ex));}});
        form.getChildren().addAll(backButton,submit);return form;
    }

    private VBox field(String label,Node control){VBox box=new VBox(5);Label caption=new Label(label);caption.getStyleClass().add("instructor-request-field-label");if(control instanceof Region region)region.setMaxWidth(Double.MAX_VALUE);box.getChildren().addAll(caption,control);return box;}
    private VBox requestHistoryPanel(List<Request> requests,boolean doctorScreen,RequestFormData options){
        if(!doctorScreen){
            VBox status=panel("Request status");
            status.getChildren().addAll(requestStatusRow("Pending","am-status-pending","Awaiting admin decision"),
                    requestStatusRow("Approved","am-status-good","Request accepted"),
                    requestStatusRow("Rejected","instructor-request-rejected","Request not approved"),new Separator(),
                    new Label("Submitted requests and decisions appear in My Requests & Notifications."));
            return status;
        }
        VBox box=new VBox(10);box.getStyleClass().add("dashboard-panel");
        HBox heading=new HBox(8);Label title=new Label("My session requests");title.getStyleClass().add("dashboard-section-title");
        Label count=new Label(requests.size()+ (requests.size()==1?" request":" requests"));count.getStyleClass().add("weekly-feedback");
        heading.getChildren().addAll(title,count);box.getChildren().add(heading);
        if(requests.isEmpty()){
            Label icon=new Label("▦");icon.getStyleClass().add("instructor-request-history-empty-icon");
            Label titleEmpty=new Label("No session requests yet");titleEmpty.getStyleClass().add("instructor-request-history-empty-title");
            Label message=new Label("Requests you submit will appear here with their status and decision.");
            message.setWrapText(true);message.getStyleClass().add("instructor-request-history-empty-copy");
            VBox empty=new VBox(7,icon,titleEmpty,message);empty.setAlignment(javafx.geometry.Pos.CENTER);
            empty.getStyleClass().add("instructor-request-history-empty");
            box.getChildren().add(empty);box.setMaxHeight(Region.USE_PREF_SIZE);
        }
        else requests.stream().limit(8).forEach(request->box.getChildren().add(requestHistoryCard(request,options)));
        return box;
    }
    private VBox requestHistoryCard(Request request,RequestFormData options){
        VBox item=new VBox(7);item.getStyleClass().add("instructor-request-history-item");
        HBox top=new HBox(8);Label id=new Label("#"+request.requestId());id.getStyleClass().add("dashboard-section-title");
        Label status=new Label(request.status().toString());status.getStyleClass().addAll("am-status-pill",requestStatusStyle(request.status()));
        Region spacer=new Region();HBox.setHgrow(spacer,Priority.ALWAYS);top.getChildren().addAll(id,spacer,status);
        Label type=new Label(requestTypeLabel(((SessionRequest)request).requestType()));type.getStyleClass().add("instructor-request-history-type");
        Label target=new Label(requestTargetSummary(request,options));target.getStyleClass().add("instructor-request-history-target");target.setWrapText(true);
        Label submitted=new Label("Submitted "+request.submittedAt().toLocalDate().format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy")));
        submitted.getStyleClass().add("instructor-request-type-description");
        Label decision=new Label(request.decisionNotes()==null?requestStatusDescription(request.status()):request.decisionNotes());
        decision.getStyleClass().add("instructor-request-type-description");decision.setWrapText(true);
        Label timeline=new Label("Submitted · "+request.submittedAt().toLocalDate().format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy")));
        timeline.getStyleClass().add("weekly-feedback");
        Button details=new Button("View request details");details.getStyleClass().add("am-secondary");details.setOnAction(e->showRequestDetails(request,options));
        item.getChildren().addAll(top,type,target,submitted,decision,new Separator(),timeline,details);return item;
    }
    private void showRequestDetails(Request request,RequestFormData options){
        VBox content=new VBox(8);content.getChildren().addAll(new Label("Type · "+requestType(request)),
                new Label("Status · "+request.status()),new Label("Target · "+requestTargetSummary(request,options)),
                new Label("Submitted · "+request.submittedAt()),new Label("Reason · "+request.reason()));
        if(request.decisionNotes()!=null&&!request.decisionNotes().isBlank())content.getChildren().add(new Label("Decision · "+request.decisionNotes()));
        content.getChildren().stream().filter(Label.class::isInstance).map(Label.class::cast).forEach(label->label.setWrapText(true));
        Alert dialog=new Alert(Alert.AlertType.INFORMATION);dialog.setTitle("Request details");dialog.setHeaderText("Request #"+request.requestId());
        dialog.getDialogPane().setContent(content);dialog.show();
    }
    private String requestTargetSummary(Request request,RequestFormData options){
        if(request instanceof AdditionalSessionRequest additional)return options.assignmentGroupLabels().getOrDefault(additional.assignmentGroupId(),"Session details unavailable");
        if(request instanceof ReplacementSessionRequest replacement)return options.occurrenceLabels().getOrDefault(replacement.originalOccurrenceId(),"Occurrence #"+replacement.originalOccurrenceId());
        if(request instanceof SessionRequest session){
            if(session.occurrenceId()!=null)return options.occurrenceLabels().getOrDefault(session.occurrenceId(),"Occurrence #"+session.occurrenceId());
            if(session.sessionId()!=null)return options.sessionLabels().getOrDefault(session.sessionId(),"Session #"+session.sessionId());
        }
        return "Session details unavailable";
    }
    private static String requestTargetName(String course,String group){
        return (course==null||course.isBlank()?"Course unavailable":course)+" · "+(group==null||group.isBlank()?"Group unavailable":group);
    }
    private static String requestStatusStyle(RequestStatus status){return switch(status){
        case Pending->"am-status-pending";case Approved->"am-status-good";case Rejected->"instructor-request-rejected";case Cancelled->"am-status-inactive";};}
    private static String requestStatusDescription(RequestStatus status){return switch(status){
        case Pending->"Awaiting admin decision";case Approved->"Request accepted";case Rejected->"Request not approved";case Cancelled->"Request cancelled";};}
    private HBox requestSummaryMetric(String name,String value,String caption,String symbol){
        Label icon=new Label(symbol);icon.getStyleClass().add("instructor-request-summary-icon");
        Label heading=new Label(name);heading.setWrapText(true);heading.setMinWidth(0);heading.getStyleClass().add("instructor-request-summary-name");
        Label metricValue=new Label(value);metricValue.setMinWidth(0);metricValue.getStyleClass().add("instructor-request-summary-value");
        Label note=new Label(caption);note.getStyleClass().add("instructor-request-summary-caption");note.setWrapText(true);note.setMinWidth(0);
        VBox copy=new VBox(1,heading,metricValue,note);HBox card=new HBox(10,icon,copy);card.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        copy.setMinWidth(0);card.setMinWidth(0);card.setMaxWidth(Double.MAX_VALUE);
        card.getStyleClass().add("instructor-request-summary-card");HBox.setHgrow(card,Priority.ALWAYS);HBox.setHgrow(copy,Priority.ALWAYS);return card;
    }
    private HBox requestStatusRow(String status,String style,String description){
        Label badge=new Label(status);badge.getStyleClass().addAll("am-status-pill",style);
        Label copy=new Label(description);copy.setWrapText(true);copy.getStyleClass().add("sc-body-copy");
        HBox row=new HBox(10,badge,copy);row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);return row;
    }
    private static String requestTypeLabel(SessionRequestType type){return switch(type){
        case AdditionalSession->"Additional Session";case SessionModification->"Session Modification";
        case ResourceChange->"Resource Change";case OccurrenceCancellation->"Occurrence Cancellation";
        case ReplacementSession->"Replacement Session";};}
    private static String requestTypeDescription(SessionRequestType type){return switch(type){
        case AdditionalSession->"Request an additional scheduled session.";case SessionModification->"Request a change to a scheduled session.";
        case ResourceChange->"Request a different session resource.";case OccurrenceCancellation->"Request cancellation of one occurrence.";
        case ReplacementSession->"Request a replacement for a cancelled session.";};}
    private static String requestType(Request request){if(request instanceof AvailabilityChangeRequest)return "Availability Change";if(request instanceof SessionRequest session)return session.requestType().name();return "Request";}
    private void renderSlots(VBox rows,List<AvailabilitySlot> slots){rows.getChildren().clear();for(AvailabilitySlot slot:List.copyOf(slots)){Button remove=new Button("Remove");remove.setOnAction(e->{slots.remove(slot);renderSlots(rows,slots);});rows.getChildren().add(new HBox(10,new Label(slot.day().databaseValue()+"  "+slot.startTime()+"–"+slot.endTime()),remove));}}
    private void renderProposedSlots(VBox rows,List<ProposedAvailabilitySlot> slots){rows.getChildren().clear();for(ProposedAvailabilitySlot slot:List.copyOf(slots)){Button remove=new Button("Remove");remove.setOnAction(e->{slots.remove(slot);renderProposedSlots(rows,slots);});rows.getChildren().add(new HBox(10,new Label(slot.day().databaseValue()+"  "+slot.startTime()+"–"+slot.endTime()),remove));}}
    private static LocalTime parseTime(String raw){String value=raw==null?"":raw.trim();if(!value.matches("(?:[01]\\d|2[0-3]):[0-5]\\d"))throw new IllegalArgumentException("Enter time in 24-hour HH:mm format.");return LocalTime.parse(value);}
    private void loadActiveSemester(){long token=++semesterGeneration;Task<String> task=new Task<>(){protected String call(){List<Semester> active=semesters.findAll().stream().filter(Semester::active).toList();return active.size()==1?active.getFirst().semesterName():null;}};task.setOnSucceeded(e->{if(token==semesterGeneration&&stage.getScene()!=null&&stage.getScene().getRoot()==view.root())view.setSemester(task.getValue());});task.setOnFailed(e->{LOG.log(Level.WARNING,"Unable to load the active semester label",task.getException());if(token==semesterGeneration)view.setSemester("Unavailable - load failed");});if(!start(task,"unical-instructor-semester"))view.setSemester("Unavailable - load failed");}
    private VBox panel(String heading){VBox box=new VBox(10);box.getStyleClass().add("dashboard-panel");Label title=new Label(heading);title.getStyleClass().add("dashboard-section-title");box.getChildren().add(title);return box;}
    private VBox metric(String name,String value){VBox card=panel(name);Label v=new Label(value);v.getStyleClass().add("metric-value");card.getChildren().add(v);HBox.setHgrow(card,Priority.ALWAYS);return card;}
    private VBox progress(String text){VBox b=panel(text);ProgressIndicator p=new ProgressIndicator();b.getChildren().add(p);return b;}
    private void showError(String title,String message){Alert a=new Alert(Alert.AlertType.ERROR);a.setTitle(title);a.setHeaderText(null);a.setContentText(message);a.show();}
    private void showSuccess(String message){Alert a=new Alert(Alert.AlertType.INFORMATION);a.setTitle("Request submitted");a.setHeaderText(null);a.setContentText(message);a.show();}
    private void failed(String screen,Throwable t,long token){if(token!=generation)return;LOG.log(Level.SEVERE,"Unable to load instructor screen "+screen,t);if(t instanceof SecurityException)login.run();else showError(screen,message(t));}
    private static String message(Throwable t){return t==null||t.getMessage()==null?"The operation could not be completed.":t.getMessage();}
    private boolean sessionStillOwner(){try{User actor=authorization.requireOwnPermittedData();return Objects.equals(ownerId,actor.userId())&&(doctor?actor instanceof Doctor:actor instanceof LabSupervisor);}catch(RuntimeException denied){return false;}}
    private boolean start(Task<?> task,String name){Thread thread=new Thread(task,name);thread.setDaemon(true);try{thread.start();return true;}catch(RuntimeException failure){LOG.log(Level.SEVERE,"Unable to start instructor task: "+name,failure);showError("Instructor module",message(failure));return false;}}
    private long semesterGeneration;
    private record TeachingAssignmentScreenData(List<Course> courses,
            List<com.unical.model.AcademicLevel> levels, List<Semester> semesters,
            List<StudentGroup> groups, List<TeachingAssignment> assignments) { }
    private record ScheduleEntry(PersonalAcademicService.PersonalSession session,String course,String group,String resource,String resourceCode,String resourceLocation){}
    private record ScheduleData(List<ScheduleEntry> sessions,String semester,List<Request> requests){}
    private record RequestFormData(List<PersonalAcademicService.PersonalSession> sessions,List<TeachingAssignmentGroup> groups,
                                   List<com.unical.model.Resource> resources,List<Request> requests,
                                   Set<Integer> replacementIneligibleOccurrenceIds,String activeSemester,
                                   Map<Integer,String> assignmentGroupLabels,Map<Integer,String> sessionLabels,
                                   Map<Integer,String> occurrenceLabels){}
}
