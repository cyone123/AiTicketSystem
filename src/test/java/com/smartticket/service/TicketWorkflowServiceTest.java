package com.smartticket.service;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.smartticket.dto.NewTicketDTO;
import com.smartticket.entity.Ticket;
import com.smartticket.entity.TicketReply;
import com.smartticket.entity.TicketStatusHistory;
import com.smartticket.entity.User;
import com.smartticket.enums.TicketStatus;
import com.smartticket.exception.BusinessException;
import com.smartticket.mapper.TicketMapper;
import com.smartticket.mapper.TicketReplyMapper;
import com.smartticket.mapper.TicketStatusHistoryMapper;
import com.smartticket.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TicketWorkflowServiceTest {

    private TicketWorkflowService ticketWorkflowService;
    private TicketMapper ticketMapper;
    private TicketReplyMapper ticketReplyMapper;
    private TicketStatusHistoryMapper ticketStatusHistoryMapper;
    private UserMapper userMapper;

    @BeforeEach
    void setUp() {
        ticketWorkflowService = new TicketWorkflowService();
        ticketMapper = mock(TicketMapper.class);
        ticketReplyMapper = mock(TicketReplyMapper.class);
        ticketStatusHistoryMapper = mock(TicketStatusHistoryMapper.class);
        userMapper = mock(UserMapper.class);
        ReflectionTestUtils.setField(ticketWorkflowService, "ticketMapper", ticketMapper);
        ReflectionTestUtils.setField(ticketWorkflowService, "ticketReplyMapper", ticketReplyMapper);
        ReflectionTestUtils.setField(ticketWorkflowService, "ticketStatusHistoryMapper", ticketStatusHistoryMapper);
        ReflectionTestUtils.setField(ticketWorkflowService, "userMapper", userMapper);
    }

    @Test
    void createSetsNewStatusAndWritesHistory() {
        User employee = user(11L, "user");
        when(userMapper.selectById(11L)).thenReturn(employee);
        NewTicketDTO dto = new NewTicketDTO();
        dto.setTitle("VPN failure");
        dto.setContent("Cannot connect");

        Ticket ticket = ticketWorkflowService.create(dto, 11L);

        assertThat(ticket.getUserId()).isEqualTo(11L);
        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.NEW.getCode());
        assertThat(ticket.getVersion()).isZero();
        verify(ticketMapper).insert(any(Ticket.class));
        verify(ticketStatusHistoryMapper).insert(any(TicketStatusHistory.class));
    }

    @Test
    void assignMovesNewTicketToAssigned() {
        when(userMapper.selectById(1L)).thenReturn(user(1L, "admin"));
        when(userMapper.selectById(2L)).thenReturn(user(2L, "admin"));
        when(ticketMapper.selectById(100L)).thenReturn(ticket(100L, 11L, TicketStatus.NEW, null));
        when(ticketMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);

        ticketWorkflowService.assign(100L, 2L, 1L, "assign");

        verify(ticketMapper).update(isNull(), any(UpdateWrapper.class));
        verify(ticketStatusHistoryMapper).insert(any(TicketStatusHistory.class));
    }

    @Test
    void replyRequiresAssignedTicket() {
        when(userMapper.selectById(2L)).thenReturn(user(2L, "admin"));
        when(ticketMapper.selectById(100L)).thenReturn(ticket(100L, 11L, TicketStatus.NEW, null));

        assertThatThrownBy(() -> ticketWorkflowService.reply(100L, "working on it", 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("请先分派处理人");
        verify(ticketReplyMapper, never()).insert(any(TicketReply.class));
    }

    @Test
    void replyRequiresCurrentAssignee() {
        when(userMapper.selectById(3L)).thenReturn(user(3L, "admin"));
        when(ticketMapper.selectById(100L)).thenReturn(ticket(100L, 11L, TicketStatus.ASSIGNED, 2L));

        assertThatThrownBy(() -> ticketWorkflowService.reply(100L, "working on it", 3L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("只有当前处理人可以回复");
        verify(ticketReplyMapper, never()).insert(any(TicketReply.class));
    }

    @Test
    void replyAddsRecordAndMovesAssignedTicketToInProgress() {
        when(userMapper.selectById(2L)).thenReturn(user(2L, "admin"));
        when(ticketMapper.selectById(100L)).thenReturn(ticket(100L, 11L, TicketStatus.ASSIGNED, 2L));
        when(ticketMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);

        ticketWorkflowService.reply(100L, "working on it", 2L);

        verify(ticketReplyMapper).insert(any(TicketReply.class));
        verify(ticketMapper).update(isNull(), any(UpdateWrapper.class));
        verify(ticketStatusHistoryMapper).insert(any(TicketStatusHistory.class));
    }

    @Test
    void resolveRejectsTerminalTicket() {
        when(userMapper.selectById(1L)).thenReturn(user(1L, "admin"));
        when(ticketMapper.selectById(100L)).thenReturn(ticket(100L, 11L, TicketStatus.CLOSED, 2L));

        assertThatThrownBy(() -> ticketWorkflowService.resolve(100L, 1L, "done"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("只有已分派或处理中的工单可以关闭");
    }

    @Test
    void employeeCannotCancelOthersTicket() {
        when(userMapper.selectById(22L)).thenReturn(user(22L, "user"));
        when(ticketMapper.selectById(100L)).thenReturn(ticket(100L, 11L, TicketStatus.ASSIGNED, 2L));

        assertThatThrownBy(() -> ticketWorkflowService.cancel(100L, 22L, "cancel"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("员工只能取消自己的工单");
    }

    @Test
    void conflictWhenOptimisticUpdateAffectsNoRows() {
        when(userMapper.selectById(1L)).thenReturn(user(1L, "admin"));
        when(userMapper.selectById(2L)).thenReturn(user(2L, "admin"));
        when(ticketMapper.selectById(100L)).thenReturn(ticket(100L, 11L, TicketStatus.NEW, null));
        when(ticketMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(0);

        assertThatThrownBy(() -> ticketWorkflowService.assign(100L, 2L, 1L, "assign"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("工单状态已变化");
    }

    private User user(Long id, String role) {
        return new User(id, "user" + id, "password", role, null);
    }

    private Ticket ticket(Long id, Long userId, TicketStatus status, Long assigneeId) {
        Ticket ticket = new Ticket();
        ticket.setId(id);
        ticket.setUserId(userId);
        ticket.setStatus(status.getCode());
        ticket.setAssigneeId(assigneeId);
        ticket.setVersion(0);
        return ticket;
    }
}
