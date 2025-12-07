package com.smartticket.service;

import com.smartticket.dto.NewTicketDTO;
import com.smartticket.dto.TicketPageQueryDTO;
import com.smartticket.entity.Ticket;
import com.baomidou.mybatisplus.extension.service.IService;
import com.smartticket.result.PageResult;
import com.smartticket.vo.TicketDetailVO;
import com.smartticket.vo.TicketsVO;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
public interface ITicketService extends IService<Ticket> {

    void createNewTicket(NewTicketDTO newTicketDTO);

    PageResult<TicketsVO> pageQueryTicket(TicketPageQueryDTO ticketPageQueryDTO);

    TicketDetailVO getTicketDetail(Long ticketId);

}
