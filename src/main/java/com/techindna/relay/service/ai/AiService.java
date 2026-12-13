package com.techindna.relay.service.ai;

import static com.techindna.relay.service.ai.AiSystemPrompt.AGENT_PROMPT;
import static com.techindna.relay.service.ai.AiSystemPrompt.DIRECT_REPLY_PROMPT;
import static com.techindna.relay.service.ai.AiSystemPrompt.REPLY_PROMPT;
import static com.techindna.relay.service.ai.AiSystemPrompt.SUMMARY_PREFIX;
import static com.techindna.relay.service.ai.AiSystemPrompt.SUMMARY_PROMPT;
import static com.techindna.relay.service.ai.AiSystemPrompt.TITLE_PROMPT;

import com.techindna.relay.exception.http.InternalServerErrorException;
import com.techindna.relay.service.dto.Turn;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.metadata.FinishReasonCategory;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.model.tool.ToolCallLimitExceededException;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AiService {

    private static final Logger log = LoggerFactory.getLogger(AiService.class);

    private static final String GENERATION_FAILED =
            "Failed to generate a reply, please try again later";
    private static final int MAX_TITLE_LENGTH = 100;
    private static final Pattern INVALID_CHARACTERS = Pattern.compile("[\\u0000\\uD800-\\uDFFF]");

    private final ChatClient chatClient;
    private final AiMessageMapper aiMessageMapper;
    private final ObjectProvider<ToolCallbackProvider> relayToolCallbacks;

    @Value("${app.ai.history-size}")
    private int historySize;

    public String generateTitle(String prompt) {
        return truncated(ask(TITLE_PROMPT, List.of(new UserMessage(prompt))), MAX_TITLE_LENGTH);
    }

    public String generateReply(List<Turn> history) {
        return reply(AGENT_PROMPT, history, relayToolCallbacks.getObject());
    }

    public String generateDirectReply(List<Turn> history) {
        return reply(DIRECT_REPLY_PROMPT, history);
    }

    private String reply(String systemPrompt, List<Turn> history, Object... tools) {
        int recentStart = Math.max(0, history.size() - historySize);
        List<Turn> older = history.subList(0, recentStart);
        List<Message> messages =
                aiMessageMapper.toAiMessages(history.subList(recentStart, history.size()));

        if (!older.isEmpty()) {
            messages.addFirst(summaryOf(older));
        }
        return ask(systemPrompt, messages, tools);
    }

    private Message summaryOf(List<Turn> turns) {
        List<Message> messages = aiMessageMapper.toAiMessages(turns);
        messages.add(new UserMessage(SUMMARY_PROMPT));
        return new UserMessage(SUMMARY_PREFIX + ask(REPLY_PROMPT, messages));
    }

    private String ask(String systemPrompt, List<Message> messages, Object... tools) {
        try {
            Generation generation =
                    Objects.requireNonNull(
                                    chatClient
                                            .prompt()
                                            .system(systemPrompt)
                                            .messages(messages)
                                            .tools(tools)
                                            .call()
                                            .chatResponse())
                            .getResult();
            String answer = cleaned(generation.getOutput().getText());

            if (!answer.isEmpty() && isComplete(generation)) {
                return answer;
            }
        } catch (RuntimeException e) {
            log.warn("AI request failed: {}", e.getClass().getSimpleName());
        }
        throw new InternalServerErrorException(GENERATION_FAILED);
    }

    private static String cleaned(String text) {
        return text == null ? "" : INVALID_CHARACTERS.matcher(text).replaceAll("").strip();
    }

    private static boolean isComplete(Generation generation) {
        ChatGenerationMetadata metadata = generation.getMetadata();
        FinishReasonCategory finishReason = metadata.getFinishReasonCategory();
        return finishReason != FinishReasonCategory.TRUNCATED
                && finishReason != FinishReasonCategory.FILTERED
                && !ToolCallLimitExceededException.FINISH_REASON.equals(metadata.getFinishReason());
    }

    private static String truncated(String text, int maxLength) {
        return text.codePointCount(0, text.length()) > maxLength
                ? text.substring(0, text.offsetByCodePoints(0, maxLength)).strip()
                : text;
    }
}
