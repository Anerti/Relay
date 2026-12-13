package com.techindna.relay.mcp;

import static com.techindna.relay.mcp.ToolSupport.ACCOUNT;
import static com.techindna.relay.mcp.ToolSupport.HOST;
import static com.techindna.relay.mcp.ToolSupport.NEWEST_FIRST;
import static com.techindna.relay.mcp.ToolSupport.PAGE;
import static com.techindna.relay.mcp.ToolSupport.SIZE;
import static com.techindna.relay.mcp.ToolSupport.accountOf;
import static com.techindna.relay.mcp.ToolSupport.call;
import static com.techindna.relay.mcp.ToolSupport.caller;
import static com.techindna.relay.mcp.ToolSupport.request;
import static com.techindna.relay.mcp.ToolSupport.uuidOf;

import com.techindna.relay.controller.dto.PageResponse;
import com.techindna.relay.controller.dto.UpdateHostInput;
import com.techindna.relay.entity.Host;
import com.techindna.relay.service.HostService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class HostTools {

    private final HostService hostService;
    private final PaginationDefaults paginationDefaults;

    @Tool(
            description =
                    "List the hosts (IP addresses) that accessed an account, by default the caller's own,"
                            + " with their ban status.")
    public PageResponse<Host> listHosts(
            @ToolParam(required = false, description = ACCOUNT) String userId,
            @ToolParam(required = false, description = NEWEST_FIRST) String order,
            @ToolParam(required = false, description = PAGE) Integer page,
            @ToolParam(required = false, description = SIZE) Integer size) {
        return call(() ->
                hostService.listHosts(
                        accountOf(userId),
                        order,
                        paginationDefaults.pageOf(page),
                        paginationDefaults.sizeOf(size),
                        caller()));
    }

    @Tool(description = "Ban a host from an account or authorize it again.")
    public Host updateHostStatus(
            @ToolParam(required = false, description = ACCOUNT) String userId,
            @ToolParam(description = HOST) String hostId,
            @ToolParam(description = "authorized or banned") String status) {
        return call(() ->
                hostService.updateHostStatus(
                        accountOf(userId),
                        uuidOf("hostId", hostId),
                        new UpdateHostInput(status),
                        caller(),
                        request()));
    }
}
