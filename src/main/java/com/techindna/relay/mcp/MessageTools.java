package com.techindna.relay.mcp;

import static com.techindna.relay.mcp.ToolSupport.ACCOUNT;
import static com.techindna.relay.mcp.ToolSupport.OLDEST_FIRST;
import static com.techindna.relay.mcp.ToolSupport.PAGE;
import static com.techindna.relay.mcp.ToolSupport.SIZE;
import static com.techindna.relay.mcp.ToolSupport.accountOf;
import static com.techindna.relay.mcp.ToolSupport.call;
import static com.techindna.relay.mcp.ToolSupport.caller;
import static com.techindna.relay.mcp.ToolSupport.request;
import static com.techindna.relay.mcp.ToolSupport.uuidOf;

import com.techindna.relay.controller.dto.PageResponse;
import com.techindna.relay.controller.dto.SendMessageInput;
import com.techindna.relay.entity.Message;
import com.techindna.relay.service.MessageService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class MessageTools {

    private final ObjectProvider<MessageService> messageService;
    private final PaginationDefaults paginationDefaults;

    @Tool(
            description =
                    "List the direct messages an account exchanged with another user,"
                            + " by default the caller's own account.")
    public PageResponse<Message> listMessages(
            @ToolParam(required = false, description = ACCOUNT) String callerId,
            @ToolParam(description = "Id of the other user in the conversation, not the account")
                    String userId,
            @ToolParam(required = false, description = OLDEST_FIRST) String order,
            @ToolParam(required = false, description = PAGE) Integer page,
            @ToolParam(required = false, description = SIZE) Integer size) {
        return call(() ->
                messageService
                        .getObject()
                        .listMessages(
                                accountOf("callerId", callerId),
                                uuidOf("userId", userId),
                                order,
                                paginationDefaults.pageOf(page),
                                paginationDefaults.sizeOf(size),
                                caller(),
                                request()));
    }

    @Tool(description = "Send a direct message from the caller to another user.")
    public Message sendMessage(
            @ToolParam(description = "Id of the user who receives the message") String userId,
            @ToolParam(description = "Text of the message, at most 4000 characters")
                    String content) {
        return call(() ->
                messageService
                        .getObject()
                        .sendMessage(
                                uuidOf("userId", userId),
                                new SendMessageInput(content),
                                caller(),
                                request()));
    }

    @Tool(description = "Delete a direct message the caller sent.")
    public String deleteMessage(
            @ToolParam(description = "Id of the message the caller sent, from listMessages")
                    String messageId) {
        return call(() -> {
            messageService
                    .getObject()
                    .deleteMessage(uuidOf("messageId", messageId), caller(), request());
            return "Message deleted";
        });
    }
}
