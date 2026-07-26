package com.smartticket.ai.utils;

import com.smartticket.ai.metrics.ChatMetrics;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import dev.langchain4j.model.output.TokenUsage;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
public final class StreamingReactor {

    private StreamingReactor() {
    }

    /**
     * @param modelId 本次调用的模型标识，重试/降级会以新的 attempt 记入指标
     * @param metrics 本次对话的指标采集器，可为 null（不采集）
     */
    public static Flux<String> flex(StreamingChatModel model, List<ChatMessage> messages,
                                    String modelId, ChatMetrics metrics) {
        return Flux.create(sink -> {
            // 每次订阅（含重试重订阅）都是一次真实的模型调用
            if (metrics != null) {
                metrics.onModelAttempt(modelId);
            }
            model.chat(messages, new MyStreamingResponseHandler(sink, metrics));
        });
    }

    private static class MyStreamingResponseHandler implements StreamingChatResponseHandler {

        private final FluxSink<String> sink;
        private final ChatMetrics metrics;
        /** 是否已向下游输出过 token——决定错误是否可安全重试/降级 */
        private final AtomicBoolean started = new AtomicBoolean(false);

        MyStreamingResponseHandler(FluxSink<String> sink, ChatMetrics metrics) {
            this.sink = sink;
            this.metrics = metrics;
        }

        @Override
        public void onPartialResponse(String partialResponse) {
            started.set(true);
            if (metrics != null) {
                metrics.onPartialResponse(partialResponse == null ? 0 : partialResponse.length());
            }
            sink.next(partialResponse);
        }

        @Override
        public void onCompleteResponse(ChatResponse completeResponse) {
            TokenUsage tokenUsage = completeResponse.metadata().tokenUsage();
            if (tokenUsage != null) {
                if (metrics != null) {
                    metrics.recordTokenUsage(tokenUsage.inputTokenCount(),
                            tokenUsage.outputTokenCount(), tokenUsage.totalTokenCount());
                }
                sink.next("__TOKEN_USAGE__" + tokenUsage.totalTokenCount());
            }
            sink.complete();
        }

        @Override
        public void onError(Throwable error) {
            // 关键修复：原实现为空，错误不传播 -> Flux 永久挂起，熔断/重试无法触发。
            log.error("模型流式调用异常", error);
            if (started.get()) {
                // 已输出过内容，重试/降级会导致内容重复，包装为不可重试异常
                sink.error(new StreamAlreadyStartedException(error));
            } else {
                sink.error(error);
            }
        }
    }
}
