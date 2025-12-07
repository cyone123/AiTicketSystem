package com.smartticket.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.smartticket.dto.TicketReplyDTO;
import com.smartticket.entity.Ticket;
import com.smartticket.entity.TicketReply;
import com.smartticket.mapper.TicketMapper;
import com.smartticket.mapper.TicketReplyMapper;
import com.smartticket.service.ITicketReplyService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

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
    private TicketMapper ticketMapper;

    @Resource
    private TicketReplyMapper ticketReplyMapper;

    @Override
    public void reply(TicketReplyDTO ticketReplyDTO) {
        Long ticketId = ticketReplyDTO.getTicketId();

        TicketReply existTicketReply = ticketReplyMapper.getByTicketId(ticketId);
        if (existTicketReply == null) {
            TicketReply ticketReply = TicketReply.builder()
                    .ticketId(ticketId)
                    .userId(ticketReplyDTO.getReplyUserId())
                    .replyContent(ticketReplyDTO.getReplyContent())
                    .createTime(LocalDateTime.now())
                    .build();
            this.save(ticketReply);
        }else {
            this.update(new UpdateWrapper<TicketReply>()
                        .eq("ticket_id", ticketId)
                        .set("reply_content", ticketReplyDTO.getReplyContent())
                        .set("create_time", LocalDateTime.now()));
        }
        ticketMapper.update(new UpdateWrapper<Ticket>().eq("id", ticketId).setSql("status = 2"));

    }
}
