package com.unical.service;

import java.util.List;
import java.util.Objects;

/** Read-only result of checking a request against the current scheduling state. */
public record FinalValidationResult(Outcome outcome, List<String> reasons) {
    public FinalValidationResult {
        Objects.requireNonNull(outcome, "outcome");
        reasons = List.copyOf(Objects.requireNonNull(reasons, "reasons"));
        if (outcome == Outcome.VALID && !reasons.isEmpty()) {
            throw new IllegalArgumentException("A valid result must not contain failure reasons");
        }
        if (outcome != Outcome.VALID && reasons.isEmpty()) {
            throw new IllegalArgumentException("A non-valid result must explain its outcome");
        }
    }

    public enum Outcome {
        VALID,
        FAILED,
        INCOMPLETE
    }
}
