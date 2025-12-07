package com.smartticket.ai.service;

import dev.langchain4j.invocation.InvocationParameters;
import dev.langchain4j.service.MemoryId;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.spring.AiService;
import dev.langchain4j.service.spring.AiServiceWiringMode;
import reactor.core.publisher.Flux;

@AiService(wiringMode = AiServiceWiringMode.EXPLICIT,
        chatMemoryProvider = "chatMemoryProvider",
        chatModel = "openAiChatModel",
        streamingChatModel = "openAiStreamingChatModel",
        retrievalAugmentor = "webSearchRetrievalAugmentor",
        tools = "simpleTools")
public interface WebSearchAiService {

    @SystemMessage("你是一个企业的ai助手，用企业提供的知识库来帮助用户解决问题，如果用户的问题超出了所提供的知识库的范围，你用自己的知识回答，现在用户开启了联网搜索功能，你可以根据搜索结果回答。")
    Flux<String> chat(@MemoryId String memoryId, @UserMessage String userMessage, InvocationParameters invocationParameters);

}
