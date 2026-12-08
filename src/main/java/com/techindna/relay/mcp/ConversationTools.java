package com.techindna.relay.mcp;

import static com.techindna.relay.mcp.ToolSupport.NEWEST_FIRST;
import static com.techindna.relay.mcp.ToolSupport.PAGE;
import static com.techindna.relay.mcp.ToolSupport.SIZE;
import static com.techindna.relay.mcp.ToolSupport.call;
import static com.techindna.relay.mcp.ToolSupport.caller;
import static com.techindna.relay.mcp.ToolSupport.pageOf;
import static com.techindna.relay.mcp.ToolSupport.request;
import static com.techindna.relay.mcp.ToolSupport.sizeOf;

import com.techindna.relay.dto.PageResponse;
import com.techindna.relay.entity.Conversation;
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
}
