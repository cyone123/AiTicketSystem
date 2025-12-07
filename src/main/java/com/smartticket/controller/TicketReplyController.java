package com.smartticket.controller;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.smartticket.dto.TicketReplyDTO;
import com.smartticket.entity.Ticket;
import com.smartticket.result.Result;
import com.smartticket.service.impl.TicketReplyServiceImpl;
import io.swagger.v3.oas.annotations.Operation;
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
@RequestMapping("/ticketReply")
public class TicketReplyController {

    @Resource
    private TicketReplyServiceImpl ticketReplyService;

    @Operation(summary = "回复某个工单")
    @PostMapping("/reply")
    public Result reply(@RequestBody TicketReplyDTO ticketReplyDTO){
        ticketReplyService.reply(ticketReplyDTO);
        return Result.success();
    }

}
