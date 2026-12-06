package com.garagemate.api.domain.notification;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    /** Paginated, newest-first — mirrors .sort({ createdAt:-1 }).skip().limit() */
    Page<Notification> findByRecipientIdOrderByCreatedAtDesc(Long recipientId, Pageable pageable);

    /** Unread count — mirrors countDocuments({ recipient, isRead: false }) */
    long countByRecipientIdAndIsReadFalse(Long recipientId);

    /** Single notification with ownership check — recipient isolation */
    Optional<Notification> findByIdAndRecipientId(Long id, Long recipientId);

    /** Mark all unread notifications for a recipient as read */
    @Modifying
    @Query("UPDATE Notification n SET n.isRead = true " +
           "WHERE n.recipient.id = :recipientId AND n.isRead = false")
    void markAllAsRead(@Param("recipientId") Long recipientId);

    /** Total count for pagination */
    long countByRecipientId(Long recipientId);
}
