package com.smartticket.controller;

import com.smartticket.dto.DocumentBatchIngestDTO;
import com.smartticket.dto.DocumentPageQueryDTO;
import com.smartticket.result.PageResult;
import com.smartticket.result.Result;
import com.smartticket.service.AdminAccessService;
import com.smartticket.service.impl.SourceDocumentServiceImpl;
import com.smartticket.vo.DocumentBatchIngestResultVO;
import com.smartticket.vo.DocumentIngestJobVO;
import com.smartticket.vo.SourceDocumentVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * <p>
 *  前端控制器
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
@RestController
@Tag(name = "文档相关接口")
@RequestMapping("/document")
public class DocumentController {

    @Resource
    private SourceDocumentServiceImpl documentService;
    @Resource
    private AdminAccessService adminAccessService;

    @Operation(summary = "文档嵌入向量库")
    @GetMapping("/ingest")
    public Result<DocumentIngestJobVO> ingest(@RequestParam Long documentId){
        adminAccessService.requireAdmin();
        DocumentIngestJobVO job = documentService.ingest(documentId);
        return Result.success(job);
    }

    @Operation(summary = "批量提交文档嵌入任务")
    @PostMapping("/ingest/batch")
    public Result<DocumentBatchIngestResultVO> batchIngest(@RequestBody DocumentBatchIngestDTO batchIngestDTO) {
        adminAccessService.requireAdmin();
        return Result.success(documentService.ingestBatch(
                batchIngestDTO == null ? null : batchIngestDTO.getDocumentIds()
        ));
    }

    @Operation(summary = "获取文档嵌入任务状态")
    @GetMapping("/ingest/job")
    public Result<DocumentIngestJobVO> getIngestJob(@RequestParam Long jobId) {
        adminAccessService.requireAdmin();
        return Result.success(documentService.getIngestJob(jobId));
    }

    @Operation(summary = "获取文档当前嵌入任务")
    @GetMapping("/ingest/active")
    public Result<DocumentIngestJobVO> getActiveIngestJob(@RequestParam Long documentId) {
        adminAccessService.requireAdmin();
        return Result.success(documentService.getActiveIngestJob(documentId));
    }

    @Operation(summary = "文档上传")
    @PostMapping("/upload")
    public Result<SourceDocumentVO> upload(@RequestParam Long knowledgeBaseId,
                                           @RequestParam("file") MultipartFile file){
        adminAccessService.requireAdmin();
        SourceDocumentVO documentVO = documentService.upload(knowledgeBaseId, file);
        return Result.success(documentVO);
    }

    @Operation(summary = "获取文档列表")
    @PostMapping("/list")
    public Result<PageResult<SourceDocumentVO>> getList(@RequestBody DocumentPageQueryDTO documentPageQueryDTO){
        adminAccessService.requireAdmin();
        PageResult<SourceDocumentVO> result = documentService.pageQuery(documentPageQueryDTO);
        return Result.success(result);
    }

    @Operation(summary = "删除文档")
    @GetMapping("/delete")
    public Result delete(@RequestParam Long documentId){
        adminAccessService.requireAdmin();
        documentService.delete(documentId);
        return Result.success();
    }
}
