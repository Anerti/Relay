package com.techindna.relay.repository;

import com.techindna.relay.repository.model.JConversation;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ConversationRepository extends JpaRepository<JConversation, UUID> {}
