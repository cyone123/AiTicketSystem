package com.smartticket.controller;

import com.smartticket.ai.resilience.ModelResilienceMetrics;
import com.smartticket.ai.resilience.ModelResilienceMetrics.ModelResilienceSnapshot;
import com.smartticket.result.Result;
import com.smartticket.service.AdminAccessService;
import jakarta.annotation.Resource;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Benchmark-only observability and reset controls for deterministic fault-injection runs.
 */
@RestController
@Profile("benchmark")
@RequestMapping("/benchmark/resilience")
public class BenchmarkResilienceController {

    @Resource
    private AdminAccessService adminAccessService;
    @Resource
    private ModelResilienceMetrics resilienceMetrics;

    @GetMapping("/models")
    public Result<List<ModelResilienceSnapshot>> models() {
        adminAccessService.requireAdmin();
        return Result.success(resilienceMetrics.snapshots());
    }

    @GetMapping("/models/{modelId}")
    public Result<ModelResilienceSnapshot> model(@PathVariable String modelId) {
        adminAccessService.requireAdmin();
        return Result.success(resilienceMetrics.snapshot(modelId));
    }

    @PostMapping("/models/{modelId}/reset")
    public Result<ModelResilienceSnapshot> reset(@PathVariable String modelId) {
        adminAccessService.requireAdmin();
        return Result.success(resilienceMetrics.reset(modelId));
    }
}
