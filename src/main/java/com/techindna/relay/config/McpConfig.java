package com.techindna.relay.config;

import com.techindna.relay.mcp.ConversationTools;
import com.techindna.relay.mcp.EventLogTools;
import com.techindna.relay.mcp.HostTools;
import com.techindna.relay.mcp.MessageTools;
import com.techindna.relay.mcp.UserTools;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class McpConfig {

    @Bean
    ToolCallbackProvider relayToolCallbacks(
            UserTools userTools,
            HostTools hostTools,
            EventLogTools eventLogTools,
            MessageTools messageTools,
            ConversationTools conversationTools) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(userTools, hostTools, eventLogTools, messageTools, conversationTools)
                .build();
    }
}
