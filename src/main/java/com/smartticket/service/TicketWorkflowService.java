package com.smartticket.service;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.smartticket.dto.NewTicketDTO;
import com.smartticket.entity.Ticket;
import com.smartticket.entity.TicketReply;
import com.smartticket.entity.TicketStatusHistory;
import com.smartticket.entity.User;
import com.smartticket.enums.TicketAction;
import com.smartticket.enums.TicketStatus;
import com.smartticket.exception.BusinessException;
import com.smartticket.mapper.TicketMapper;
import com.smartticket.mapper.TicketReplyMapper;
import com.smartticket.mapper.TicketStatusHistoryMapper;
import com.smartticket.mapper.UserMapper;
import jakarta.annotation.Resource;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Objects;

@Service
public class TicketWorkflowService {

    private static final String ROLE_ADMIN = "admin";

    @Resource
    private TicketMapper ticketMapper;

    @Resource
    private TicketReplyMapper ticketReplyMapper;

    @Resource
    private TicketStatusHistoryMapper ticketStatusHistoryMapper;

    @Resource
    private UserMapper userMapper;

    @Transactional(rollbackFor = Exception.class)
    public Ticket create(NewTicketDTO newTicketDTO, Long operatorId) {
        User operator = requireUser(operatorId);
        Ticket ticket = new Ticket();
        BeanUtils.copyProperties(newTicketDTO, ticket);
        LocalDateTime now = LocalDateTime.now();
        ticket.setId(null);
        ticket.setUserId(operator.getId());
        ticket.setStatus(TicketStatus.NEW.getCode());
        ticket.setCreateTime(now);
        ticket.setUpdateTime(now);
        ticket.setVersion(0);
        ticketMapper.insert(ticket);
        writeHistory(ticket.getId(), null, TicketStatus.NEW.getCode(), TicketAction.CREATE,
                operator, null, "创建工单");
        return ticket;
    }

    @Transactional(rollbackFor = Exception.class)
    public void assign(Long ticketId, Long assigneeId, Long operatorId, String reason) {
        User operator = requireAdmin(operatorId);
        User assignee = requireAdmin(assigneeId);
        Ticket ticket = requireTicket(ticketId);
        TicketStatus current = TicketStatus.fromCode(ticket.getStatus());
        if (current != TicketStatus.NEW) {
            throw new BusinessException("只有待受理工单可以分派");
        }
        LocalDateTime now = LocalDateTime.now();
        UpdateWrapper<Ticket> wrapper = optimisticWrapper(ticket)
                .eq("status", TicketStatus.NEW.getCode())
                .set("status", TicketStatus.ASSIGNED.getCode())
                .set("assignee_id", assignee.getId())
                .set("assigned_at", now)
                .set("update_time", now)
                .setSql("version = version + 1");
        updateOrConflict(wrapper);
        writeHistory(ticketId, current.getCode(), TicketStatus.ASSIGNED.getCode(), TicketAction.ASSIGN,
                operator, assignee.getId(), defaultReason(reason, "分派工单"));
    }

    @Transactional(rollbackFor = Exception.class)
    public void reassign(Long ticketId, Long assigneeId, Long operatorId, String reason) {
        User operator = requireAdmin(operatorId);
        User assignee = requireAdmin(assigneeId);
        Ticket ticket = requireTicket(ticketId);
        TicketStatus current = TicketStatus.fromCode(ticket.getStatus());
        if (current != TicketStatus.ASSIGNED && current != TicketStatus.IN_PROGRESS) {
            throw new BusinessException("只有已分派或处理中的工单可以转派");
        }
        LocalDateTime now = LocalDateTime.now();
        UpdateWrapper<Ticket> wrapper = optimisticWrapper(ticket)
                .eq("status", current.getCode())
                .set("assignee_id", assignee.getId())
                .set("assigned_at", now)
                .set("update_time", now)
                .setSql("version = version + 1");
        updateOrConflict(wrapper);
        writeHistory(ticketId, current.getCode(), current.getCode(), TicketAction.REASSIGN,
                operator, assignee.getId(), defaultReason(reason, "转派工单"));
    }

    @Transactional(rollbackFor = Exception.class)
    public void reply(Long ticketId, String content, Long operatorId) {
        if (content == null || content.trim().isEmpty()) {
            throw new BusinessException("回复内容不能为空");
        }
        User operator = requireUser(operatorId);
        Ticket ticket = requireTicket(ticketId);
        TicketStatus current = TicketStatus.fromCode(ticket.getStatus());
        if (current.isTerminal()) {
            throw new BusinessException("已关闭或已取消工单不可回复");
        }
        if (current == TicketStatus.NEW) {
            throw new BusinessException("请先分派处理人");
        }
        if (!Objects.equals(ticket.getAssigneeId(), operator.getId())) {
            throw new BusinessException("只有当前处理人可以回复");
        }
        LocalDateTime now = LocalDateTime.now();
        ticketReplyMapper.insert(TicketReply.builder()
                .ticketId(ticketId)
                .userId(operator.getId())
                .replyContent(content)
                .createTime(now)
                .build());
        UpdateWrapper<Ticket> wrapper = optimisticWrapper(ticket)
                .eq("status", current.getCode())
                .set("status", TicketStatus.IN_PROGRESS.getCode())
                .set("update_time", now)
                .setSql("version = version + 1");
        updateOrConflict(wrapper);
        writeHistory(ticketId, current.getCode(), TicketStatus.IN_PROGRESS.getCode(), TicketAction.REPLY,
                operator, ticket.getAssigneeId(), "回复工单");
    }

    @Transactional(rollbackFor = Exception.class)
    public void resolve(Long ticketId, Long operatorId, String reason) {
        User operator = requireAdmin(operatorId);
        Ticket ticket = requireTicket(ticketId);
        TicketStatus current = TicketStatus.fromCode(ticket.getStatus());
        if (current != TicketStatus.ASSIGNED && current != TicketStatus.IN_PROGRESS) {
            throw new BusinessException("只有已分派或处理中的工单可以关闭");
        }
        LocalDateTime now = LocalDateTime.now();
        UpdateWrapper<Ticket> wrapper = optimisticWrapper(ticket)
                .eq("status", current.getCode())
                .set("status", TicketStatus.CLOSED.getCode())
                .set("closed_at", now)
                .set("update_time", now)
                .setSql("version = version + 1");
        updateOrConflict(wrapper);
        writeHistory(ticketId, current.getCode(), TicketStatus.CLOSED.getCode(), TicketAction.RESOLVE,
                operator, ticket.getAssigneeId(), defaultReason(reason, "关闭工单"));
    }

    @Transactional(rollbackFor = Exception.class)
    public void cancel(Long ticketId, Long operatorId, String reason) {
        User operator = requireUser(operatorId);
        Ticket ticket = requireTicket(ticketId);
        TicketStatus current = TicketStatus.fromCode(ticket.getStatus());
        if (current.isTerminal()) {
            throw new BusinessException("终态工单不可取消");
        }
        if (!isAdmin(operator) && !Objects.equals(ticket.getUserId(), operator.getId())) {
            throw new BusinessException("员工只能取消自己的工单");
        }
        LocalDateTime now = LocalDateTime.now();
        UpdateWrapper<Ticket> wrapper = optimisticWrapper(ticket)
                .eq("status", current.getCode())
                .set("status", TicketStatus.CANCELLED.getCode())
                .set("cancelled_at", now)
                .set("update_time", now)
                .setSql("version = version + 1");
        updateOrConflict(wrapper);
        writeHistory(ticketId, current.getCode(), TicketStatus.CANCELLED.getCode(), TicketAction.CANCEL,
                operator, ticket.getAssigneeId(), defaultReason(reason, "取消工单"));
    }

    private Ticket requireTicket(Long ticketId) {
        Ticket ticket = ticketMapper.selectById(ticketId);
        if (ticket == null) {
            throw new BusinessException("工单不存在");
        }
        return ticket;
    }

    private User requireUser(Long userId) {
        if (userId == null) {
            throw new BusinessException("用户未登录");
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        return user;
    }

    private User requireAdmin(Long userId) {
        User user = requireUser(userId);
        if (!isAdmin(user)) {
            throw new BusinessException("仅管理员可以执行该操作");
        }
        return user;
    }

    private boolean isAdmin(User user) {
        return user != null && ROLE_ADMIN.equals(user.getRole());
    }

    private UpdateWrapper<Ticket> optimisticWrapper(Ticket ticket) {
        return new UpdateWrapper<Ticket>()
                .eq("id", ticket.getId())
                .eq("version", ticket.getVersion() == null ? 0 : ticket.getVersion());
    }

    private void updateOrConflict(UpdateWrapper<Ticket> wrapper) {
        int affected = ticketMapper.update(null, wrapper);
        if (affected == 0) {
            throw new BusinessException("工单状态已变化，请刷新后重试");
        }
    }

    private void writeHistory(Long ticketId, Integer fromStatus, Integer toStatus, TicketAction action,
                              User operator, Long assigneeId, String reason) {
        ticketStatusHistoryMapper.insert(TicketStatusHistory.builder()
                .ticketId(ticketId)
                .fromStatus(fromStatus)
                .toStatus(toStatus)
                .action(action.name())
                .operatorId(operator.getId())
                .operatorRole(operator.getRole())
                .assigneeId(assigneeId)
                .reason(reason)
                .createTime(LocalDateTime.now())
                .build());
    }

    private String defaultReason(String reason, String fallback) {
        if (reason == null || reason.trim().isEmpty()) {
            return fallback;
        }
        return reason.trim();
    }
}
