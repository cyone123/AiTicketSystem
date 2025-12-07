package com.smartticket.controller;

import com.smartticket.dto.DocumentPageQueryDTO;
import com.smartticket.result.PageResult;
import com.smartticket.result.Result;
import com.smartticket.service.impl.SourceDocumentServiceImpl;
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

    @Operation(summary = "文档嵌入向量库")
    @GetMapping("/ingest")
    public Result ingest(@RequestParam Integer documentId){
        documentService.ingest(documentId);
        return Result.success();
    }

    @Operation(summary = "文档上传")
    @PostMapping("/upload")
    public Result<SourceDocumentVO> upload(@RequestParam("file") MultipartFile file){
        SourceDocumentVO documentVO = documentService.upload(file);
        return Result.success(documentVO);
    }

    @Operation(summary = "获取文档列表")
    @PostMapping("/list")
    public Result<PageResult<SourceDocumentVO>> getList(@RequestBody DocumentPageQueryDTO documentPageQueryDTO){
        PageResult<SourceDocumentVO> result = documentService.pageQuery(documentPageQueryDTO);
        return Result.success(result);
    }

    @Operation(summary = "删除文档")
    @GetMapping("/delete")
    public Result delete(@RequestParam Integer documentId){
        documentService.delete(documentId);
        return Result.success();
    }
}
