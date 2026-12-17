package com.unical.service;

import com.unical.model.Admin;
import com.unical.model.Session;
import com.unical.model.SessionChangeHistory;
import com.unical.model.SessionOccurrence;
import com.unical.model.User;
import com.unical.repository.SessionOccurrenceRepository;
import com.unical.repository.SessionRepository;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Admin-facing session management and occurrence queries. */
public final class SessionService {
    private final SessionRepository sessions;
    private final SessionOccurrenceRepository occurrences;
    private final AuthorizationService authorization;

    public SessionService(SessionRepository sessions, SessionOccurrenceRepository occurrences,
                          AuthorizationService authorization) {
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.occurrences = Objects.requireNonNull(occurrences, "occurrences");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
    }

    public Optional<Session> findSessionById(int sessionId) {
        requireAdmin();
        return sessions.findById(sessionId);
    }

    public List<Session> findSessionsByTimetableId(int timetableId) {
        requireAdmin();
        return sessions.findByTimetableId(timetableId);
    }

    public int createSession(Session session) {
        requireAdmin();
        Objects.requireNonNull(session, "session");
        if (session.sessionId() != null) {
            throw new IllegalArgumentException("sessionId must be null for a new session");
        }
        return sessions.insert(session);
    }

    public void updateSession(Session session) {
        requireAdmin();
        Objects.requireNonNull(session, "session");
        if (session.sessionId() == null) {
            throw new IllegalArgumentException("sessionId is required to update a session");
        }
        sessions.update(session);
    }

    /** Updates a session and appends the caller-supplied history in one repository transaction. */
    public void updateSessionWithHistory(Session session, SessionChangeHistory history) {
        Admin admin = requireAdmin();
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(history, "history");
        if (session.sessionId() == null) {
            throw new IllegalArgumentException("sessionId is required to update a session");
        }
        if (history.changeHistoryId() != null) {
            throw new IllegalArgumentException("changeHistoryId must be null for new history");
        }
        if (!Objects.equals(history.changedByAdminId(), admin.userId())) {
            throw new SecurityException("Session change history must identify the signed-in Admin");
        }
        if (history.sessionId() != null && !history.sessionId().equals(session.sessionId())) {
            throw new IllegalArgumentException("History sessionId must match the updated session");
        }
        if (history.occurrenceId() != null) {
            SessionOccurrence occurrence = occurrences.findById(history.occurrenceId())
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Occurrence " + history.occurrenceId() + " does not exist"));
            if (!occurrence.sessionId().equals(session.sessionId())) {
                throw new IllegalArgumentException("History occurrence must belong to the updated session");
            }
        }
        sessions.updateWithHistory(session, history);
    }

    public Optional<SessionOccurrence> findOccurrenceById(int occurrenceId) {
        requireAdmin();
        return occurrences.findById(occurrenceId);
    }

    public List<SessionOccurrence> findOccurrencesBySessionId(int sessionId) {
        requireAdmin();
        return occurrences.findBySessionId(sessionId);
    }

    public List<SessionOccurrence> findOccurrencesByTimetableId(int timetableId) {
        requireAdmin();
        return occurrences.findByTimetableId(timetableId);
    }

    private Admin requireAdmin() {
        User actor = authorization.requireOwnPermittedData();
        if (!(actor instanceof Admin admin)) {
            throw new SecurityException("Only Admins may manage official sessions and occurrences");
        }
        return admin;
    }
}
