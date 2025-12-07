package com.smartticket.vo;

import lombok.*;

@Data
@Builder
public class StatisticsVO {

    private Long totalMessages;
    private Long pendingTickets;
    private Long totalTokens;
    private Long activeUsers;
    private Feedback feedback;

    @Data
    @AllArgsConstructor
    public static class Feedback {
        private Long helpful;
        private Long notHelpful;
    }
}
