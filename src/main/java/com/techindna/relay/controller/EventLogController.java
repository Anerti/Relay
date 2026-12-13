package com.techindna.relay.controller;

import com.techindna.relay.controller.dto.PageResponse;
import com.techindna.relay.entity.EventLog;
import com.techindna.relay.entity.EventLogDetails;
import com.techindna.relay.service.EventLogService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/users/{userId}/hosts/{hostId}/logs")
public class EventLogController {

    private final EventLogService eventLogService;

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public PageResponse<EventLog> listEventLogs(
            @PathVariable UUID userId,
            @PathVariable UUID hostId,
            @RequestParam(defaultValue = "desc") String order,
            @RequestParam(defaultValue = "${app.pagination.default-page}") int page,
            @RequestParam(defaultValue = "${app.pagination.default-size}") int size,
            Authentication authentication,
            HttpServletRequest request) {
        return eventLogService.listEventLogs(
                userId, hostId, order, page, size, authentication, request);
    }

    @GetMapping(value = "/{logId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public EventLogDetails getEventLog(
            @PathVariable UUID userId,
            @PathVariable UUID hostId,
            @PathVariable UUID logId,
            Authentication authentication,
            HttpServletRequest request) {
        return eventLogService.getEventLog(userId, hostId, logId, authentication, request);
    }
}
