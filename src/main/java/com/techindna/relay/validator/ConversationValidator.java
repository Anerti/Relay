package com.techindna.relay.validator;

import com.techindna.relay.controller.dto.ConversationInput;
import com.techindna.relay.controller.dto.ConversationMessageInput;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ConversationValidator {

    private final DataValidator dataValidator;

    public void validatePrompt(ConversationMessageInput input) {
        dataValidator.checkNullData("content", input.content());
        dataValidator.checkStringLength("content", input.content(), 4000);
        dataValidator.checkValidText("content", input.content());
    }

    public void validateTitle(ConversationInput input) {
        dataValidator.checkNullData("title", input.title());
        dataValidator.checkStringLength("title", input.title(), 100);
        dataValidator.checkValidText("title", input.title());
    }
}
