package com.unical.service;

import com.unical.model.AccountStatus;
import com.unical.model.User;
import java.util.Optional;
import java.util.function.LongSupplier;

/** In-memory authenticated identity and inactivity deadline. */
public final class SessionManager {
    public static final long IDLE_TIMEOUT_NANOS = 15L * 60L * 1_000_000_000L;
    private final LongSupplier nanoTime;
    private User currentUser;
    private long lastActivityNanos;
    private long sessionVersion;
    private Runnable activityListener=()->{};

    public SessionManager() { this(System::nanoTime); }
    SessionManager(LongSupplier nanoTime) { this.nanoTime=nanoTime; }

    /** Lets the JavaFX shell restart its deadline timer after an explicit input event. */
    public synchronized void setActivityListener(Runnable listener) {
        activityListener=listener==null?()->{}:listener;
    }

    public synchronized void login(User user) {
        if(user==null || user.userId()==null || user.accountStatus()!=AccountStatus.ACTIVE)
            throw new SecurityException("Only an active persisted user can start a session");
        currentUser=user; lastActivityNanos=nanoTime.getAsLong(); sessionVersion++;
    }

    /** Checks expiry only. A background service call cannot extend the idle deadline. */
    public synchronized User requireCurrentUser() {
        expireIfInactiveLocked();
        if(currentUser==null) throw new SessionExpiredException();
        return currentUser;
    }

    /** Reads the principal without treating a getter call as user activity. */
    public synchronized Optional<User> currentUser() {
        expireIfInactiveLocked();
        if(currentUser==null) return Optional.empty();
        return Optional.of(currentUser);
    }

    public synchronized Optional<User> peekCurrentUser() {
        expireIfInactiveLocked(); return Optional.ofNullable(currentUser);
    }

    /** Called only from genuine JavaFX input handlers; returns false after expiry. */
    public boolean recordActivity() {
        Runnable listener;
        synchronized(this) {
            expireIfInactiveLocked();
            if(currentUser==null) return false;
            lastActivityNanos=nanoTime.getAsLong();
            listener=activityListener;
        }
        listener.run();
        return true;
    }

    public synchronized boolean expireIfInactive() { return expireIfInactiveLocked(); }

    /** Returns remaining monotonic time for scheduling the UI expiry callback. */
    public synchronized long remainingNanos() {
        expireIfInactiveLocked();
        if(currentUser==null) return 0L;
        long remaining=IDLE_TIMEOUT_NANOS-(nanoTime.getAsLong()-lastActivityNanos);
        return Math.max(0L,remaining);
    }

    /** Changes only when an authenticated session is replaced or explicitly ended. */
    public synchronized long sessionVersion() { return sessionVersion; }

    public synchronized void logout() { currentUser=null; lastActivityNanos=0L; sessionVersion++; }

    private boolean expireIfInactiveLocked() {
        if(currentUser!=null && nanoTime.getAsLong()-lastActivityNanos>=IDLE_TIMEOUT_NANOS) {
            currentUser=null; lastActivityNanos=0L; return true;
        }
        return false;
    }
}
