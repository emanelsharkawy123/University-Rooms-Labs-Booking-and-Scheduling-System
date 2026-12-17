package com.unical.model;

import java.time.LocalDateTime;
import java.util.Objects;

public record ReplacementLink(Integer replacementLinkId, Integer originalOccurrenceId,
                             Integer replacementOccurrenceId, LocalDateTime createdAt) {
    public ReplacementLink {
        Objects.requireNonNull(originalOccurrenceId, "originalOccurrenceId");
        Objects.requireNonNull(replacementOccurrenceId, "replacementOccurrenceId");
        Objects.requireNonNull(createdAt, "createdAt");
        if (originalOccurrenceId.equals(replacementOccurrenceId)) {
            throw new IllegalArgumentException("Original and replacement occurrences must differ");
        }
    }
}
