package com.techindna.relay.config;

import jakarta.annotation.PostConstruct;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.model.openai.autoconfigure.AbstractOpenAiProperties;
import org.springframework.ai.model.openai.autoconfigure.OpenAiAutoConfigurationUtil;
import org.springframework.ai.model.openai.autoconfigure.OpenAiAutoConfigurationUtil.ResolvedConnectionProperties;
import org.springframework.ai.model.openai.autoconfigure.OpenAiCommonProperties;
import org.springframework.ai.model.openai.autoconfigure.OpenAiConnectionDetails;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@RequiredArgsConstructor
public class AiConfig {

    private static final String HTTPS = "https://";

    private final OpenAiConnectionDetails connectionDetails;
    private final OpenAiCommonProperties commonProperties;
    private final List<AbstractOpenAiProperties> modelProperties;

    @Value("${app.ai.history-size}")
    private int historySize;

    @Bean
    ChatClient chatClient(ChatClient.Builder chatClientBuilder) {
        return chatClientBuilder.build();
    }

    @PostConstruct
    void validateSettings() {
        if (historySize < 1) {
            throw new IllegalStateException("app.ai.history-size must be at least 1");
        }
        for (AbstractOpenAiProperties model : modelProperties) {
            requireHttpsForApiKey(
                    OpenAiAutoConfigurationUtil.resolveCommonProperties(
                            connectionDetails, commonProperties, model));
        }
    }

    private static void requireHttpsForApiKey(ResolvedConnectionProperties connection) {
        String baseUrl = connection.getBaseUrl();
        String apiKey = connection.getApiKey();

        if (baseUrl == null || apiKey == null) {
            throw new IllegalStateException(
                    "spring.ai.openai.base-url and spring.ai.openai.api-key must be set, the key empty when none is needed");
        }
        if (!apiKey.isBlank() && !baseUrl.startsWith(HTTPS)) {
            throw new IllegalStateException("spring.ai.openai.api-key is only sent over https");
        }
    }
}
