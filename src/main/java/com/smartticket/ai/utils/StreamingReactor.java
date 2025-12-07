package com.smartticket.ai.utils;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import dev.langchain4j.model.output.TokenUsage;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;

import java.util.List;

public final class StreamingReactor {

    public static Flux<String> flex (StreamingChatModel model, List<ChatMessage> messages) {
        return Flux.create( sink -> model.chat(messages, new MyStreamingResponseHandler(sink)));
    }

    private static class  MyStreamingResponseHandler implements StreamingChatResponseHandler {

        private final FluxSink<String> sink;
//        private final StringBuilder content = new StringBuilder();

        MyStreamingResponseHandler (FluxSink<String> sink) {
            this.sink = sink;
            sink.onCancel(this::cleanUp);
            sink.onDispose(this::cleanUp);
        }

        @Override
        public void onPartialResponse(String partialResponse) {
//            content.append(partialResponse);
            sink.next(partialResponse);
        }

        @Override
        public void onCompleteResponse(ChatResponse completeResponse) {
            TokenUsage tokenUsage = completeResponse.metadata().tokenUsage();
            if (tokenUsage != null) {
                sink.next("__TOKEN_USAGE__" + tokenUsage.totalTokenCount());
            }
            sink.complete();
        }

        @Override
        public void onError(Throwable error) {

        }

        public void cleanUp(){

        }
    }
}
