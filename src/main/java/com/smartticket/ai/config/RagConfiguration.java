package com.smartticket.ai.config;

import com.smartticket.properties.EmbeddingStoreProperties;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.cohere.CohereScoringModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.input.Prompt;
import dev.langchain4j.model.input.PromptTemplate;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.scoring.ScoringModel;
import dev.langchain4j.rag.DefaultRetrievalAugmentor;
import dev.langchain4j.rag.RetrievalAugmentor;
import dev.langchain4j.rag.content.aggregator.ContentAggregator;
import dev.langchain4j.rag.content.aggregator.ReRankingContentAggregator;
import dev.langchain4j.rag.content.injector.ContentInjector;
import dev.langchain4j.rag.content.injector.DefaultContentInjector;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.content.retriever.EmbeddingStoreContentRetriever;
import dev.langchain4j.rag.content.retriever.WebSearchContentRetriever;
import dev.langchain4j.rag.query.Query;
import dev.langchain4j.rag.query.router.DefaultQueryRouter;
import dev.langchain4j.rag.query.router.LanguageModelQueryRouter;
import dev.langchain4j.rag.query.router.QueryRouter;
import dev.langchain4j.rag.query.transformer.CompressingQueryTransformer;
import dev.langchain4j.store.embedding.pgvector.PgVectorEmbeddingStore;
import dev.langchain4j.web.search.searchapi.SearchApiWebSearchEngine;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.*;

@Configuration
public class RagConfiguration {

    @Resource
    private EmbeddingModel embeddingModel;

    @Resource
    private EmbeddingStoreProperties storeProperties;
    @Autowired
    private OpenAiChatModel chatModel;

    @Bean
    public PgVectorEmbeddingStore pgVectorEmbeddingStore(){
        return PgVectorEmbeddingStore.builder()
                .host(storeProperties.getHost())
                .port(storeProperties.getPort())
                .database(storeProperties.getDatabase())
                .user(storeProperties.getUser())
                .password(storeProperties.getPassword())
                .dimension(storeProperties.getDimension())
                .table(storeProperties.getTable())
                .build();
    }

    @Bean
    public ContentRetriever contentRetriever(PgVectorEmbeddingStore embeddingStore) {
        return EmbeddingStoreContentRetriever.builder().embeddingModel(embeddingModel).embeddingStore(embeddingStore).minScore(0.8).maxResults(3).build();
    }

    @Bean
    public ContentRetriever webSearchContentRetriever() {
        SearchApiWebSearchEngine webSearchEngine = SearchApiWebSearchEngine.builder().apiKey("yK8AaDSyWpzSDzfAuTSE2m9a").engine("bing").build();
        return WebSearchContentRetriever.builder().webSearchEngine(webSearchEngine).build();
    }

/*    @Bean
    public ContentAggregator contentAggregator() {
        ScoringModel scoringModel = CohereScoringModel.builder()
                .apiKey("XVjCaEcaNkYhgDuqp5Ns8o2QbCjzlSY80ZRTW1we")
                .modelName("rerank-v3.5")
                .build();
        return ReRankingContentAggregator.builder()
                .scoringModel(scoringModel)
                .minScore(0.8)
                .build();
    }*/

    @Bean
    public QueryRouter queryRouter(ContentRetriever contentRetriever){
        Map<ContentRetriever, String> retrieverToDescription = new HashMap<>();
        retrieverToDescription.put(contentRetriever, "常熟理工学院（已更名苏州工学院）学生手册");
        LanguageModelQueryRouter  languageModelQueryRouter = new LanguageModelQueryRouter(chatModel, retrieverToDescription);
        QueryRouter queryRouter = new QueryRouter(){

            private final PromptTemplate PROMPT_TEMPLATE = PromptTemplate.from(
                    "下面的问题是否和常熟理工学院（已更名苏州工学院）学生手册有关？ " +
                            "只需要回答是或否。" +
                            "问题: {{it}}"
            );

            @Override
            public Collection<ContentRetriever> route(Query query) {
                Prompt prompt = PROMPT_TEMPLATE.apply(query.text());
                AiMessage aiMessage = chatModel.chat(prompt.toUserMessage()).aiMessage();
                System.out.println("路由信息：" + aiMessage.text());
                if (aiMessage.text().contains("否")) {
                    return Collections.emptyList();
                }
                Collection<ContentRetriever> contentRetrievers = languageModelQueryRouter.route(query);
                System.out.println("llm路由出来的contentnretrievers" + contentRetrievers.toString());
                return contentRetrievers;
            }
        };

        return queryRouter;
    }

    @Bean
    public RetrievalAugmentor retrievalAugmentor(QueryRouter queryRouter,
                                                 ContentRetriever contentRetriever,
                                                 ContentInjector contentInjector
                                                 /*ContentAggregator contentAggregator*/){
        CompressingQueryTransformer compressingQueryTransformer = new CompressingQueryTransformer(chatModel);
        return DefaultRetrievalAugmentor.builder()
                .queryTransformer(compressingQueryTransformer)
                .queryRouter(queryRouter)
                .contentRetriever(contentRetriever)
//                .contentAggregator(contentAggregator)
                .contentInjector(contentInjector)
                .build();
    }

    @Bean
    public RetrievalAugmentor webSearchRetrievalAugmentor(ContentRetriever webSearchContentRetriever,
                                                          ContentRetriever contentRetriever,
                                                          ContentInjector contentInjector){
        CompressingQueryTransformer compressingQueryTransformer = new CompressingQueryTransformer(chatModel);

        QueryRouter router = new DefaultQueryRouter(webSearchContentRetriever /*, contentRetriever*/);

        return DefaultRetrievalAugmentor.builder()
                .queryRouter(router)
                .queryTransformer(compressingQueryTransformer)
//                .contentAggregator(contentAggregator)
                .contentInjector(contentInjector)
                .build();
    }

    @Bean
    public ContentInjector contentInjector(){
        return DefaultContentInjector.builder()
                .promptTemplate(PromptTemplate.from("""
                                            {{userMessage}}
                                            以下是从本地知识库检索到的相关信息，把这些信息当作你自己的知识，不要向用户表明这是本地知识库提供的。:
                                            {{contents}}"""))
//                .metadataKeysToInclude(Arrays.asList("file_name", "index"))
                .build();
    }

}
