package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.Notification;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Persists notifications and their recipient read state. */
public final class NotificationRepository extends JdbcRepositorySupport {
    private static final String COLUMNS = "notificationId,userId,title,message,notificationType,"
            + "requestId,occurrenceId,createdAt,isRead,readAt";
    private static final String SELECT = "SELECT " + COLUMNS + " FROM Notifications ";

    public NotificationRepository(DatabaseConfig config) {
        super(config);
    }

    public Optional<Notification> findById(int notificationId) {
        return find(SELECT + "WHERE notificationId=?", notificationId,
                NotificationRepository::map);
    }

    public List<Notification> findByRecipientUserId(int recipientUserId) {
        return queryByRecipient("find notifications by recipient",
                SELECT + "WHERE userId=? ORDER BY createdAt,notificationId", recipientUserId);
    }

    public List<Notification> findUnreadByRecipientUserId(int recipientUserId) {
        return queryByRecipient("find unread notifications by recipient",
                SELECT + "WHERE userId=? AND isRead=0 ORDER BY createdAt,notificationId",
                recipientUserId);
    }

    public int insert(Notification notification) {
        Objects.requireNonNull(notification, "notification");
        if (notification.notificationId() != null) {
            throw new IllegalArgumentException(
                    "notificationId must be null for a new notification");
        }
        String sql = "INSERT INTO Notifications "
                + "(userId,requestId,occurrenceId,title,message,notificationType,createdAt,isRead,readAt) "
                + "VALUES (?,?,?,?,?,?,?,?,?)";
        return insert(sql, p -> {
            p.setInt(1, notification.userId());
            nullableInt(p, 2, notification.requestId());
            nullableInt(p, 3, notification.occurrenceId());
            p.setString(4, notification.title());
            p.setString(5, notification.message());
            p.setString(6, notification.notificationType());
            p.setObject(7, notification.createdAt());
            p.setBoolean(8, notification.isRead());
            nullableDateTime(p, 9, notification.readAt());
        });
    }

    public void markAsRead(int notificationId, LocalDateTime readAt) {
        Objects.requireNonNull(readAt, "readAt");
        String sql = "UPDATE Notifications SET isRead=1,readAt=? "
                + "WHERE notificationId=? AND isRead=0";
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setObject(1, readAt);
            p.setInt(2, notificationId);
            if (p.executeUpdate() != 1) {
                throw new SQLException("Notification " + notificationId
                        + " does not exist or is already read");
            }
        } catch (SQLException e) {
            throw failure("mark notification as read", e);
        }
    }

    private List<Notification> queryByRecipient(String operation, String sql, int recipientUserId) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, recipientUserId);
            try (ResultSet r = p.executeQuery()) {
                List<Notification> notifications = new ArrayList<>();
                while (r.next()) notifications.add(map(r));
                return List.copyOf(notifications);
            }
        } catch (SQLException e) {
            throw failure(operation, e);
        }
    }

    private static Notification map(ResultSet r) {
        try {
            int notificationId = requiredInt(r, "notificationId");
            int userId = requiredInt(r, "userId");
            int requestIdValue = r.getInt("requestId");
            Integer requestId = r.wasNull() ? null : requestIdValue;
            int occurrenceIdValue = r.getInt("occurrenceId");
            Integer occurrenceId = r.wasNull() ? null : occurrenceIdValue;
            LocalDateTime createdAt = r.getObject("createdAt", LocalDateTime.class);
            if (createdAt == null) throw new SQLException("Notifications.createdAt is NULL");
            boolean isRead = r.getBoolean("isRead");
            if (r.wasNull()) throw new SQLException("Notifications.isRead is NULL");
            LocalDateTime readAt = r.getObject("readAt", LocalDateTime.class);
            return new Notification(notificationId, userId, r.getString("title"),
                    r.getString("message"), r.getString("notificationType"), requestId,
                    occurrenceId, createdAt, isRead, readAt);
        } catch (SQLException e) {
            throw failure("map notification", e);
        }
    }

    private static int requiredInt(ResultSet r, String column) throws SQLException {
        int value = r.getInt(column);
        if (r.wasNull()) throw new SQLException("Notifications." + column + " is NULL");
        return value;
    }
    private static void nullableDateTime(PreparedStatement p, int index, LocalDateTime value)
            throws SQLException {
        if (value == null) p.setNull(index, Types.TIMESTAMP);
        else p.setObject(index, value);
    }
}
