package com.techindna.relay.mcp;

import static com.techindna.relay.mcp.ToolSupport.NEWEST_FIRST;
import static com.techindna.relay.mcp.ToolSupport.OLDEST_FIRST;
import static com.techindna.relay.mcp.ToolSupport.PAGE;
import static com.techindna.relay.mcp.ToolSupport.SIZE;
import static com.techindna.relay.mcp.ToolSupport.call;
import static com.techindna.relay.mcp.ToolSupport.caller;
import static com.techindna.relay.mcp.ToolSupport.pageOf;
import static com.techindna.relay.mcp.ToolSupport.request;
import static com.techindna.relay.mcp.ToolSupport.sizeOf;
import static com.techindna.relay.mcp.ToolSupport.uuidOf;

import com.techindna.relay.dto.PageResponse;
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

    @Tool(description = "List the caller's own AI conversations with their titles, newest first,"
            + " optionally only those whose title contains a text.")
    public PageResponse<Conversation> listConversations(
            @ToolParam(required = false, description = "Text searched in the conversation title") String search,
            @ToolParam(required = false, description = NEWEST_FIRST) String order,
            @ToolParam(required = false, description = PAGE) Integer page,
            @ToolParam(required = false, description = SIZE) Integer size) {
        return call(() -> conversationService.getObject().listConversations(
                search, order, pageOf(page), sizeOf(size), caller(), request()));
    }

    @Tool(description = "List the messages of one of the caller's own AI conversations,"
            + " both the caller's prompts and the replies, oldest first.")
    public PageResponse<ConversationMessage> listConversationMessages(
            @ToolParam(description = "Id of the conversation, from listConversations") String conversationId,
            @ToolParam(required = false, description = OLDEST_FIRST) String order,
            @ToolParam(required = false, description = PAGE) Integer page,
            @ToolParam(required = false, description = SIZE) Integer size) {
        return call(() -> conversationService.getObject().listConversationMessages(
                uuidOf("conversationId", conversationId), order, pageOf(page), sizeOf(size), caller(), request()));
    }
}
