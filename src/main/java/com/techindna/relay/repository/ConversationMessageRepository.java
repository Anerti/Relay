package com.techindna.relay.repository;

import com.techindna.relay.repository.model.JConversationMessage;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ConversationMessageRepository extends JpaRepository<JConversationMessage, UUID> {

    Page<JConversationMessage> findByConversationIdAndDeletedAtIsNull(
            UUID conversationId, Pageable pageable);

    List<JConversationMessage> findByConversationIdAndDeletedAtIsNullOrderByCreatedAtAscIdAsc(
            UUID conversationId);

    @Modifying
    @Query(
            """
            UPDATE JConversationMessage m SET m.deletedAt = :deletedAt
            WHERE m.id = :id
              AND m.conversation.id = :conversationId
              AND m.conversation.user.id = :userId
              AND m.deletedAt IS NULL
            """)
    int softDelete(
            @Param("id") UUID id,
            @Param("conversationId") UUID conversationId,
            @Param("userId") UUID userId,
            @Param("deletedAt") Instant deletedAt);
}
