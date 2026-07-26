package com.smartticket.vo;

import lombok.Data;

import java.time.LocalDate;

/**
 * 主对话响应延迟的按日聚合结果（单日一行）。
 */
@Data
public class ModelLatencyDailyStatVO {

    private LocalDate statDate;

    /** 当日首token延迟均值(ms) */
    private Long avgTtftMs;

    /** 当日首token延迟 P95(ms) */
    private Long p95TtftMs;

    /** 当日对话总耗时均值(ms) */
    private Long avgTotalMs;

    /** 当日对话总耗时 P95(ms) */
    private Long p95TotalMs;

    /** 当日参与统计的对话轮数（仅统计两个指标都有值的行） */
    private Long sampleCount;
}
