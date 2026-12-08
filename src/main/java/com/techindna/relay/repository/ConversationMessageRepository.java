package com.techindna.relay.repository;

import com.techindna.relay.repository.model.JConversationMessage;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ConversationMessageRepository extends JpaRepository<JConversationMessage, UUID> {

    Page<JConversationMessage> findByConversationIdAndDeletedAtIsNull(
            UUID conversationId, Pageable pageable);
}
