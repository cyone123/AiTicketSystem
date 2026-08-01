package com.smartticket.controller;

import com.smartticket.ai.mock.MockModelFaultRegistry;
import com.smartticket.ai.mock.MockStreamingChatModel;
import com.smartticket.dto.BenchmarkMockModelPolicyDTO;
import com.smartticket.factory.AiModelFactory;
import com.smartticket.result.Result;
import com.smartticket.service.AdminAccessService;
import com.smartticket.vo.BenchmarkMockModelPolicyVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.context.annotation.Profile;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 只在 benchmark profile 暴露的 Mock 模型故障控制面。 */
@RestController
@Profile("benchmark")
@ConditionalOnProperty(prefix = "benchmark.mock", name = "enabled", havingValue = "true")
@RequestMapping("/benchmark/mock-models")
@Tag(name = "Benchmark Mock 模型控制")
public class BenchmarkMockModelController {

    @Resource
    private MockModelFaultRegistry faultRegistry;
    @Resource
    private AdminAccessService adminAccessService;
    @Resource
    private AiModelFactory aiModelFactory;

    @GetMapping("/{modelId}")
    @Operation(summary = "查询单个 Mock 模型的当前策略")
    public Result<BenchmarkMockModelPolicyVO> get(@PathVariable String modelId) {
        adminAccessService.requireAdmin();
        requireLoadedMockModel(modelId);
        return Result.success(toVO(faultRegistry.get(modelId)));
    }

    @PatchMapping("/{modelId}")
    @Operation(summary = "运行期更新单个 Mock 模型策略，不重建模型或熔断器")
    public Result<BenchmarkMockModelPolicyVO> update(@PathVariable String modelId,
                                                      @RequestBody BenchmarkMockModelPolicyDTO dto) {
        adminAccessService.requireAdmin();
        requireLoadedMockModel(modelId);
        if (dto == null) {
            throw new IllegalArgumentException("mock model policy body must not be null");
        }
        MockModelFaultRegistry.PolicyPatch patch = new MockModelFaultRegistry.PolicyPatch(
                dto.getMode(), dto.getFirstTokenDelayMs(), dto.getTokenIntervalMs(), dto.getTokenCount(),
                dto.getFailureRate(), dto.getFailAfterTokens(), dto.getAdditionalDelayMs(), dto.getHang(),
                dto.getResponseTokenPrefix(), dto.getSeed(), dto.getResetSequence());
        return Result.success(toVO(faultRegistry.update(modelId, patch)));
    }

    @PostMapping("/{modelId}/reset")
    @Operation(summary = "恢复单个 Mock 模型的 profile 配置并重置其请求序列")
    public Result<BenchmarkMockModelPolicyVO> reset(@PathVariable String modelId) {
        adminAccessService.requireAdmin();
        requireLoadedMockModel(modelId);
        return Result.success(toVO(faultRegistry.reset(modelId)));
    }

    private void requireLoadedMockModel(String modelId) {
        if (!(aiModelFactory.getModel(modelId) instanceof MockStreamingChatModel)) {
            throw new IllegalArgumentException("model is not a benchmark mock: modelId=" + modelId);
        }
    }

    private BenchmarkMockModelPolicyVO toVO(MockModelFaultRegistry.ModelState state) {
        MockModelFaultRegistry.Policy policy = state.policy();
        return BenchmarkMockModelPolicyVO.builder()
                .modelId(state.modelId())
                .mode(state.mode())
                .firstTokenDelayMs(policy.firstTokenDelayMs())
                .tokenIntervalMs(policy.tokenIntervalMs())
                .tokenCount(policy.tokenCount())
                .failureRate(policy.failureRate())
                .failAfterTokens(policy.failAfterTokens())
                .additionalDelayMs(policy.additionalDelayMs())
                .hang(policy.hang())
                .responseTokenPrefix(policy.responseTokenPrefix())
                .seed(policy.seed())
                .requestSequence(state.requestSequence())
                .runtimeModified(state.runtimeModified())
                .build();
    }
}
