package com.techindna.relay.mcp;

import static com.techindna.relay.mcp.ToolSupport.ACCOUNT;
import static com.techindna.relay.mcp.ToolSupport.OLDEST_FIRST;
import static com.techindna.relay.mcp.ToolSupport.OWN_ACCOUNT;
import static com.techindna.relay.mcp.ToolSupport.PAGE;
import static com.techindna.relay.mcp.ToolSupport.SIZE;
import static com.techindna.relay.mcp.ToolSupport.accountOf;
import static com.techindna.relay.mcp.ToolSupport.call;
import static com.techindna.relay.mcp.ToolSupport.caller;
import static com.techindna.relay.mcp.ToolSupport.request;

import com.techindna.relay.dto.PageResponse;
import com.techindna.relay.dto.UpdateUserInput;
import com.techindna.relay.entity.User;
import com.techindna.relay.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class UserTools {

    private final UserService userService;
    private final PaginationDefaults paginationDefaults;

    @Tool(
            description =
                    "List Relay accounts of one role, sorted by creation date. Superusers only.")
    public PageResponse<User> listUsers(
            @ToolParam(
                            required = false,
                            description =
                                    "Text searched in username, first name, last name and email")
                    String search,
            @ToolParam(required = false, description = "guest (default) or superuser") String role,
            @ToolParam(required = false, description = OLDEST_FIRST) String order,
            @ToolParam(required = false, description = PAGE) Integer page,
            @ToolParam(required = false, description = SIZE) Integer size) {
        return call(() ->
                userService.listUsers(
                        search,
                        order,
                        role,
                        paginationDefaults.pageOf(page),
                        paginationDefaults.sizeOf(size),
                        caller()));
    }

    @Tool(
            description =
                    "Get the profile (username, names, email, role, status) of a Relay account,"
                            + " by default the caller's own.")
    public User getUser(@ToolParam(required = false, description = ACCOUNT) String userId) {
        return call(() -> userService.getUser(accountOf(userId), caller()));
    }

    @Tool(
            description =
                    "Change the username, first name or last name of the caller's own account."
                            + " Omitted fields stay unchanged.")
    public User updateUser(
            @ToolParam(required = false, description = OWN_ACCOUNT) String userId,
            @ToolParam(required = false, description = "New username") String username,
            @ToolParam(required = false, description = "New first name") String firstName,
            @ToolParam(required = false, description = "New last name") String lastName) {
        return call(() ->
                userService.updateUser(
                        accountOf(userId),
                        new UpdateUserInput(username, firstName, lastName),
                        caller(),
                        request()));
    }
}
