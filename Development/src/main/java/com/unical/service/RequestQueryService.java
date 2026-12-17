package com.unical.service;

import com.unical.config.JdbcTransactionManager;
import com.unical.model.Admin;
import com.unical.model.AvailabilityChangeRequest;
import com.unical.model.Doctor;
import com.unical.model.Instructor;
import com.unical.model.LabSupervisor;
import com.unical.model.Request;
import com.unical.model.SessionRequest;
import com.unical.model.SessionRequestType;
import com.unical.model.User;
import com.unical.repository.AvailabilityChangeRequestRepository;
import com.unical.repository.SessionRequestRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Role-scoped request list and detail queries over the existing request repositories. */
public final class RequestQueryService {
    private final SessionRequestRepository sessionRequests;
    private final AvailabilityChangeRequestRepository availabilityRequests;
    private final AuthorizationService authorization;
    private final JdbcTransactionManager transactions;

    public RequestQueryService(SessionRequestRepository sessionRequests,
                               AvailabilityChangeRequestRepository availabilityRequests,
                               AuthorizationService authorization) {
        this(sessionRequests, availabilityRequests, authorization,
                new JdbcTransactionManager(sessionRequests.databaseConfig()));
    }

    public RequestQueryService(SessionRequestRepository sessionRequests,
                               AvailabilityChangeRequestRepository availabilityRequests,
                               AuthorizationService authorization,
                               JdbcTransactionManager transactions) {
        this.sessionRequests = Objects.requireNonNull(sessionRequests, "sessionRequests");
        this.availabilityRequests = Objects.requireNonNull(availabilityRequests, "availabilityRequests");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
    }

    public List<Request> findVisibleRequests() {
        User actor = currentActor();
        return transactions.execute(() -> {
            List<Request> result = new ArrayList<>();
            if (actor instanceof Admin) {
                for (SessionRequestType type : SessionRequestType.values()) {
                    result.addAll(sessionRequests.findByType(type));
                }
                result.addAll(availabilityRequests.findAll());
            } else {
                Instructor instructor = asInstructor(actor);
                result.addAll(sessionRequests.findBySubmittedByInstructorId(instructor.userId()));
                result.addAll(availabilityRequests.findBySubmittedByInstructorId(instructor.userId()));
            }
            result.sort(Comparator.comparing(Request::submittedAt).thenComparing(Request::requestId));
            return List.copyOf(result);
        });
    }

    public Optional<Request> findVisibleRequestById(int requestId) {
        User actor = currentActor();
        return transactions.execute(() -> {
            Optional<SessionRequest> session = sessionRequests.findById(requestId);
            Optional<AvailabilityChangeRequest> availability = availabilityRequests.findById(requestId);
            if (session.isPresent() && availability.isPresent()) {
                throw new IllegalStateException("Request ID exists in multiple request types");
            }
            Optional<? extends Request> found = session.isPresent() ? session : availability;
            if (found.isEmpty() || actor instanceof Admin) return found.map(value -> (Request) value);
            Instructor instructor = asInstructor(actor);
            return found.filter(value -> Objects.equals(value.submittedBy().userId(), instructor.userId()))
                    .map(value -> (Request) value);
        });
    }

    private User currentActor() {
        User actor = authorization.requireOwnPermittedData();
        if (actor.userId() == null) throw new IllegalStateException("Authenticated user has no persisted ID");
        return actor;
    }

    private static Instructor asInstructor(User actor) {
        if (!(actor instanceof Doctor) && !(actor instanceof LabSupervisor)) {
            throw new SecurityException("Only Admins and instructors may view request data");
        }
        return (Instructor) actor;
    }
}
