package com.unical.service;

import com.unical.model.Notification;
import com.unical.model.User;
import com.unical.repository.NotificationRepository;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Authenticated access to the current user's notification history and read state. */
public final class NotificationService {
    private static final ZoneId EGYPT_ZONE = ZoneId.of("Africa/Cairo");
    private final NotificationRepository notifications;
    private final AuthorizationService authorization;

    public NotificationService(NotificationRepository notifications, AuthorizationService authorization) {
        this.notifications = Objects.requireNonNull(notifications, "notifications");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
    }

    public List<Notification> findHistoryForCurrentUser() {
        return notifications.findByRecipientUserId(currentUserId());
    }

    public List<Notification> findUnreadForCurrentUser() {
        return notifications.findUnreadByRecipientUserId(currentUserId());
    }

    public void markAsRead(int notificationId) {
        int actorId = currentUserId();
        Notification notification = notifications.findById(notificationId)
                .orElseThrow(() -> new IllegalArgumentException("Notification does not exist"));
        if (!Objects.equals(notification.userId(), actorId)) {
            throw new SecurityException("A user may mark only their own notification as read");
        }
        notifications.markAsRead(notificationId, LocalDateTime.now(EGYPT_ZONE));
    }

    private int currentUserId() {
        User actor = authorization.requireOwnPermittedData();
        if (actor.userId() == null) throw new IllegalStateException("Authenticated user has no persisted ID");
        return actor.userId();
    }
}
