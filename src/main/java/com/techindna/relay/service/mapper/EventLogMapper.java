package com.techindna.relay.service.mapper;

import com.techindna.relay.dto.Meta;
import com.techindna.relay.dto.PageResponse;
import com.techindna.relay.entity.EventLog;
import com.techindna.relay.entity.EventLogDetails;
import com.techindna.relay.entity.HostDetails;
import com.techindna.relay.repository.model.JEventLog;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

@Component
public class EventLogMapper {

    public EventLog toDomain(JEventLog eventLog) {
        return new EventLog(
                eventLog.getId(),
                eventLog.getHost() == null ? null : eventLog.getHost().getId(),
                eventLog.getUserAgent(),
                eventLog.getSeverity(),
                eventLog.getDescription(),
                eventLog.getCreatedAt());
    }

    public EventLogDetails toDetails(JEventLog eventLog, HostDetails host) {
        return new EventLogDetails(
                eventLog.getId(),
                host,
                eventLog.getUserAgent(),
                eventLog.getSeverity(),
                eventLog.getDescription(),
                eventLog.getCreatedAt());
    }

    public PageResponse<EventLog> toPageResponse(Page<JEventLog> eventLogs, int page, int size) {
        List<EventLog> data = eventLogs.getContent().stream().map(this::toDomain).toList();

        return new PageResponse<>(
                data.isEmpty() ? null : data,
                new Meta(page, size, eventLogs.getTotalElements())
        );
    }
}
