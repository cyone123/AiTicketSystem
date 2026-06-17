package com.smartticket.service;

import com.smartticket.dto.TicketReplyDTO;
import com.smartticket.entity.TicketReply;
import com.baomidou.mybatisplus.extension.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
public interface ITicketReplyService extends IService<TicketReply> {

    void reply(TicketReplyDTO ticketReplyDTO);
}
