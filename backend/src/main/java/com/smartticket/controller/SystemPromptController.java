package com.smartticket.controller;

import com.smartticket.entity.SystemPrompt;
import com.smartticket.result.Result;
import com.smartticket.service.impl.SystemPromptServiceImpl;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Tag(name = "系统提示词接口")
@RequestMapping("/prompt")
public class SystemPromptController {

    @Resource
    private SystemPromptServiceImpl systemPromptService;

    @Operation(summary = "获取所有提示词")
    @GetMapping("")
    public Result<List<SystemPrompt>> getPrompts(){
        List<SystemPrompt> prompts = systemPromptService.query().list();
        return Result.success(prompts);
    }

    @Operation(summary = "新增或修改某个提示词")
    @PutMapping("")
    public Result addOrUpdate(@RequestBody SystemPrompt systemPrompt){
        systemPromptService.addOrUpdate(systemPrompt);
        return Result.success();
    }

    @Operation(summary = "删除某个提示词")
    @DeleteMapping("")
    public Result deletePrompt(@RequestParam Integer id){
        systemPromptService.removeById(id);
        return Result.success();
    }

    @Operation(summary = "开启或关闭某个提示词")
    @PutMapping("/enableOrNot")
    public Result enableOrNot(@RequestParam Integer id, @RequestParam Integer status){
        systemPromptService.enableOrNot(id, status);
        return Result.success();
    }

}
