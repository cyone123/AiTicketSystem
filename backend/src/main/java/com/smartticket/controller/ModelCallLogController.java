package com.smartticket.controller;

import com.smartticket.result.Result;
import com.smartticket.service.impl.ModelCallLogServiceImpl;
import com.smartticket.vo.StatisticsVO;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RestController;

/**
 * <p>
 *  前端控制器
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
@RestController
@RequestMapping("/modelCallLog")
public class ModelCallLogController {

    @Resource
    private ModelCallLogServiceImpl modelCallLogService;

    @Operation(summary = "获取统计数据接口")
    @GetMapping("")
    public Result<StatisticsVO> getStatistics(){
        StatisticsVO statisticsVO = modelCallLogService.getStatistics();
        return Result.success(statisticsVO);
    }
}
