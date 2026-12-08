package com.techindna.relay.controller;

import com.techindna.relay.dto.ConversationMessageInput;
import com.techindna.relay.dto.PageResponse;
import com.techindna.relay.entity.Conversation;
import com.techindna.relay.entity.ConversationMessage;
import com.techindna.relay.service.ConversationService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/conversations")
public class ConversationController {

    private final ConversationService conversationService;

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public PageResponse<Conversation> listConversations(
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "desc") String order,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            Authentication authentication,
            HttpServletRequest request) {
        return conversationService.listConversations(search, order, page, size, authentication, request);
    }

    @GetMapping(value = "/{conversationId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public PageResponse<ConversationMessage> listConversationMessages(
            @PathVariable UUID conversationId,
            @RequestParam(defaultValue = "asc") String order,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            Authentication authentication,
            HttpServletRequest request) {
        return conversationService.listConversationMessages(
                conversationId, order, page, size, authentication, request);
    }

    @PostMapping(
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ConversationMessage createConversation(
            @RequestBody ConversationMessageInput input,
            Authentication authentication,
            HttpServletRequest request) {
        return conversationService.createConversation(input, authentication, request);
    }
}
