package com.techindna.relay.controller;

import com.techindna.relay.controller.dto.ConversationInput;
import com.techindna.relay.controller.dto.ConversationMessageInput;
import com.techindna.relay.controller.dto.PageResponse;
import com.techindna.relay.entity.Conversation;
import com.techindna.relay.entity.ConversationMessage;
import com.techindna.relay.service.ConversationService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/conversations")
@RequiredArgsConstructor
public class ConversationController {

    private final ConversationService conversationService;

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public PageResponse<Conversation> listConversations(
            @RequestParam(required = false) UUID userId,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "desc") String order,
            @RequestParam(defaultValue = "${app.pagination.default-page}") int page,
            @RequestParam(defaultValue = "${app.pagination.default-size}") int size,
            Authentication authentication,
            HttpServletRequest request) {
        return conversationService.listConversations(
                userId == null ? UUID.fromString(authentication.getName()) : userId,
                search,
                order,
                page,
                size,
                authentication,
                request);
    }

    @GetMapping(value = "/{conversationId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public PageResponse<ConversationMessage> listConversationMessages(
            @PathVariable UUID conversationId,
            @RequestParam(required = false) UUID userId,
            @RequestParam(defaultValue = "asc") String order,
            @RequestParam(defaultValue = "${app.pagination.default-page}") int page,
            @RequestParam(defaultValue = "${app.pagination.default-size}") int size,
            Authentication authentication,
            HttpServletRequest request) {
        return conversationService.listConversationMessages(
                userId == null ? UUID.fromString(authentication.getName()) : userId,
                conversationId,
                order,
                page,
                size,
                authentication,
                request);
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

    @PostMapping(
            value = "/{conversationId}",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ConversationMessage continueConversation(
            @PathVariable UUID conversationId,
            @RequestBody ConversationMessageInput input,
            Authentication authentication,
            HttpServletRequest request) {
        return conversationService.continueConversation(
                conversationId, input, authentication, request);
    }

    @PatchMapping(
            value = "/{conversationId}",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public Conversation renameConversation(
            @PathVariable UUID conversationId,
            @RequestBody ConversationInput input,
            Authentication authentication,
            HttpServletRequest request) {
        return conversationService.renameConversation(
                conversationId, input, authentication, request);
    }

    @DeleteMapping("/{conversationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteConversation(
            @PathVariable UUID conversationId,
            Authentication authentication,
            HttpServletRequest request) {
        conversationService.deleteConversation(conversationId, authentication, request);
    }

    @DeleteMapping("/{conversationId}/messages/{messageId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteConversationMessage(
            @PathVariable UUID conversationId,
            @PathVariable UUID messageId,
            Authentication authentication,
            HttpServletRequest request) {
        conversationService.deleteConversationMessage(
                conversationId, messageId, authentication, request);
    }
}
