package com.techindna.relay.repository;

import com.techindna.relay.repository.model.JMessage;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MessageRepository extends JpaRepository<JMessage, UUID> {

    @Query(
            """
            SELECT m FROM JMessage m
            WHERE m.deletedAt IS NULL
              AND ((m.senderId = :callerId AND m.receiver.id = :userId)
                   OR (m.senderId = :userId AND m.receiver.id = :callerId))
            """)
    Page<JMessage> findConversation(
            @Param("callerId") UUID callerId, @Param("userId") UUID userId, Pageable pageable);

    @Query(
            """
            SELECT m FROM JMessage m
            WHERE m.id = :messageId
              AND m.receiver.id = :receiverId
              AND m.senderId IS NOT NULL
              AND m.senderId <> :receiverId
              AND m.deletedAt IS NULL
            """)
    Optional<JMessage> findReceivedMessage(
            @Param("messageId") UUID messageId, @Param("receiverId") UUID receiverId);

    Optional<JMessage> findByIdAndSenderIdAndDeletedAtIsNull(UUID id, UUID senderId);

    @Modifying
    @Query(
            """
            UPDATE JMessage m SET m.deletedAt = :deletedAt
            WHERE m.id = :id AND m.senderId = :senderId AND m.deletedAt IS NULL
            """)
    int softDelete(
            @Param("id") UUID id,
            @Param("senderId") UUID senderId,
            @Param("deletedAt") Instant deletedAt);
}
