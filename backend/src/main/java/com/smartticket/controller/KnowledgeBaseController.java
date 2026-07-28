package com.smartticket.controller;

import com.smartticket.dto.KnowledgeBaseDTO;
import com.smartticket.dto.KnowledgeBaseStatusDTO;
import com.smartticket.result.Result;
import com.smartticket.service.AdminAccessService;
import com.smartticket.service.KnowledgeBaseService;
import com.smartticket.vo.KnowledgeBaseVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/knowledge-base")
@Tag(name = "知识库管理接口")
public class KnowledgeBaseController {

    @Resource
    private KnowledgeBaseService knowledgeBaseService;
    @Resource
    private AdminAccessService adminAccessService;

    @GetMapping
    @Operation(summary = "获取知识库列表")
    public Result<List<KnowledgeBaseVO>> list() {
        adminAccessService.requireAdmin();
        return Result.success(knowledgeBaseService.listKnowledgeBases());
    }

    @PostMapping
    @Operation(summary = "新建知识库")
    public Result<KnowledgeBaseVO> create(@RequestBody KnowledgeBaseDTO dto) {
        adminAccessService.requireAdmin();
        return Result.success(knowledgeBaseService.create(dto));
    }

    @PutMapping("/{id}")
    @Operation(summary = "编辑知识库")
    public Result<KnowledgeBaseVO> update(@PathVariable Long id, @RequestBody KnowledgeBaseDTO dto) {
        adminAccessService.requireAdmin();
        return Result.success(knowledgeBaseService.update(id, dto));
    }

    @PutMapping("/{id}/status")
    @Operation(summary = "启用或停用知识库")
    public Result<KnowledgeBaseVO> updateStatus(@PathVariable Long id,
                                                @RequestBody KnowledgeBaseStatusDTO dto) {
        adminAccessService.requireAdmin();
        return Result.success(knowledgeBaseService.updateStatus(id, dto == null ? null : dto.getStatus()));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "删除空知识库")
    public Result<Void> delete(@PathVariable Long id) {
        adminAccessService.requireAdmin();
        knowledgeBaseService.deleteEmpty(id);
        return Result.success();
    }
}
