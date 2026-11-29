package com.techindna.relay.repository;

import com.techindna.relay.repository.model.JEventLog;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EventLogRepository extends JpaRepository<JEventLog, UUID> {

    Page<JEventLog> findByHostId(UUID hostId, Pageable pageable);

    Optional<JEventLog> findByIdAndHostId(UUID id, UUID hostId);
}
