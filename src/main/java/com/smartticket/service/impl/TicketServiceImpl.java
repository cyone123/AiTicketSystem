package com.smartticket.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smartticket.dto.NewTicketDTO;
import com.smartticket.entity.TicketReply;
import com.smartticket.mapper.TicketReplyMapper;
import com.smartticket.vo.TicketDetailVO;
import com.smartticket.dto.TicketPageQueryDTO;
import com.smartticket.entity.Ticket;
import com.smartticket.mapper.TicketMapper;
import com.smartticket.result.PageResult;
import com.smartticket.service.ITicketService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smartticket.vo.TicketsVO;
import jakarta.annotation.Resource;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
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
public class TicketServiceImpl extends ServiceImpl<TicketMapper, Ticket> implements ITicketService {

    @Resource
    private TicketMapper ticketMapper;

    @Resource
    private TicketReplyMapper ticketReplyMapper;

    @Override
    public void createNewTicket(NewTicketDTO newTicketDTO) {
        Ticket ticket = new Ticket();
        BeanUtils.copyProperties(newTicketDTO, ticket);
        ticket.setCreateTime(LocalDateTime.now());
        this.save(ticket);
    }

    @Override
    public PageResult<TicketsVO> pageQueryTicket(TicketPageQueryDTO ticketPageQueryDTO) {
        Long userId = ticketPageQueryDTO.getUserId();

        Page<Ticket> queryPage = new Page<>(ticketPageQueryDTO.getCurrentPage(), ticketPageQueryDTO.getPageSize());
        Page<Ticket> ticketPage = ticketMapper.pageQuery(queryPage, ticketPageQueryDTO.getUserId(), ticketPageQueryDTO.getStatus(), ticketPageQueryDTO.getSearchQuery());

        List<Ticket> ticketResult = ticketPage.getRecords();
        List<TicketsVO> ticketVOS = new ArrayList<>();
        ticketResult.forEach( ticket -> {
            TicketsVO ticketVO = new TicketsVO();
            BeanUtils.copyProperties(ticket, ticketVO);
            ticketVOS.add(ticketVO);
        });

        PageResult<TicketsVO> pageResult = new PageResult<>();
        pageResult.setResults(ticketVOS);
        pageResult.setTotalCount(ticketPage.getTotal());
        return pageResult;
    }

    @Override
    public TicketDetailVO getTicketDetail(Long ticketId) {
        Ticket ticket = this.query().eq("id", ticketId).one();
        TicketDetailVO ticketDetailVO = new TicketDetailVO();
        BeanUtils.copyProperties(ticket, ticketDetailVO);

        TicketReply ticketReply = ticketReplyMapper.getByTicketId(ticketId);
        if (ticketReply != null) {
            ticketDetailVO.setReplyContent(ticketReply.getReplyContent());
        }
        return ticketDetailVO;
    }
}

