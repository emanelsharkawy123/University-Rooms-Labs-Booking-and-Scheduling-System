package com.unical.controller;

import com.unical.model.User;
import com.unical.model.UserRole;
import com.unical.config.DatabaseConfig;
import com.unical.repository.CourseRepository;
import com.unical.repository.AcademicLevelRepository;
import com.unical.repository.NotificationRepository;
import com.unical.repository.AvailabilityChangeRequestRepository;
import com.unical.repository.WeeklyAvailabilityRepository;
import com.unical.repository.OccurrenceInstructorAssignmentRepository;
import com.unical.repository.ResourceAllocationRepository;
import com.unical.repository.ResourceRepository;
import com.unical.repository.SemesterRepository;
import com.unical.repository.SessionOccurrenceRepository;
import com.unical.repository.SessionRequestRepository;
import com.unical.repository.RequestWorkflowRepository;
import com.unical.repository.SessionRepository;
import com.unical.repository.StudentGroupMembershipRepository;
import com.unical.repository.StudentGroupRepository;
import com.unical.repository.TeachingAssignmentRepository;
import com.unical.repository.TimetableRepository;
import com.unical.repository.UserRepository;
import com.unical.service.AdminDashboardService;
import com.unical.service.AuthenticationService;
import com.unical.service.AuthorizationService;
import com.unical.service.PersonalAcademicService;
import com.unical.service.RequestQueryService;
import com.unical.service.RequestWorkflowService;
import com.unical.service.LoginFailedException;
import com.unical.service.NotificationService;
import com.unical.service.StudentModuleService;
import com.unical.service.WeeklyAvailabilityService;
import com.unical.service.AvailabilityChangeRequestService;
import com.unical.service.SessionRequestService;
import com.unical.service.TeachingAssignmentService;
import com.unical.service.SessionManager;
import com.unical.service.UserManagementService;
import com.unical.view.LoginView;
import com.unical.view.WelcomeView;
import com.unical.view.GetStartedView;
import javafx.animation.PauseTransition;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.InputEvent;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.util.Duration;
import javafx.geometry.Rectangle2D;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.Supplier;

/** Routes JavaFX users after authenticating and enforces the in-memory idle timeout. */
public final class LoginController {
    private static final String EXPIRED_MESSAGE="Your session expired after 15 minutes of inactivity. Please sign in again.";
    private final Stage stage;
    private final SessionManager sessions;
    private final Supplier<AuthenticationService> authenticationServices;
    private final Supplier<UserManagementService> userManagementServices;
    private final Supplier<AdminDashboardService> adminDashboardServices;
    private StudentModuleController studentModuleController;
    private InstructorModuleController instructorModuleController;
    private Integer instructorModuleUserId;
    private UserRole instructorModuleRole;
    private final PauseTransition sessionTimeout=new PauseTransition();

    public LoginController(Stage stage,SessionManager sessions,Supplier<AuthenticationService> authenticationServices,
                          Supplier<UserManagementService> userManagementServices,
                          Supplier<AdminDashboardService> adminDashboardServices) {
        this.stage=stage; this.sessions=sessions; this.authenticationServices=authenticationServices;
        this.userManagementServices=userManagementServices; this.adminDashboardServices=adminDashboardServices;
        sessions.setActivityListener(this::restartSessionTimeout);
        stage.addEventFilter(InputEvent.ANY,event->{
            if(sessions.expireIfInactive()) showExpiredSession();
            else sessions.recordActivity();
        });
    }

    public void showLogin(String message) {
        LoginView view=new LoginView(); view.setMessage(message); view.onLogin(()->login(view));
        showScene("UniCal - Log In", view.root());
    }

    public void showWelcome() {
        WelcomeView view = new WelcomeView();
        view.onGetStarted(this::showGetStarted);
        showAdaptiveScene("UniCal - Welcome", view.root());
    }

    private void showGetStarted() {
        GetStartedView view = new GetStartedView();
        view.onLogin(() -> showLogin(""));
        view.onBack(this::showWelcome);
        showAdaptiveScene("UniCal - Get Started", view.root());
    }

    private void showAdaptiveScene(String title, javafx.scene.Parent root) {
        final double designWidth = 1440;
        final double designHeight = 1024;
        boolean firstShow = !stage.isShowing();
        double sceneWidth = firstShow || stage.getScene() == null
                ? designWidth : stage.getScene().getWidth();
        double sceneHeight = firstShow || stage.getScene() == null
                ? designHeight : stage.getScene().getHeight();

        stage.setTitle(title);
        stage.setMinWidth(0); stage.setMinHeight(0);
        Scene scene = new Scene(root, sceneWidth, sceneHeight);
        stage.setScene(scene);
        if (firstShow) {
            stage.show();
            fitRestoreBoundsToWorkArea(scene, designWidth, designHeight);
            // Request maximize only after the decorated native window exists.
            stage.setMaximized(true);
        } else {
            if (!stage.isShowing()) stage.show();
        }
    }

    private void fitRestoreBoundsToWorkArea(Scene scene, double designWidth, double designHeight) {
        Rectangle2D workArea = Screen.getPrimary().getVisualBounds();
        // Measure the native title bar/borders rather than guessing their size;
        // JavaFX and Screen bounds use the same DPI-scaled coordinate space.
        double frameWidth = Math.max(0, stage.getWidth() - scene.getWidth());
        double frameHeight = Math.max(0, stage.getHeight() - scene.getHeight());
        double fitScale = Math.min(1, Math.min(
                Math.max(1, workArea.getWidth() - frameWidth) / designWidth,
                Math.max(1, workArea.getHeight() - frameHeight) / designHeight));
        stage.setWidth(designWidth * fitScale + frameWidth);
        stage.setHeight(designHeight * fitScale + frameHeight);
        stage.setX(workArea.getMinX() + (workArea.getWidth() - stage.getWidth()) / 2);
        stage.setY(workArea.getMinY() + (workArea.getHeight() - stage.getHeight()) / 2);
    }

    private void showScene(String title, javafx.scene.Parent root) {
        stage.setTitle(title);
        stage.setMinWidth(1100); stage.setMinHeight(760);
        stage.setScene(new Scene(root, 1440, 1024));
        stage.show();
    }

    private void login(LoginView view) {
        String email=view.email()==null?"":view.email().trim();
        char[] password=view.takePassword();
        if (email.isBlank() || password.length == 0) {
            Arrays.fill(password,'\0');
            view.setMessage("Enter your University Email and password.");
            return;
        }
        view.setBusy(true); view.setMessage("Signing in...");
        Task<User> task=new Task<>() {
            @Override protected User call() {
                try { return authenticationServices.get().authenticate(email,password); }
                finally { Arrays.fill(password,'\0'); }
            }
        };
        task.setOnSucceeded(event->{
            try {
                cancelSessionTimeout();
                sessions.login(task.getValue());
                restartSessionTimeout();
                showHome(task.getValue());
            } catch(RuntimeException e) {
                view.setBusy(false); view.setMessage("Unable to establish a secure session. Please try again.");
            }
        });
        task.setOnFailed(event->{
            Throwable cause=task.getException(); view.setBusy(false);
            view.setMessage(cause instanceof LoginFailedException?LoginFailedException.MESSAGE:"Sign-in is temporarily unavailable. Check database configuration and availability.");
        });
        Thread worker=new Thread(task,"unical-authentication"); worker.setDaemon(true); worker.start();
    }

    private void showHome(User user) {
        if (user.role() == UserRole.ADMIN) {
            new AdminDashboardController(stage, sessions, adminDashboardServices, userManagementServices,
                    this::logout, this::requireAdminSignIn).show();
            return;
        }
        if (user.role() == UserRole.STUDENT) {
            showStudentModule();
            return;
        }
        if (user.role() == UserRole.DOCTOR || user.role() == UserRole.LAB_SUPERVISOR) {
            showInstructorModule();
            return;
        }
        VBox root=new VBox(16); root.setPadding(new Insets(30));
        Label greeting=new Label("Welcome, " + user.fullName()); greeting.setStyle("-fx-font-size: 24px; -fx-font-weight: bold;");
        Label role=new Label("Signed in as " + user.role().databaseValue());
        Label note=new Label(switch(user.role()) {
            case ADMIN -> "Administrative access is available for supported account management.";
            case DOCTOR -> "Your permitted teaching information and request workflows are role restricted.";
            case LAB_SUPERVISOR -> "Your permitted practical teaching information and request workflows are role restricted.";
            case STUDENT -> "Academic information and Published group timetable access are read-only.";
        });
        root.getChildren().addAll(greeting,role,note);
        if(user.role()==com.unical.model.UserRole.ADMIN) {
            Button manage=new Button("Manage user accounts");
            manage.setOnAction(event->new UserManagementController(stage,sessions,userManagementServices,()->sessions.peekCurrentUser().ifPresentOrElse(this::showHome,()->showLogin("Please sign in."))).show());
            root.getChildren().add(manage);
        }
        Button logout=new Button("Sign out");
        logout.setOnAction(event->{ cancelSessionTimeout(); sessions.logout(); showLogin("You have signed out."); });
        root.getChildren().add(logout);
        showScene("UniCal - " + user.role().databaseValue(), root);
    }

    private void showStudentModule() {
        if (studentModuleController == null) {
            DatabaseConfig config = DatabaseConfig.localWindowsIntegrated();
            UserRepository users = new UserRepository(config);
            AuthorizationService authorization = new AuthorizationService(sessions, users);
            StudentGroupMembershipRepository memberships = new StudentGroupMembershipRepository(config);
            PersonalAcademicService academic = new PersonalAcademicService(authorization, users, memberships,
                    new TeachingAssignmentRepository(config), new TimetableRepository(config),
                    new SessionRepository(config), new SessionOccurrenceRepository(config),
                    new OccurrenceInstructorAssignmentRepository(config));
            StudentModuleService studentData = new StudentModuleService(academic,
                    new NotificationService(new NotificationRepository(config), authorization), authorization,
                    new SemesterRepository(config), new StudentGroupRepository(config),
                    new CourseRepository(config), users, new ResourceAllocationRepository(config),
                    new ResourceRepository(config));
            studentModuleController = new StudentModuleController(stage, authorization, studentData,
                    this::logout, this::requireStudentSignIn);
        }
        studentModuleController.show();
    }

    private void showInstructorModule() {
        User currentUser = sessions.peekCurrentUser().orElse(null);
        if (currentUser == null || currentUser.userId() == null) { requireInstructorSignIn(); return; }
        if (instructorModuleController == null || !Objects.equals(instructorModuleUserId, currentUser.userId())
                || instructorModuleRole != currentUser.role()) {
            DatabaseConfig config = DatabaseConfig.localWindowsIntegrated();
            UserRepository users = new UserRepository(config);
            AuthorizationService authorization = new AuthorizationService(sessions, users);
            TeachingAssignmentRepository teachingAssignmentRepository = new TeachingAssignmentRepository(config);
            SessionRequestRepository sessionRequests = new SessionRequestRepository(config);
            AvailabilityChangeRequestRepository availabilityRequests = new AvailabilityChangeRequestRepository(config);
            RequestWorkflowRepository workflowRepository = new RequestWorkflowRepository(config);
            RequestWorkflowService workflow = new RequestWorkflowService(workflowRepository,
                    sessionRequests, availabilityRequests, authorization);
            instructorModuleController = new InstructorModuleController(stage, authorization,
                    new PersonalAcademicService(authorization, users, new StudentGroupMembershipRepository(config),
                            new TeachingAssignmentRepository(config), new TimetableRepository(config),
                            new SessionRepository(config), new SessionOccurrenceRepository(config),
                            new OccurrenceInstructorAssignmentRepository(config)),
                    new WeeklyAvailabilityService(new WeeklyAvailabilityRepository(config), authorization),
                    new AvailabilityChangeRequestService(availabilityRequests,
                            new WeeklyAvailabilityRepository(config), authorization),
                    new SessionRequestService(sessionRequests, new TeachingAssignmentRepository(config),
                            new SessionRepository(config), new SessionOccurrenceRepository(config), authorization),
                    new RequestQueryService(sessionRequests, availabilityRequests, authorization), workflow,
                    new NotificationService(new NotificationRepository(config), authorization),
                    new SemesterRepository(config), new ResourceRepository(config), new CourseRepository(config),
                    new AcademicLevelRepository(config), new StudentGroupRepository(config),
                    new ResourceAllocationRepository(config),
                    new TeachingAssignmentService(teachingAssignmentRepository, authorization),
                    this::logout, this::requireInstructorSignIn);
            instructorModuleUserId = currentUser.userId();
            instructorModuleRole = currentUser.role();
        }
        instructorModuleController.show();
    }

    private void requireInstructorSignIn() {
        cancelSessionTimeout();
        sessions.logout();
        showLogin("Please sign in with an active Doctor or Lab Supervisor account.");
    }

    private void requireStudentSignIn() {
        cancelSessionTimeout();
        sessions.logout();
        showLogin("Please sign in with an active Student account.");
    }

    private void logout() {
        cancelSessionTimeout(); sessions.logout(); showLogin("You have signed out.");
    }

    private void requireAdminSignIn() {
        cancelSessionTimeout(); sessions.logout();
        showLogin("Please sign in with an active Admin account.");
    }

    /** Reschedule from the authoritative monotonic deadline after input or a new login. */
    private void restartSessionTimeout() {
        sessionTimeout.stop();
        long remaining=sessions.remainingNanos();
        if(remaining<=0L) {
            if(sessions.peekCurrentUser().isEmpty()) showExpiredSession();
            return;
        }
        long version=sessions.sessionVersion();
        sessionTimeout.setDuration(Duration.millis(Math.max(1.0,remaining/1_000_000.0)));
        sessionTimeout.setOnFinished(event->handleSessionTimeout(version));
        sessionTimeout.playFromStart();
    }

    private void handleSessionTimeout(long version) {
        if(version!=sessions.sessionVersion()) return; // Old callback from a replaced or logged-out session.
        if(sessions.expireIfInactive() || sessions.peekCurrentUser().isEmpty()) showExpiredSession();
        else restartSessionTimeout(); // The timer may wake slightly early; wait only for the remaining interval.
    }

    private void cancelSessionTimeout() { sessionTimeout.stop(); sessionTimeout.setOnFinished(null); }

    private void showExpiredSession() {
        cancelSessionTimeout();
        sessions.logout(); // Invalidate any queued callback belonging to the expired session.
        showLogin(EXPIRED_MESSAGE);
    }
}
