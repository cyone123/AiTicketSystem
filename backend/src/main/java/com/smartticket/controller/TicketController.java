package com.smartticket.controller;

import com.smartticket.context.BaseContext;
import com.smartticket.dto.TicketActionDTO;
import com.smartticket.dto.TicketAssignDTO;
import com.smartticket.dto.TicketReplyDTO;
import com.smartticket.dto.NewTicketDTO;
import com.smartticket.vo.TicketDetailVO;
import com.smartticket.dto.TicketPageQueryDTO;
import com.smartticket.result.PageResult;
import com.smartticket.result.Result;
import com.smartticket.service.TicketWorkflowService;
import com.smartticket.service.impl.TicketServiceImpl;
import com.smartticket.vo.TicketsVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

/**
 * <p>
 *  前端控制器
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
@RestController
@Tag(name = "工单相关接口")
@RequestMapping("/ticket")
public class TicketController {

    @Resource
    private TicketServiceImpl ticketService;

    @Resource
    private TicketWorkflowService ticketWorkflowService;

    @Operation(summary = "创建新工单")
    @PostMapping("/new")
    public Result createNewTicket(@RequestBody NewTicketDTO newTicketDTO){
        ticketService.createNewTicket(newTicketDTO);
        return Result.success();
    }



    @Operation(summary = "查询某个用户或所有用户提交的所有工单")
    @PostMapping("/listByUser")
    public Result<PageResult<TicketsVO>> getTicketListByUser(@RequestBody TicketPageQueryDTO ticketPageQueryDTO){
        PageResult<TicketsVO> result = ticketService.pageQueryTicket(ticketPageQueryDTO);
        return Result.success(result);
    }

    @Operation(summary = "查看某个工单详情")
    @GetMapping("/detail")
    public Result<TicketDetailVO> getTicketDetail(@RequestParam Long ticketId){
        TicketDetailVO ticketDetailVO = ticketService.getTicketDetail(ticketId);
        return Result.success(ticketDetailVO);
    }

    @Operation(summary = "分派工单")
    @PostMapping("/{ticketId}/assign")
    public Result assign(@PathVariable Long ticketId, @RequestBody TicketAssignDTO ticketAssignDTO) {
        ticketWorkflowService.assign(ticketId, ticketAssignDTO.getAssigneeId(), BaseContext.getCurrentId(), ticketAssignDTO.getReason());
        return Result.success();
    }

    @Operation(summary = "转派工单")
    @PostMapping("/{ticketId}/reassign")
    public Result reassign(@PathVariable Long ticketId, @RequestBody TicketAssignDTO ticketAssignDTO) {
        ticketWorkflowService.reassign(ticketId, ticketAssignDTO.getAssigneeId(), BaseContext.getCurrentId(), ticketAssignDTO.getReason());
        return Result.success();
    }

    @Operation(summary = "回复工单")
    @PostMapping("/{ticketId}/reply")
    public Result reply(@PathVariable Long ticketId, @RequestBody TicketReplyDTO ticketReplyDTO) {
        ticketWorkflowService.reply(ticketId, ticketReplyDTO.getReplyContent(), BaseContext.getCurrentId());
        return Result.success();
    }

    @Operation(summary = "关闭工单")
    @PostMapping("/{ticketId}/resolve")
    public Result resolve(@PathVariable Long ticketId, @RequestBody(required = false) TicketActionDTO ticketActionDTO) {
        String reason = ticketActionDTO == null ? null : ticketActionDTO.getReason();
        ticketWorkflowService.resolve(ticketId, BaseContext.getCurrentId(), reason);
        return Result.success();
    }

    @Operation(summary = "取消工单")
    @PostMapping("/{ticketId}/cancel")
    public Result cancel(@PathVariable Long ticketId, @RequestBody(required = false) TicketActionDTO ticketActionDTO) {
        String reason = ticketActionDTO == null ? null : ticketActionDTO.getReason();
        ticketWorkflowService.cancel(ticketId, BaseContext.getCurrentId(), reason);
        return Result.success();
    }

    @Operation(summary = "关闭某个工单")
    @GetMapping("/resolve")
    public Result resolveLegacy(@RequestParam Long ticketId){
        ticketWorkflowService.resolve(ticketId, BaseContext.getCurrentId(), null);
        return Result.success();
    }

    @Operation(summary = "取消某个工单")
    @GetMapping("/cancel")
    public Result cancelLegacy(@RequestParam Long ticketId){
        ticketWorkflowService.cancel(ticketId, BaseContext.getCurrentId(), null);
        return Result.success();
    }

}
