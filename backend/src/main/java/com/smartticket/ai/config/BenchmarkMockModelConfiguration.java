package com.smartticket.ai.config;

import com.smartticket.ai.mock.MockChatModel;
import com.smartticket.ai.mock.MockEmbeddingModel;
import com.smartticket.ai.mock.MockStreamingChatModel;
import com.smartticket.ai.mock.MockModelFaultRegistry;
import com.smartticket.factory.AiModelFactory;
import com.smartticket.properties.BenchmarkMockProperties;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

/**
 * benchmark profile 只替换模型调用，MySQL/Redis/PgVector/ES 仍走独立测试资源，
 * 因此压测测到的是应用自身链路而非第三方模型网络波动。
 */
@Configuration
@Profile("benchmark")
@ConditionalOnProperty(prefix = "benchmark.mock", name = "enabled", havingValue = "true")
public class BenchmarkMockModelConfiguration {

    @Bean
    @Primary
    StreamingChatModel benchmarkStreamingChatModel(MockModelFaultRegistry faultRegistry) {
        return new MockStreamingChatModel(AiModelFactory.DEFAULT_MODEL_ID, faultRegistry);
    }

    @Bean
    @Primary
    ChatModel benchmarkChatModel(BenchmarkMockProperties properties) {
        return new MockChatModel(properties);
    }

    @Bean
    @Primary
    EmbeddingModel benchmarkEmbeddingModel(BenchmarkMockProperties properties) {
        return new MockEmbeddingModel(properties);
    }
}
