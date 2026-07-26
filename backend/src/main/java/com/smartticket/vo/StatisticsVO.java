package com.smartticket.vo;

import lombok.*;

import java.time.LocalDate;
import java.util.List;

@Data
@Builder
public class StatisticsVO {

    private Long totalMessages;
    private Long pendingTickets;
    private Long totalTokens;
    private Long activeUsers;
    private Feedback feedback;
    private TokenChartData tokenChartData;
    private LatencyChartData latencyChartData;

    @Data
    @AllArgsConstructor
    public static class Feedback {
        private Long helpful;
        private Long notHelpful;
    }

    @Data
    @AllArgsConstructor
    public static class TokenChartData {
        private List<LocalDate> dateList;
        private List<Long> usageList;
    }

    /**
     * 主对话响应延迟趋势：与 dateList 一一对应，当日没有样本的位置为 null（前端断点，不画成 0）。
     */
    @Data
    @AllArgsConstructor
    public static class LatencyChartData {
        private List<LocalDate> dateList;
        private List<Long> avgTtftMsList;
        private List<Long> p95TtftMsList;
        private List<Long> avgTotalMsList;
        private List<Long> p95TotalMsList;
        private List<Long> sampleCountList;
    }
}
