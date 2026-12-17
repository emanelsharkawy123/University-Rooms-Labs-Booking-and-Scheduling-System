package com.unical.model;

import java.time.LocalDateTime;
import java.util.Objects;

public record Notification(Integer notificationId, Integer userId, String title, String message,
                           String notificationType, Integer requestId, Integer occurrenceId,
                           LocalDateTime createdAt, boolean isRead, LocalDateTime readAt) {
    public Notification {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(notificationType, "notificationType");
        Objects.requireNonNull(createdAt, "createdAt");

        if (isRead && readAt == null) {
            throw new IllegalArgumentException("A read notification must have a readAt");
        }
        if (!isRead && readAt != null) {
            throw new IllegalArgumentException("An unread notification must not have a readAt");
        }
    }
}
