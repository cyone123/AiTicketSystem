package com.smartticket.ai.config;

import com.smartticket.ai.aggregator.ResilientContentAggregator;
import com.smartticket.ai.aggregator.RrfContentAggregator;
import com.smartticket.ai.trace.RagTraceCollector;
import com.smartticket.ai.trace.RagTraceContext;
import com.smartticket.constant.RagEvaluationConstants;
import com.smartticket.properties.HybridRetrievalProperties;
import com.smartticket.properties.RerankerProperties;
import dev.langchain4j.model.cohere.CohereScoringModel;
import dev.langchain4j.model.input.PromptTemplate;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.scoring.ScoringModel;
import dev.langchain4j.rag.DefaultRetrievalAugmentor;
import dev.langchain4j.rag.RetrievalAugmentor;
import dev.langchain4j.rag.content.aggregator.ContentAggregator;
import dev.langchain4j.rag.content.aggregator.ReRankingContentAggregator;
import dev.langchain4j.rag.content.injector.ContentInjector;
import dev.langchain4j.rag.content.injector.DefaultContentInjector;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.content.retriever.WebSearchContentRetriever;
import dev.langchain4j.rag.query.router.DefaultQueryRouter;
import dev.langchain4j.rag.query.router.QueryRouter;
import dev.langchain4j.rag.query.transformer.CompressingQueryTransformer;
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
    private ChatModel chatModel;
    @Resource
    private HybridRetrievalProperties hybridRetrievalProperties;
    @Resource
    private RerankerProperties rerankerProperties;

    @Bean
    public ContentRetriever webSearchContentRetriever() {
        SearchApiWebSearchEngine webSearchEngine = SearchApiWebSearchEngine.builder().apiKey("yK8AaDSyWpzSDzfAuTSE2m9a").engine("bing").build();
        return WebSearchContentRetriever.builder().webSearchEngine(webSearchEngine).build();
    }

    @Bean
    public ContentAggregator contentAggregator() {
        hybridRetrievalProperties.validateCandidatePool();
        ContentAggregator rrfAggregator = new RrfContentAggregator(
                hybridRetrievalProperties.getRrfK(),
                hybridRetrievalProperties.getFusionCandidateMaxResults()
        );

        ContentAggregator rerankingAggregator = null;
        if (hybridRetrievalProperties.getStrategy().usesReranker()
                && rerankerProperties.isEnabled()) {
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
                        .maxResults(hybridRetrievalProperties.getFinalMaxResults())
                        .build();
            }
        } else if (hybridRetrievalProperties.getStrategy().usesReranker()) {
            log.warn("Retrieval strategy HYBRID_RERANK requested but rag.reranker.enabled=false; "
                    + "effective reranker is disabled");
        }

        return new ResilientContentAggregator(rrfAggregator, rerankingAggregator, hybridRetrievalProperties);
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
