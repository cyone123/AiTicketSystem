package com.smartticket.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smartticket.context.BaseContext;
import com.smartticket.dto.NewTicketDTO;
import com.smartticket.entity.TicketReply;
import com.smartticket.entity.TicketStatusHistory;
import com.smartticket.entity.User;
import com.smartticket.exception.BusinessException;
import com.smartticket.mapper.TicketReplyMapper;
import com.smartticket.mapper.TicketStatusHistoryMapper;
import com.smartticket.mapper.UserMapper;
import com.smartticket.service.TicketWorkflowService;
import com.smartticket.vo.TicketReplyVO;
import com.smartticket.vo.TicketStatusHistoryVO;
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
public class TicketServiceImpl extends ServiceImpl<TicketMapper, Ticket> implements ITicketService {

    @Resource
    private TicketMapper ticketMapper;

    @Resource
    private TicketReplyMapper ticketReplyMapper;

    @Resource
    private TicketStatusHistoryMapper ticketStatusHistoryMapper;

    @Resource
    private TicketWorkflowService ticketWorkflowService;

    @Resource
    private UserMapper userMapper;

    @Override
    public void createNewTicket(NewTicketDTO newTicketDTO) {
        ticketWorkflowService.create(newTicketDTO, BaseContext.getCurrentId());
    }

    @Override
    public PageResult<TicketsVO> pageQueryTicket(TicketPageQueryDTO ticketPageQueryDTO) {
        User operator = requireCurrentUser();
        Long userId = isAdmin(operator) ? ticketPageQueryDTO.getUserId() : operator.getId();

        Page<Ticket> queryPage = new Page<>(ticketPageQueryDTO.getCurrentPage(), ticketPageQueryDTO.getPageSize());
        Page<Ticket> ticketPage = ticketMapper.pageQuery(queryPage, userId, ticketPageQueryDTO.getAssigneeId(),
                ticketPageQueryDTO.getStatus(), ticketPageQueryDTO.getSearchQuery());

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
        if (ticket == null) {
            throw new BusinessException("工单不存在");
        }
        User operator = requireCurrentUser();
        if (!isAdmin(operator) && !ticket.getUserId().equals(operator.getId())) {
            throw new BusinessException("只能查看自己的工单");
        }
        TicketDetailVO ticketDetailVO = new TicketDetailVO();
        BeanUtils.copyProperties(ticket, ticketDetailVO);

        List<TicketReply> replies = ticketReplyMapper.listByTicketId(ticketId);
        List<TicketReplyVO> replyVOS = replies.stream().map(reply -> {
            TicketReplyVO vo = new TicketReplyVO();
            BeanUtils.copyProperties(reply, vo);
            return vo;
        }).toList();
        ticketDetailVO.setReplies(replyVOS);
        if (!replies.isEmpty()) {
            ticketDetailVO.setReplyContent(replies.get(replies.size() - 1).getReplyContent());
        }

        List<TicketStatusHistory> histories = ticketStatusHistoryMapper.selectList(new QueryWrapper<TicketStatusHistory>()
                .eq("ticket_id", ticketId)
                .orderByAsc("create_time", "id"));
        List<TicketStatusHistoryVO> historyVOS = histories.stream().map(history -> {
            TicketStatusHistoryVO vo = new TicketStatusHistoryVO();
            BeanUtils.copyProperties(history, vo);
            return vo;
        }).toList();
        ticketDetailVO.setStatusHistories(historyVOS);
        return ticketDetailVO;
    }

    private User requireCurrentUser() {
        Long userId = BaseContext.getCurrentId();
        if (userId == null) {
            throw new BusinessException("用户未登录");
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        return user;
    }

    private boolean isAdmin(User user) {
        return user != null && "admin".equals(user.getRole());
    }
}

