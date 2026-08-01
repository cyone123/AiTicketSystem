package com.smartticket.factory;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.smartticket.entity.ModelConfig;
import com.smartticket.mapper.ModelConfigMapper;
import com.smartticket.ai.mock.MockStreamingChatModel;
import com.smartticket.ai.mock.MockModelFaultRegistry;
import dev.langchain4j.http.client.spring.restclient.SpringRestClientBuilder;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AI 模型实例注册中心（支持运行期热加载）。
 * <p>
 * 模型配置持久化于数据库，本类维护 modelId -> 已实例化模型 的内存映射。
 * 管理端的增 / 改 / 启停 / 删会实时同步该映射，无需重启即可接入新模型。
 * modelMap 采用 ConcurrentHashMap：对话线程读、管理线程写可安全并发。
 */
@Slf4j
@Service
public class AiModelFactory {

    /** 默认模型 id，作为降级兜底，由 application.yaml 配置注入，永不卸载 */
    public static final String DEFAULT_MODEL_ID = "default";

    @Resource
    private ModelConfigMapper modelConfigMapper;
    @Resource
    private StreamingChatModel defaultStreamingChatModel;
    @Resource
    private MockModelFaultRegistry mockModelFaultRegistry;

    private final Map<String, StreamingChatModel> modelMap = new ConcurrentHashMap<>();

    @PostConstruct
    public void initFromDB() {
        modelMap.put(DEFAULT_MODEL_ID, defaultStreamingChatModel);
        // 单个模型配置异常不应中断整个应用启动，逐个加载并跳过失败项
        modelConfigMapper.selectList(Wrappers.query(ModelConfig.class).eq("status", 1))
                .forEach(config -> {
                    try {
                        addModel(config);
                    } catch (Exception e) {
                        log.error("初始化模型失败，已跳过 modelId={}, 原因={}", config.getModelId(), e.getMessage());
                    }
                });
        log.info("模型工厂初始化完成，已加载 {} 个模型: {}", modelMap.size(), modelMap.keySet());
    }

    /**
     * 构建并注册（或替换）一个模型实例。构建失败会抛出异常，调用方据此保证缓存与数据库一致。
     */
    public void addModel(ModelConfig modelConfig) {
        StreamingChatModel streamingChatModel = build(modelConfig);
        modelMap.put(modelConfig.getModelId(), streamingChatModel);
        log.info("模型已热加载: modelId={}, type={}", modelConfig.getModelId(), modelConfig.getType());
    }

    /**
     * 根据配置类型构建模型实例。OpenAI / DeepSeek / Qwen(DashScope) 等均兼容 OpenAI 协议。
     * 未知类型直接抛错，避免把 null 塞进映射导致后续 NPE。
     */
    private StreamingChatModel build(ModelConfig modelConfig) {
        String type = modelConfig.getType();
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("模型 type 不能为空: modelId=" + modelConfig.getModelId());
        }
        return switch (type.toLowerCase()) {
            case "openai", "deepseek", "qwen" -> OpenAiStreamingChatModel.builder()
                    .apiKey(modelConfig.getApiKey())
                    .modelName(modelConfig.getModelName())
                    .baseUrl(modelConfig.getBaseUrl())
                    .httpClientBuilder(new SpringRestClientBuilder()
                            .connectTimeout(Duration.ofSeconds(10))
                            .readTimeout(Duration.ofSeconds(60)))
                    .build();
            case "mock" -> new MockStreamingChatModel(modelConfig.getModelId(), mockModelFaultRegistry);
            default -> throw new IllegalArgumentException("暂不支持的模型类型: " + type);
        };
    }

    public StreamingChatModel getModel(String modelId) {
        StreamingChatModel model = modelMap.get(modelId);
        if (model == null) {
            throw new IllegalArgumentException("model not found: " + modelId);
        }
        return model;
    }

    public void removeModel(String modelId) {
        if (modelMap.remove(modelId) != null) {
            log.info("模型已卸载: modelId={}", modelId);
        }
    }

    public boolean contains(String modelId) {
        return modelMap.containsKey(modelId);
    }

    /**
     * 以数据库为准重建内存映射（保留 default）。用于缓存与 DB 出现偏差时的运维兜底。
     */
    public synchronized void reload() {
        modelMap.keySet().removeIf(id -> !DEFAULT_MODEL_ID.equals(id));
        initFromDB();
    }
}
