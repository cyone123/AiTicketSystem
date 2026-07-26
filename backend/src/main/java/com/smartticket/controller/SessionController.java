package com.smartticket.controller;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.conditions.update.UpdateChainWrapper;
import com.smartticket.dto.NewSessionDTO;
import com.smartticket.dto.SessionPageQueryDTO;
import com.smartticket.entity.Session;
import com.smartticket.result.PageResult;
import com.smartticket.result.Result;
import com.smartticket.service.impl.SessionServiceImpl;
import com.smartticket.vo.MessageVO;
import com.smartticket.vo.SessionVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/session")
@Tag(name = "会话相关接口")
public class SessionController {

    @Resource
    private SessionServiceImpl sessionService;

    @Operation(summary = "新建会话")
    @PostMapping("/new")
    public Result createNewSession(@RequestBody NewSessionDTO newSessionDTO){
        sessionService.createNewSession(newSessionDTO);
        return Result.success();
    }


    @Operation(summary = "获取当前用户的所有会话")
    @GetMapping("/getSessionList")
    public Result<List<SessionVO>> getAllSession(@RequestParam Long userId){
        List<SessionVO> sessionVOS = sessionService.getSessionList(userId);
        return Result.success(sessionVOS);
    }

    @Operation(summary = "加载特定对话的消息列表")
    @GetMapping("/getMessages")
    public Result<List<MessageVO>> getMessages(@RequestParam Long userId, @RequestParam String sessionId){
        List<MessageVO> messageVOList = sessionService.getMessages(userId, sessionId);
        return Result.success(messageVOList);
    }

    @Operation(summary = "更新会话时间")
    @GetMapping("/updateTime")
    public Result updateTime(@RequestParam Long userId, @RequestParam String sessionId){
        sessionService.update(new UpdateWrapper<Session>().eq("user_id", userId).eq("id", sessionId).setSql("update_time = NOW()"));
        return Result.success();
    }

    @Operation(summary = "更新会话标题")
    @PostMapping("/updateTitle")
    public Result updateTitle(@RequestParam Long userId, @RequestParam String sessionId, @RequestParam String title){
        sessionService.update(new UpdateWrapper<Session>()
                .eq("user_id", userId).eq("id", sessionId)
                .set("title", title).setSql("update_time = NOW()"));
        return Result.success();
    }

    @Operation(summary = "删除特定对话")
    @GetMapping("/delete")
    public Result deleteSession(@RequestParam Long userId, @RequestParam String sessionId){
        sessionService.deleteSession(userId, sessionId);
        return Result.success();
    }

    @Operation(summary = "分页查询所有会话")
    @PostMapping("/pageQuerySessions")
    public Result<PageResult<SessionVO>> pageQueryAllSession(@RequestBody SessionPageQueryDTO sessionPageQueryDTO){
        PageResult<SessionVO> pageResult = sessionService.pageQueryAllSession(sessionPageQueryDTO);
        return Result.success(pageResult);
    }

}
