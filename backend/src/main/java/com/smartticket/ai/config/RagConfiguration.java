package com.smartticket.ai.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import com.smartticket.properties.EmbeddingStoreProperties;
import com.smartticket.ai.aggregator.ResilientContentAggregator;
import com.smartticket.ai.aggregator.RrfContentAggregator;
import com.smartticket.ai.elasticsearch.ElasticsearchChunkIndexService;
import com.smartticket.ai.retriever.ElasticsearchBm25ContentRetriever;
import com.smartticket.ai.retriever.LoggingContentRetriever;
import com.smartticket.ai.retriever.ReadyDocumentContentRetriever;
import com.smartticket.ai.trace.RagTraceCollector;
import com.smartticket.ai.trace.RagTraceContext;
import com.smartticket.constant.RagEvaluationConstants;
import com.smartticket.mapper.SourceDocumentMapper;
import com.smartticket.properties.HybridRetrievalProperties;
import com.smartticket.properties.RerankerProperties;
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
import dev.langchain4j.rag.query.router.QueryRouter;
import dev.langchain4j.rag.query.transformer.CompressingQueryTransformer;
import dev.langchain4j.store.embedding.pgvector.PgVectorEmbeddingStore;
import dev.langchain4j.web.search.searchapi.SearchApiWebSearchEngine;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.util.StringUtils;

import java.util.*;

@Slf4j
@Configuration
public class RagConfiguration {

    @Resource
    private EmbeddingModel embeddingModel;

    @Resource
    private EmbeddingStoreProperties storeProperties;
    @Resource
    private OpenAiChatModel chatModel;
    @Resource
    private HybridRetrievalProperties hybridRetrievalProperties;
    @Resource
    private RerankerProperties rerankerProperties;

    @Bean(name = "pgVectorDataSource", destroyMethod = "close")
    public PgVectorDataSourceHolder pgVectorDataSource() {
        HikariConfig config = new HikariConfig();
        config.setPoolName("pgvector-pool");
        config.setJdbcUrl("jdbc:postgresql://%s:%d/%s".formatted(
                storeProperties.getHost(),
                storeProperties.getPort(),
                storeProperties.getDatabase()
        ));
        config.setUsername(storeProperties.getUser());
        config.setPassword(storeProperties.getPassword());
        int maximumPoolSize = Math.max(1, storeProperties.getMaximumPoolSize());
        config.setMaximumPoolSize(maximumPoolSize);
        config.setMinimumIdle(Math.min(maximumPoolSize, Math.max(0, storeProperties.getMinimumIdle())));
        config.setConnectionTimeout(storeProperties.getConnectionTimeoutMs());
        config.setIdleTimeout(storeProperties.getIdleTimeoutMs());
        config.setMaxLifetime(storeProperties.getMaxLifetimeMs());
        config.setInitializationFailTimeout(-1);
        config.addDataSourceProperty("reWriteBatchedInserts", "true");
        return new PgVectorDataSourceHolder(new HikariDataSource(config));
    }

    @Bean
    public PgVectorEmbeddingStore pgVectorEmbeddingStore(
            @Qualifier("pgVectorDataSource") PgVectorDataSourceHolder pgVectorDataSource) {
        return PgVectorEmbeddingStore.datasourceBuilder()
                .datasource(pgVectorDataSource.dataSource())
                .dimension(storeProperties.getDimension())
                .table(storeProperties.getTable())
                .build();
    }

    @Bean("vectorContentRetriever")
    public ContentRetriever vectorContentRetriever(PgVectorEmbeddingStore embeddingStore,
                                                   SourceDocumentMapper sourceDocumentMapper) {
        ContentRetriever retriever = EmbeddingStoreContentRetriever.builder()
                .embeddingModel(embeddingModel)
                .embeddingStore(embeddingStore)
                .minScore(hybridRetrievalProperties.getVectorMinScore())
                .maxResults(hybridRetrievalProperties.getVectorMaxResults())
                .build();
        return new LoggingContentRetriever("Vector", new ReadyDocumentContentRetriever(retriever, sourceDocumentMapper));
    }

    @Bean("bm25ContentRetriever")
    public ContentRetriever bm25ContentRetriever(ElasticsearchChunkIndexService chunkIndexService,
                                                 SourceDocumentMapper sourceDocumentMapper) {
        return new LoggingContentRetriever("BM25",
                new ReadyDocumentContentRetriever(
                        new ElasticsearchBm25ContentRetriever(chunkIndexService, hybridRetrievalProperties),
                        sourceDocumentMapper
                ));
    }

    @Bean
    public ContentRetriever webSearchContentRetriever() {
        SearchApiWebSearchEngine webSearchEngine = SearchApiWebSearchEngine.builder().apiKey("yK8AaDSyWpzSDzfAuTSE2m9a").engine("bing").build();
        return WebSearchContentRetriever.builder().webSearchEngine(webSearchEngine).build();
    }

    @Bean
    public ContentAggregator contentAggregator() {
        ContentAggregator rrfAggregator = new RrfContentAggregator(
                hybridRetrievalProperties.getRrfK(),
                hybridRetrievalProperties.getFinalMaxResults()
        );

        ContentAggregator rerankingAggregator = null;
        if (rerankerProperties.isEnabled()) {
            if (!"cohere".equalsIgnoreCase(rerankerProperties.getProvider())) {
                log.warn("Unsupported reranker provider: {}", rerankerProperties.getProvider());
            } else if (!StringUtils.hasText(rerankerProperties.getApiKey())) {
                log.warn("Reranker is enabled but rag.reranker.api-key is empty");
            } else {
                ScoringModel scoringModel = CohereScoringModel.builder()
                        .apiKey(rerankerProperties.getApiKey())
                        .modelName(rerankerProperties.getModelName())
                        .build();
                rerankingAggregator = ReRankingContentAggregator.builder()
                        .scoringModel(scoringModel)
                        .minScore(rerankerProperties.getMinScore())
                        .build();
            }
        }

        return new ResilientContentAggregator(rrfAggregator, rerankingAggregator, hybridRetrievalProperties);
    }

    @Bean
    public QueryRouter queryRouter(@Qualifier("vectorContentRetriever") ContentRetriever vectorContentRetriever,
                                   @Qualifier("bm25ContentRetriever") ContentRetriever bm25ContentRetriever){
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
                log.info("Knowledge-base route decision: {}", aiMessage.text());
                RagTraceCollector collector = RagTraceContext.current();
                if (aiMessage.text().contains("否")) {
                    if (collector != null) {
                        collector.setRouteDecision(RagEvaluationConstants.ROUTE_NO_ANSWER);
                    }
                    return Collections.emptyList();
                }
                if (collector != null) {
                    collector.setRouteDecision(RagEvaluationConstants.ROUTE_LOCAL_KB);
                }
                log.info("Knowledge-base route accepted, using vector and BM25 retrievers");
                return List.of(vectorContentRetriever, bm25ContentRetriever);
            }
        };

        return queryRouter;
    }

    @Bean
    public RetrievalAugmentor retrievalAugmentor(QueryRouter queryRouter,
                                                 ContentInjector contentInjector,
                                                 ContentAggregator contentAggregator){
        CompressingQueryTransformer compressingQueryTransformer = new CompressingQueryTransformer(chatModel);
        return DefaultRetrievalAugmentor.builder()
                .queryTransformer(compressingQueryTransformer)
                .queryRouter(queryRouter)
                .contentAggregator(contentAggregator)
                .contentInjector(contentInjector)
                .build();
    }

    @Bean
    public RetrievalAugmentor webSearchRetrievalAugmentor(@Qualifier("webSearchContentRetriever") ContentRetriever webSearchContentRetriever,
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
