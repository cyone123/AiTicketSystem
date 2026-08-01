package com.smartticket.ai.mock;

import com.smartticket.properties.BenchmarkMockProperties;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * benchmark Mock 模型的运行期策略注册表。
 *
 * <p>策略和请求序列均按 modelId 隔离。更新策略只替换不可变快照，不替换模型实例，
 * 因而可以在不重启应用、也不重置 Resilience4j breaker 的情况下完成故障切换。</p>
 */
@Component
public class MockModelFaultRegistry {

    private static final int MAX_MODEL_ID_LENGTH = 128;

    private final BenchmarkMockProperties properties;
    private final Map<String, RuntimeState> states = new ConcurrentHashMap<>();

    public MockModelFaultRegistry(BenchmarkMockProperties properties) {
        this.properties = properties;
    }

    public Invocation nextInvocation(String modelId) {
        RuntimeState state = state(modelId);
        return new Invocation(state.policy.get(), state.requestSequence.incrementAndGet());
    }

    public ModelState get(String modelId) {
        RuntimeState state = state(modelId);
        Policy policy = state.policy.get();
        return new ModelState(modelId, modeOf(policy), policy, state.requestSequence.get(), state.runtimeModified);
    }

    public ModelState update(String modelId, PolicyPatch patch) {
        Objects.requireNonNull(patch, "policy patch must not be null");
        RuntimeState state = state(modelId);
        state.policy.updateAndGet(current -> applyPatch(current, patch));
        state.runtimeModified = true;
        if (Boolean.TRUE.equals(patch.resetSequence())) {
            state.requestSequence.set(0);
        }
        return get(modelId);
    }

    public ModelState reset(String modelId) {
        String validatedModelId = validateModelId(modelId);
        RuntimeState state = state(validatedModelId);
        state.policy.set(configuredPolicy(validatedModelId));
        state.requestSequence.set(0);
        state.runtimeModified = false;
        return get(validatedModelId);
    }

    private RuntimeState state(String modelId) {
        String validatedModelId = validateModelId(modelId);
        return states.computeIfAbsent(validatedModelId,
                id -> new RuntimeState(configuredPolicy(id)));
    }

    private Policy configuredPolicy(String modelId) {
        Map<String, BenchmarkMockProperties.StreamingModel> configuredModels = properties.getModels();
        BenchmarkMockProperties.StreamingModel override = configuredModels == null ? null : configuredModels.get(modelId);
        long derivedSeed = mix64(properties.getSeed() ^ modelId.hashCode());
        Policy policy = new Policy(
                overrideValue(override == null ? null : override.getFirstTokenDelayMs(), properties.getFirstTokenDelayMs()),
                overrideValue(override == null ? null : override.getTokenIntervalMs(), properties.getTokenIntervalMs()),
                overrideValue(override == null ? null : override.getTokenCount(), properties.getTokenCount()),
                overrideValue(override == null ? null : override.getFailureRate(), properties.getFailureRate()),
                overrideValue(override == null ? null : override.getFailAfterTokens(), properties.getFailAfterTokens()),
                overrideValue(override == null ? null : override.getAdditionalDelayMs(), 0L),
                overrideValue(override == null ? null : override.getHang(), false),
                overrideValue(override == null ? null : override.getResponseTokenPrefix(), properties.getResponseTokenPrefix()),
                overrideValue(override == null ? null : override.getSeed(), derivedSeed)
        );
        return validatePolicy(policy);
    }

    private Policy applyPatch(Policy current, PolicyPatch patch) {
        double failureRate = overrideValue(patch.failureRate(), current.failureRate());
        boolean hang = overrideValue(patch.hang(), current.hang());
        if (patch.mode() != null) {
            switch (patch.mode()) {
                case HEALTHY -> {
                    failureRate = 0.0;
                    hang = false;
                }
                case FAILURE -> {
                    failureRate = patch.failureRate() == null && failureRate == 0.0 ? 1.0 : failureRate;
                    hang = false;
                }
                case HANG -> hang = true;
            }
        }
        return validatePolicy(new Policy(
                overrideValue(patch.firstTokenDelayMs(), current.firstTokenDelayMs()),
                overrideValue(patch.tokenIntervalMs(), current.tokenIntervalMs()),
                overrideValue(patch.tokenCount(), current.tokenCount()),
                failureRate,
                overrideValue(patch.failAfterTokens(), current.failAfterTokens()),
                overrideValue(patch.additionalDelayMs(), current.additionalDelayMs()),
                hang,
                overrideValue(patch.responseTokenPrefix(), current.responseTokenPrefix()),
                overrideValue(patch.seed(), current.seed())
        ));
    }

    private Policy validatePolicy(Policy policy) {
        if (policy.firstTokenDelayMs() < 0 || policy.tokenIntervalMs() < 0 || policy.additionalDelayMs() < 0) {
            throw new IllegalArgumentException("mock delay must be >= 0");
        }
        if (policy.tokenCount() < 0 || policy.failAfterTokens() < 0) {
            throw new IllegalArgumentException("mock token count must be >= 0");
        }
        if (!Double.isFinite(policy.failureRate()) || policy.failureRate() < 0.0 || policy.failureRate() > 1.0) {
            throw new IllegalArgumentException("mock failureRate must be between 0 and 1");
        }
        if (policy.responseTokenPrefix() == null) {
            throw new IllegalArgumentException("mock responseTokenPrefix must not be null");
        }
        return policy;
    }

    private String validateModelId(String modelId) {
        if (modelId == null || modelId.isBlank() || modelId.length() > MAX_MODEL_ID_LENGTH) {
            throw new IllegalArgumentException("invalid mock modelId");
        }
        return modelId;
    }

    private BenchmarkMockMode modeOf(Policy policy) {
        if (policy.hang()) {
            return BenchmarkMockMode.HANG;
        }
        return policy.failureRate() > 0.0 ? BenchmarkMockMode.FAILURE : BenchmarkMockMode.HEALTHY;
    }

    private static <T> T overrideValue(T value, T fallback) {
        return value == null ? fallback : value;
    }

    private static long mix64(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }

    private static final class RuntimeState {
        private final AtomicReference<Policy> policy;
        private final AtomicLong requestSequence = new AtomicLong();
        private volatile boolean runtimeModified;

        private RuntimeState(Policy policy) {
            this.policy = new AtomicReference<>(policy);
        }
    }

    public record Policy(long firstTokenDelayMs,
                         long tokenIntervalMs,
                         int tokenCount,
                         double failureRate,
                         int failAfterTokens,
                         long additionalDelayMs,
                         boolean hang,
                         String responseTokenPrefix,
                         long seed) {
    }

    public record PolicyPatch(BenchmarkMockMode mode,
                              Long firstTokenDelayMs,
                              Long tokenIntervalMs,
                              Integer tokenCount,
                              Double failureRate,
                              Integer failAfterTokens,
                              Long additionalDelayMs,
                              Boolean hang,
                              String responseTokenPrefix,
                              Long seed,
                              Boolean resetSequence) {
    }

    public record Invocation(Policy policy, long requestNumber) {
    }

    public record ModelState(String modelId,
                             BenchmarkMockMode mode,
                             Policy policy,
                             long requestSequence,
                             boolean runtimeModified) {
    }
}
