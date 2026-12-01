package com.smartticket.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smartticket.ai.utils.EmbeddingStoreIngestorUtils;
import com.smartticket.constant.SourceDocumentStatus;
import com.smartticket.dto.DocumentPageQueryDTO;
import com.smartticket.entity.SourceDocument;
import com.smartticket.entity.KnowledgeBase;
import com.smartticket.exception.BusinessException;
import com.smartticket.exception.FileIsEmptyException;
import com.smartticket.mapper.DocumentIngestJobMapper;
import com.smartticket.mapper.SourceDocumentMapper;
import com.smartticket.properties.FileProperties;
import com.smartticket.result.PageResult;
import com.smartticket.service.DocumentIngestBatchMetricsService;
import com.smartticket.service.DocumentIngestJobService;
import com.smartticket.service.ISourceDocumentService;
import com.smartticket.service.KnowledgeBaseService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smartticket.vo.DocumentIngestJobVO;
import com.smartticket.vo.DocumentBatchIngestItemVO;
import com.smartticket.vo.DocumentBatchIngestResultVO;
import com.smartticket.vo.SourceDocumentVO;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
@Slf4j
@Service
public class SourceDocumentServiceImpl extends ServiceImpl<SourceDocumentMapper, SourceDocument> implements ISourceDocumentService {

    private static final int MAX_BATCH_INGEST_SIZE = 100;

    @Resource
    private EmbeddingStoreIngestorUtils ingestorUtils;

    @Resource
    private FileProperties fileProperties;

    @Resource
    private SourceDocumentMapper sourceDocumentMapper;
    @Resource
    private DocumentIngestJobMapper documentIngestJobMapper;
    @Resource
    private RagEvalDatasetServiceImpl ragEvalDatasetService;
    @Resource
    private DocumentIngestJobService documentIngestJobService;
    @Resource
    private DocumentIngestBatchMetricsService documentIngestBatchMetricsService;
    @Resource
    private KnowledgeBaseService knowledgeBaseService;

    @Override
    public DocumentIngestJobVO ingest(Long documentId) {
        return documentIngestJobService.submit(documentId);
    }

    @Override
    public DocumentBatchIngestResultVO ingestBatch(List<Long> documentIds) {
        if (documentIds == null || documentIds.isEmpty()) {
            throw new BusinessException("请至少选择一个文档");
        }

        List<Long> distinctDocumentIds = new ArrayList<>(new LinkedHashSet<>(documentIds));
        if (distinctDocumentIds.size() > MAX_BATCH_INGEST_SIZE) {
            throw new BusinessException("单次最多提交100个文档");
        }
        if (distinctDocumentIds.stream().anyMatch(Objects::isNull)) {
            throw new BusinessException("文档ID不合法");
        }

        LocalDateTime submittedAt = LocalDateTime.now();
        List<DocumentBatchIngestItemVO> results = new ArrayList<>(distinctDocumentIds.size());
        List<Long> submittedJobIds = new ArrayList<>(distinctDocumentIds.size());
        for (Long documentId : distinctDocumentIds) {
            try {
                DocumentIngestJobVO job = documentIngestJobService.submit(documentId);
                results.add(DocumentBatchIngestItemVO.builder()
                        .documentId(documentId)
                        .success(true)
                        .job(job)
                        .build());
                if (job != null && job.getId() != null) {
                    submittedJobIds.add(job.getId());
                }
            } catch (BusinessException e) {
                results.add(DocumentBatchIngestItemVO.builder()
                        .documentId(documentId)
                        .success(false)
                        .message(e.getMessage())
                        .build());
            }
        }

        // 任务是异步执行的，这里只登记批次；真实耗时指标由批次结算时统一输出
        String batchId = documentIngestBatchMetricsService.register(
                distinctDocumentIds.size(),
                submittedJobIds,
                submittedAt
        );

        return DocumentBatchIngestResultVO.builder()
                .batchId(batchId)
                .requestedCount(distinctDocumentIds.size())
                .submittedCount(submittedJobIds.size())
                .failedCount(distinctDocumentIds.size() - submittedJobIds.size())
                .results(results)
                .build();
    }

    @Override
    public SourceDocumentVO upload(Long knowledgeBaseId, MultipartFile file) {
        knowledgeBaseService.requireEnabled(knowledgeBaseId);
        if (file.isEmpty()) {
            throw new FileIsEmptyException("上传的文件为空");
        }
        String originalFilename = file.getOriginalFilename();
        Path uploadPath = Paths.get(fileProperties.getLocation());
        String name = UUID.randomUUID() + getFileExtension(originalFilename);
        Path filePath = uploadPath.resolve(name);

        try {
            file.transferTo(filePath.toFile());
            log.info("文档上传完成");
            SourceDocument uploadedDocument = new SourceDocument(null, originalFilename, name, LocalDateTime.now(), SourceDocumentStatus.UPLOADED);
            uploadedDocument.setKnowledgeBaseId(knowledgeBaseId);
            this.save(uploadedDocument);
            return toVO(uploadedDocument);
        } catch (IOException e) {
            throw new RuntimeException(e.getMessage());
        }
    }

    @Override
    public PageResult<SourceDocumentVO> pageQuery(DocumentPageQueryDTO pageQueryDTO) {
        if (pageQueryDTO == null) {
            throw new BusinessException("分页参数不能为空");
        }
        knowledgeBaseService.requireKnowledgeBase(pageQueryDTO.getKnowledgeBaseId());
        int currentPage = pageQueryDTO.getCurrentPage() == null ? 1 : pageQueryDTO.getCurrentPage();
        int pageSize = pageQueryDTO.getPageSize() == null ? 10 : pageQueryDTO.getPageSize();
        Page<SourceDocument> pageResult = sourceDocumentMapper.selectPage(
                Page.of(currentPage, pageSize),
                Wrappers.<SourceDocument>query()
                        .eq("knowledge_base_id", pageQueryDTO.getKnowledgeBaseId())
                        .orderByDesc("id"));
        List<SourceDocument> sourceDocuments = pageResult.getRecords();

        ArrayList<SourceDocumentVO> sourceDocumentVOS = new ArrayList<>();
        for (SourceDocument sourceDocument : sourceDocuments) {
            sourceDocumentVOS.add(toVO(sourceDocument));
        }

        PageResult<SourceDocumentVO> result = new PageResult<>();
        result.setResults(sourceDocumentVOS);
        result.setTotalCount(pageResult.getTotal());
        return result;
    }

    @Override
    public void delete(Long documentId) {
        SourceDocument document = sourceDocumentMapper.selectById(documentId);
        if (document == null) {
            throw new BusinessException("源文档不存在");
        }
        DocumentIngestJobVO activeJob = documentIngestJobService.getActiveJob(documentId);
        if (activeJob != null) {
            throw new BusinessException("文档正在处理中，无法删除");
        }
        ragEvalDatasetService.markCasesReviewNeededBySourceDocument(documentId);
        ingestorUtils.deleteEmbeddings(documentId);
        sourceDocumentMapper.deleteById(documentId);
        ingestorUtils.deleteParsingArtifacts(documentId);
    }

    @Override
    public DocumentIngestJobVO getIngestJob(Long jobId) {
        return documentIngestJobService.getJob(jobId);
    }

    @Override
    public DocumentIngestJobVO getActiveIngestJob(Long documentId) {
        return documentIngestJobService.getActiveJob(documentId);
    }

    private String getFileExtension(String filename) {
        return Optional.ofNullable(filename)
                .filter(f -> f.contains("."))
                .map(f -> f.substring(filename.lastIndexOf("."))
                ).orElse("");
    }

    private SourceDocumentVO toVO(SourceDocument sourceDocument) {
        KnowledgeBase knowledgeBase = sourceDocument.getKnowledgeBaseId() == null
                ? null
                : knowledgeBaseService.getById(sourceDocument.getKnowledgeBaseId());
        return SourceDocumentVO.builder()
                .id(sourceDocument.getId())
                .title(sourceDocument.getTitle())
                .knowledgeBaseId(sourceDocument.getKnowledgeBaseId())
                .knowledgeBaseName(knowledgeBase == null ? null : knowledgeBase.getName())
                .createTime(sourceDocument.getCreateTime())
                .status(sourceDocument.getStatus())
                .currentIngestJobId(sourceDocument.getCurrentIngestJobId())
                .ingestJobStatus(resolveIngestJobStatus(sourceDocument.getCurrentIngestJobId()))
                .readyIngestVersion(sourceDocument.getReadyIngestVersion())
                .ingestPhase(sourceDocument.getIngestPhase())
                .ingestProgressCurrent(sourceDocument.getIngestProgressCurrent())
                .ingestProgressTotal(sourceDocument.getIngestProgressTotal())
                .ingestErrorMessage(sourceDocument.getIngestErrorMessage())
                .build();
    }

    private String resolveIngestJobStatus(Long jobId) {
        if (jobId == null) {
            return null;
        }
        return Optional.ofNullable(documentIngestJobMapper.selectById(jobId))
                .map(job -> job.getStatus())
                .orElse(null);
    }
}
