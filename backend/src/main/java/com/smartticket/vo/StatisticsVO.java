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
}
