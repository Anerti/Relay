package com.techindna.relay.mcp;

import static com.techindna.relay.mcp.ToolSupport.ACCOUNT;
import static com.techindna.relay.mcp.ToolSupport.HOST;
import static com.techindna.relay.mcp.ToolSupport.NEWEST_FIRST;
import static com.techindna.relay.mcp.ToolSupport.PAGE;
import static com.techindna.relay.mcp.ToolSupport.SIZE;
import static com.techindna.relay.mcp.ToolSupport.accountOf;
import static com.techindna.relay.mcp.ToolSupport.call;
import static com.techindna.relay.mcp.ToolSupport.caller;
import static com.techindna.relay.mcp.ToolSupport.pageOf;
import static com.techindna.relay.mcp.ToolSupport.request;
import static com.techindna.relay.mcp.ToolSupport.sizeOf;
import static com.techindna.relay.mcp.ToolSupport.uuidOf;

import com.techindna.relay.dto.PageResponse;
import com.techindna.relay.entity.EventLog;
import com.techindna.relay.entity.EventLogDetails;
import com.techindna.relay.service.EventLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class EventLogTools {

    private final EventLogService eventLogService;

    @Tool(description = "List the event logs (sign-ins, changes, blocked attempts) of a host.")
    public PageResponse<EventLog> listEventLogs(
            @ToolParam(required = false, description = ACCOUNT) String userId,
            @ToolParam(description = HOST) String hostId,
            @ToolParam(required = false, description = NEWEST_FIRST) String order,
            @ToolParam(required = false, description = PAGE) Integer page,
            @ToolParam(required = false, description = SIZE) Integer size) {
        return call(() ->
                eventLogService.listEventLogs(
                        accountOf(userId),
                        uuidOf("hostId", hostId),
                        order,
                        pageOf(page),
                        sizeOf(size),
                        caller(),
                        request()));
    }

    @Tool(description = "Get one event log with its host and the host's IP geolocation.")
    public EventLogDetails getEventLog(
            @ToolParam(required = false, description = ACCOUNT) String userId,
            @ToolParam(description = HOST) String hostId,
            @ToolParam(description = "Id of the event log, from listEventLogs") String logId) {
        return call(() ->
                eventLogService.getEventLog(
                        accountOf(userId),
                        uuidOf("hostId", hostId),
                        uuidOf("logId", logId),
                        caller(),
                        request()));
    }
}
