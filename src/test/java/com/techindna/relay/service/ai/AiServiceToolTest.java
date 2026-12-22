package com.techindna.relay.service.ai;

import static com.techindna.relay.service.ai.AiSystemPrompt.DIRECT_REPLY_PROMPT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

import com.techindna.relay.config.TestcontainersConfig;
import com.techindna.relay.service.dto.Turn;
import com.techindna.relay.service.enums.Issuer;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@SpringBootTest
class AiServiceToolTest extends TestcontainersConfig {

    @Autowired private AiService aiService;

    @MockitoSpyBean private ChatModel chatModel;

    @Test
    void conversationReplyAttachesTheRelayTools() {
        aiService.generateReply(List.of(new Turn(Issuer.USER, "Which hosts accessed my account?")));

        assertThat(attachedTools())
                .containsExactlyInAnyOrder(
                        "listUsers",
                        "getUser",
                        "updateUser",
                        "listHosts",
                        "updateHostStatus",
                        "listEventLogs",
                        "getEventLog",
                        "listMessages",
                        "sendMessage",
                        "deleteMessage",
                        "listConversations",
                        "listConversationMessages",
                        "renameConversation",
                        "deleteConversation",
                        "deleteConversationMessage");
    }

    @Test
    void directReplyAttachesNoTools() {
        aiService.generateDirectReply(List.of(new Turn(Issuer.USER, "Are you free on Friday?")));

        assertThat(attachedTools()).isEmpty();
    }

    @Test
    void directReplyUsesTheDirectReplyPrompt() {
        aiService.generateDirectReply(List.of(new Turn(Issuer.USER, "Are you free on Friday?")));

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(prompt.capture());
        assertThat(prompt.getValue().getInstructions().getFirst().getMessageType())
                .isEqualTo(MessageType.SYSTEM);
        assertThat(prompt.getValue().getInstructions().getFirst().getText())
                .isEqualTo(DIRECT_REPLY_PROMPT);
    }

    @Test
    void titleAttachesNoTools() {
        aiService.generateTitle("Three days in Lisbon");

        assertThat(attachedTools()).isEmpty();
    }

    private List<String> attachedTools() {
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(prompt.capture());
        List<ToolCallback> tools =
                ((ToolCallingChatOptions) prompt.getValue().getOptions()).getToolCallbacks();

        return tools == null
                ? List.of()
                : tools.stream().map(tool -> tool.getToolDefinition().name()).toList();
    }
}
