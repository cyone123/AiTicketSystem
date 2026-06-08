package com.smartticket.service.impl;

import com.smartticket.constant.TicketConstant;
import com.smartticket.entity.ModelCallLog;
import com.smartticket.mapper.ModelCallLogMapper;
import com.smartticket.result.Result;
import com.smartticket.service.IModelCallLogService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smartticket.vo.StatisticsVO;
import jakarta.annotation.Resource;
import net.minidev.json.JSONValue;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
@Service
public class ModelCallLogServiceImpl extends ServiceImpl<ModelCallLogMapper, ModelCallLog> implements IModelCallLogService {

    @Resource
    private MessageFeedbackServiceImpl messageFeedbackService;
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private TicketServiceImpl ticketService;
    @Resource
    private UserServiceImpl userService;
    @Resource
    private ModelCallLogMapper modelCallLogMapper;

    @Override
    public StatisticsVO getStatistics() {
        Long totalMessages = messageFeedbackService.query().count();
        Long pendingTickets = ticketService.query()
                .in("status", TicketConstant.NEW, TicketConstant.ASSIGNED, TicketConstant.IN_PROGRESS)
                .count();
        Long activeUsers = userService.query().count();
        Long helpful = messageFeedbackService.query().eq("feedback", "HELPFUL").count();
        Long notHelpful = messageFeedbackService.query().eq("feedback", "NOT_HELPFUL").count();

        List<LocalDate> dateList = new ArrayList<>();
        List<Long> tokenUsageList = new ArrayList<>();
        for (int i = 9; i >= 0; i -- ){
            LocalDate date = LocalDate.now().minusDays(i);
            dateList.add(date);
            Long tokenUsage = modelCallLogMapper.sumTokenUsageByData(date);
            tokenUsageList.add(tokenUsage);
        }

        String s = stringRedisTemplate.opsForValue().get("tokenUsage:totalTokenCount");
        Long totalToken = null;
        if (s != null) {
            totalToken = Long.parseLong(s);
        }
        return StatisticsVO.builder()
                .totalMessages(totalMessages)
                .activeUsers(activeUsers)
                .pendingTickets(pendingTickets)
                .feedback(new StatisticsVO.Feedback(helpful, notHelpful))
                .totalTokens(totalToken)
                .tokenChartData(new StatisticsVO.TokenChartData(dateList, tokenUsageList))
                .build();
    }
}
