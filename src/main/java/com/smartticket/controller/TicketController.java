package com.smartticket.controller;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.smartticket.constant.TicketConstant;
import com.smartticket.dto.NewTicketDTO;
import com.smartticket.entity.Ticket;
import com.smartticket.vo.TicketDetailVO;
import com.smartticket.dto.TicketPageQueryDTO;
import com.smartticket.result.PageResult;
import com.smartticket.result.Result;
import com.smartticket.service.impl.TicketServiceImpl;
import com.smartticket.vo.TicketsVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;
import org.springframework.stereotype.Controller;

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

    @Operation(summary = "某个工单")
    @GetMapping("/resolve")
    public Result resolve(@RequestParam Long ticketId){
        ticketService.update(new UpdateWrapper<Ticket>().eq("id", ticketId).set("status", TicketConstant.COMPLETED));
        return Result.success();
    }

    @Operation(summary = "取消某个工单")
    @GetMapping("/cancel")
    public Result cancel(@RequestParam Long ticketId){
        ticketService.update(new UpdateWrapper<Ticket>().eq("id", ticketId).set("status", TicketConstant.CANCEL));
        return Result.success();
    }

}
