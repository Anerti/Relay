package com.techindna.relay.service;

import com.techindna.relay.dto.PageResponse;
import com.techindna.relay.entity.EventLog;
import com.techindna.relay.entity.EventLogDetails;
import com.techindna.relay.entity.enums.EventLogSeverity;
import com.techindna.relay.exception.http.NotFoundException;
import com.techindna.relay.repository.EventLogRepository;
import com.techindna.relay.repository.HostRepository;
import com.techindna.relay.repository.UserRepository;
import com.techindna.relay.repository.model.JEventLog;
import com.techindna.relay.repository.model.JHost;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.security.RBACRules;
import com.techindna.relay.service.event.HostEventService;
import com.techindna.relay.service.mapper.EventLogMapper;
import com.techindna.relay.service.mapper.HostMapper;
import com.techindna.relay.validator.DataValidator;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class EventLogService {

    private final EventLogRepository eventLogRepository;
    private final HostRepository hostRepository;
    private final UserRepository userRepository;
    private final DataValidator dataValidator;
    private final EventLogMapper eventLogMapper;
    private final HostMapper hostMapper;
    private final HostEventService hostEventService;
    private final GeoIpService geoIpService;

    @Transactional
    public PageResponse<EventLog> listEventLogs(UUID userId, UUID hostId, String order, int page, int size,
            Authentication authentication, HttpServletRequest request) {
        dataValidator.validatePagination(page, size);

        JUser caller = userRepository.findById(UUID.fromString(authentication.getName()))
                .orElseThrow(() -> new NotFoundException("User not found"));

        JUser user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("User not found"));

        RBACRules.authorize(RBACRules.roleOf(authentication), caller.getId(), user.getRole(), user.getId());

        JHost host = hostRepository.findByIdAndUserId(hostId, user.getId())
                .orElseThrow(() -> new NotFoundException("Host not found"));

        PageRequest pageable = PageRequest.of(
                page - 1,
                size,
                Sort.by(
                        "asc".equalsIgnoreCase(order) ?
                                Sort.Direction.ASC :
                                Sort.Direction.DESC,
                        "createdAt", "id"));

        PageResponse<EventLog> eventLogs =
                eventLogMapper.toPageResponse(eventLogRepository.findByHostId(host.getId(), pageable), page, size);

        hostEventService.logEvent(
                hostEventService.recordHost(caller, request),
                EventLogSeverity.INFO,
                "[HOST]: Event logs read for " + host.getIpAddress().getHostAddress(),
                request);

        return eventLogs;
    }

    @Transactional
    public EventLogDetails getEventLog(UUID userId, UUID hostId, UUID logId,
            Authentication authentication, HttpServletRequest request) {
        JUser caller = userRepository.findById(UUID.fromString(authentication.getName()))
                .orElseThrow(() -> new NotFoundException("User not found"));

        JUser user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("User not found"));

        RBACRules.authorize(RBACRules.roleOf(authentication), caller.getId(), user.getRole(), user.getId());

        JHost host = hostRepository.findByIdAndUserId(hostId, user.getId())
                .orElseThrow(() -> new NotFoundException("Host not found"));

        JEventLog eventLog = eventLogRepository.findByIdAndHostId(logId, host.getId())
                .orElseThrow(() -> new NotFoundException("Event log not found"));

        EventLogDetails details = eventLogMapper.toDetails(
                eventLog,
                hostMapper.toDetails(
                        host, geoIpService.lookup(host.getIpAddress().getHostAddress()))
        );

        hostEventService.logEvent(
                hostEventService.recordHost(caller, request),
                EventLogSeverity.INFO,
                "[HOST]: Event log " + eventLog.getId() + " read",
                request);

        return details;
    }
}
