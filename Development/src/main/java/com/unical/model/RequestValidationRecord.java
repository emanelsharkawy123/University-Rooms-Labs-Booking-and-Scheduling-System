package com.unical.model;

import java.time.LocalDateTime;
import java.util.Objects;

public record RequestValidationRecord(Integer validationId, Integer requestId,
                                      ValidationStage validationStage,
                                      ValidationResult validationResult, String details,
                                      LocalDateTime checkedAt, Integer validatedByUserId) {
    public RequestValidationRecord {
        Objects.requireNonNull(requestId, "requestId");
        Objects.requireNonNull(validationStage, "validationStage");
        Objects.requireNonNull(validationResult, "validationResult");
        Objects.requireNonNull(checkedAt, "checkedAt");
    }
}
