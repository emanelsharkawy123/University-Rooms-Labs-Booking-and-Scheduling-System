package com.unical.controller;

import com.unical.model.SchedulingConfiguration;
import java.util.Objects;
import java.util.Optional;

/** Guards Screen 12 saves while a failed operation is reconciled with persisted state. */
final class SchedulingConfigurationSaveRecovery {
    enum Phase { IDLE, SAVING, RECOVERING, UNAVAILABLE }

    record RecoveryResult(Optional<SchedulingConfiguration> configuration, String message) {
        RecoveryResult {
            configuration = Objects.requireNonNull(configuration, "configuration");
            Objects.requireNonNull(message, "message");
        }
    }

    private Phase phase = Phase.IDLE;
    private String saveFailure;

    boolean beginSave() {
        if (phase != Phase.IDLE) return false;
        phase = Phase.SAVING;
        return true;
    }

    void saveSucceeded() {
        requirePhase(Phase.SAVING);
        phase = Phase.IDLE;
        saveFailure = null;
    }

    void saveStartFailed() {
        requirePhase(Phase.SAVING);
        phase = Phase.IDLE;
        saveFailure = null;
    }

    void beginRecovery(String originalSaveFailure) {
        requirePhase(Phase.SAVING);
        saveFailure = Objects.requireNonNull(originalSaveFailure, "originalSaveFailure");
        phase = Phase.RECOVERING;
    }

    RecoveryResult recoverySucceeded(Optional<SchedulingConfiguration> persisted) {
        requirePhase(Phase.RECOVERING);
        return new RecoveryResult(persisted, saveFailure);
    }

    RecoveryResult recoveryFailed(String reloadFailure) {
        if (phase != Phase.RECOVERING) throw new IllegalStateException("Configuration recovery is not running");
        phase = Phase.UNAVAILABLE;
        String message = saveFailure + " Recovery also failed: " + Objects.requireNonNull(reloadFailure, "reloadFailure")
                + " The configuration state is unavailable; no unsaved editor values are shown.";
        return new RecoveryResult(Optional.empty(), message);
    }

    void finishRecovery() {
        requirePhase(Phase.RECOVERING);
        phase = Phase.IDLE;
        saveFailure = null;
    }

    void configurationLoaded() {
        if (phase == Phase.UNAVAILABLE) {
            phase = Phase.IDLE;
            saveFailure = null;
        }
    }

    boolean canStartSave() { return phase == Phase.IDLE; }
    boolean editorDisabled() { return phase != Phase.IDLE; }
    Phase phase() { return phase; }

    private void requirePhase(Phase expected) {
        if (phase != expected) throw new IllegalStateException("Expected " + expected + " but was " + phase);
    }
}
