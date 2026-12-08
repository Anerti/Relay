package com.techindna.relay.repository;

import com.techindna.relay.repository.model.JConversation;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ConversationRepository extends JpaRepository<JConversation, UUID> {

    Optional<JConversation> findByIdAndUserId(UUID id, UUID userId);

    @Query(
            """
            SELECT c FROM JConversation c
            WHERE c.user.id = :userId
              AND (LOCATE(:search, LOWER(c.title)) > 0
                   OR :search IS NULL)
            """)
    Page<JConversation> findByUserIdAndSearch(
            @Param("userId") UUID userId, @Param("search") String search, Pageable pageable);
}
