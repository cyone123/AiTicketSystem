package com.smartticket.service.impl;

import com.smartticket.context.BaseContext;
import com.smartticket.dto.TicketReplyDTO;
import com.smartticket.entity.TicketReply;
import com.smartticket.mapper.TicketReplyMapper;
import com.smartticket.service.ITicketReplyService;
import com.smartticket.service.TicketWorkflowService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
@Service
public class TicketReplyServiceImpl extends ServiceImpl<TicketReplyMapper, TicketReply> implements ITicketReplyService {

    @Resource
    private TicketWorkflowService ticketWorkflowService;

    @Override
    public void reply(TicketReplyDTO ticketReplyDTO) {
        ticketWorkflowService.reply(ticketReplyDTO.getTicketId(), ticketReplyDTO.getReplyContent(), BaseContext.getCurrentId());
    }
}
