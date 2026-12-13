package com.techindna.relay.mcp;

import static com.techindna.relay.mcp.ToolSupport.ACCOUNT;
import static com.techindna.relay.mcp.ToolSupport.NEWEST_FIRST;
import static com.techindna.relay.mcp.ToolSupport.OLDEST_FIRST;
import static com.techindna.relay.mcp.ToolSupport.PAGE;
import static com.techindna.relay.mcp.ToolSupport.SIZE;
import static com.techindna.relay.mcp.ToolSupport.accountOf;
import static com.techindna.relay.mcp.ToolSupport.call;
import static com.techindna.relay.mcp.ToolSupport.caller;
import static com.techindna.relay.mcp.ToolSupport.request;
import static com.techindna.relay.mcp.ToolSupport.uuidOf;

import com.techindna.relay.controller.dto.ConversationInput;
import com.techindna.relay.controller.dto.PageResponse;
import com.techindna.relay.entity.Conversation;
import com.techindna.relay.entity.ConversationMessage;
import com.techindna.relay.service.ConversationService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ConversationTools {

    private final ObjectProvider<ConversationService> conversationService;
    private final PaginationDefaults paginationDefaults;

    @Tool(
            description =
                    "List the AI conversations of an account, by default the caller's own,"
                            + " with their titles, newest first, optionally only those whose title contains a text.")
    public PageResponse<Conversation> listConversations(
            @ToolParam(required = false, description = ACCOUNT) String userId,
            @ToolParam(required = false, description = "Text searched in the conversation title")
                    String search,
            @ToolParam(required = false, description = NEWEST_FIRST) String order,
            @ToolParam(required = false, description = PAGE) Integer page,
            @ToolParam(required = false, description = SIZE) Integer size) {
        return call(() ->
                conversationService
                        .getObject()
                        .listConversations(
                                accountOf(userId),
                                search,
                                order,
                                paginationDefaults.pageOf(page),
                                paginationDefaults.sizeOf(size),
                                caller(),
                                request()));
    }

    @Tool(
            description =
                    "List the messages of one AI conversation of an account, by default the caller's own,"
                            + " both the prompts and the replies, oldest first.")
    public PageResponse<ConversationMessage> listConversationMessages(
            @ToolParam(required = false, description = ACCOUNT) String userId,
            @ToolParam(description = "Id of the conversation, from listConversations")
                    String conversationId,
            @ToolParam(required = false, description = OLDEST_FIRST) String order,
            @ToolParam(required = false, description = PAGE) Integer page,
            @ToolParam(required = false, description = SIZE) Integer size) {
        return call(() ->
                conversationService
                        .getObject()
                        .listConversationMessages(
                                accountOf(userId),
                                uuidOf("conversationId", conversationId),
                                order,
                                paginationDefaults.pageOf(page),
                                paginationDefaults.sizeOf(size),
                                caller(),
                                request()));
    }

    @Tool(description = "Rename one of the caller's own AI conversations.")
    public Conversation renameConversation(
            @ToolParam(description = "Id of the caller's conversation, from listConversations")
                    String conversationId,
            @ToolParam(description = "New title, at most 100 characters") String title) {
        return call(() ->
                conversationService
                        .getObject()
                        .renameConversation(
                                uuidOf("conversationId", conversationId),
                                new ConversationInput(title),
                                caller(),
                                request()));
    }

    @Tool(
            description =
                    "Permanently delete one of the caller's own AI conversations with all its"
                            + " messages.")
    public String deleteConversation(
            @ToolParam(description = "Id of the caller's conversation, from listConversations")
                    String conversationId) {
        return call(() -> {
            conversationService
                    .getObject()
                    .deleteConversation(
                            uuidOf("conversationId", conversationId), caller(), request());
            return "Conversation deleted";
        });
    }

    @Tool(
            description =
                    "Delete one message, prompt or reply, of one of the caller's own AI"
                            + " conversations.")
    public String deleteConversationMessage(
            @ToolParam(description = "Id of the caller's conversation, from listConversations")
                    String conversationId,
            @ToolParam(
                            description =
                                    "Id of the conversation message to delete, from"
                                            + " listConversationMessages")
                    String messageId) {
        return call(() -> {
            conversationService
                    .getObject()
                    .deleteConversationMessage(
                            uuidOf("conversationId", conversationId),
                            uuidOf("messageId", messageId),
                            caller(),
                            request());
            return "Conversation message deleted";
        });
    }
}
