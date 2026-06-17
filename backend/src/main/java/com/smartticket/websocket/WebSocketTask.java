package com.smartticket.websocket;

import com.smartticket.constant.TicketConstant;
import com.smartticket.service.impl.MessageFeedbackServiceImpl;
import com.smartticket.service.impl.TicketServiceImpl;
import com.smartticket.service.impl.UserServiceImpl;
import com.smartticket.vo.StatisticsVO;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import net.minidev.json.JSONValue;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
@Slf4j
public class WebSocketTask {

    @Resource
    private WebSocketSessionManger webSocketSessionManger;
    @Resource
    private MessageFeedbackServiceImpl messageFeedbackService;
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private TicketServiceImpl ticketService;
    @Resource
    private UserServiceImpl userService;

//    @Scheduled(cron = "0/10 * * * * * ")
    public void sendStatistics() throws IOException {
        if (WebSocketSessionManger.sessions.isEmpty()) {
            return;
        }
        Long totalMessages = messageFeedbackService.query().count();
        Long pendingTickets = ticketService.query()
                .in("status", TicketConstant.NEW, TicketConstant.ASSIGNED, TicketConstant.IN_PROGRESS)
                .count();
        Long activeUsers = userService.query().count();
        Long helpful = messageFeedbackService.query().eq("feedback", "HELPFUL").count();
        Long notHelpful = messageFeedbackService.query().eq("feedback", "NOT_HELPFUL").count();

        String s = stringRedisTemplate.opsForValue().get("tokenUsage:totalTokenCount");
        Long totalToken = null;
        if (s != null) {
            totalToken = Long.parseLong(s);
        }
        StatisticsVO statisticsVO = StatisticsVO.builder()
                .totalMessages(totalMessages)
                .activeUsers(activeUsers)
                .pendingTickets(pendingTickets)
                .feedback(new StatisticsVO.Feedback(helpful, notHelpful))
                .totalTokens(totalToken)
                .build();
        String jsonString = JSONValue.toJSONString(statisticsVO);
        webSocketSessionManger.sendMessage(jsonString);
    }

}
