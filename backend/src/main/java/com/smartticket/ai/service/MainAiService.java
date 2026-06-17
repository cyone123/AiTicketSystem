package com.smartticket.ai.service;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.rag.RetrievalAugmentor;
import reactor.core.publisher.Flux;

import java.util.List;

public interface MainAiService {

    Flux<String> chat(String memoryId, String userMessage, String systemPrompt,
                       String modelId, RetrievalAugmentor retrievalAugmentor);

    List<ChatMessage> getAndAddChatMessages(String memoryId, String userMessage, String systemPrompt);

    ChatMessage getRetrieverAugmentMessage(String memoryId, UserMessage inputMessage,
                                           List<ChatMessage> messages, RetrievalAugmentor retrievalAugmentor);
}
