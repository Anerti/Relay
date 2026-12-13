package com.techindna.relay.service.ai;

import com.techindna.relay.service.dto.Turn;
import com.techindna.relay.service.enums.Issuer;
import java.util.ArrayList;
import java.util.List;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Component;

@Component
public class AiMessageMapper {

    public List<Message> toAiMessages(List<Turn> turns) {
        List<Message> messages = new ArrayList<>();
        for (Turn turn : turns) {
            messages.add(toAiMessage(turn));
        }
        return messages;
    }

    public Message toAiMessage(Turn turn) {
        if (turn.issuer() == Issuer.ASSISTANT) {
            return new AssistantMessage(turn.content());
        }
        return new UserMessage(turn.content());
    }
}
