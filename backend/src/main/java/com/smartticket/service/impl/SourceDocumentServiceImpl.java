package com.smartticket.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smartticket.ai.utils.EmbeddingStoreIngestorUtils;
import com.smartticket.constant.SourceDocumentStatus;
import com.smartticket.dto.DocumentPageQueryDTO;
import com.smartticket.entity.SourceDocument;
import com.smartticket.exception.BusinessException;
import com.smartticket.exception.FileIsEmptyException;
import com.smartticket.mapper.DocumentIngestJobMapper;
import com.smartticket.mapper.SourceDocumentMapper;
import com.smartticket.properties.FileProperties;
import com.smartticket.result.PageResult;
import com.smartticket.service.DocumentIngestJobService;
import com.smartticket.service.ISourceDocumentService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smartticket.vo.DocumentIngestJobVO;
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
import java.util.List;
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

    @Override
    public DocumentIngestJobVO ingest(Integer documentId) {
        return documentIngestJobService.submit(documentId);
    }

    @Override
    public SourceDocumentVO upload(MultipartFile file) {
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
            this.save(uploadedDocument);
            return toVO(uploadedDocument);
        } catch (IOException e) {
            throw new RuntimeException(e.getMessage());
        }
    }

    @Override
    public PageResult<SourceDocumentVO> pageQuery(DocumentPageQueryDTO pageQueryDTO) {

        Page<SourceDocument> pageResult = sourceDocumentMapper.selectPage(Page.of(pageQueryDTO.getCurrentPage(), pageQueryDTO.getPageSize()), Wrappers.emptyWrapper());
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
    public void delete(Integer documentId) {
        SourceDocument document = sourceDocumentMapper.selectById(documentId);
        if (document == null) {
            throw new BusinessException("源文档不存在");
        }
        DocumentIngestJobVO activeJob = documentIngestJobService.getActiveJob(documentId);
        if (activeJob != null) {
            throw new BusinessException("文档正在处理中，无法删除");
        }
        ragEvalDatasetService.markCasesReviewNeededBySourceDocument(Long.valueOf(documentId));
        ingestorUtils.deleteEmbeddings(documentId);
        sourceDocumentMapper.deleteById(documentId);
    }

    @Override
    public DocumentIngestJobVO getIngestJob(Long jobId) {
        return documentIngestJobService.getJob(jobId);
    }

    @Override
    public DocumentIngestJobVO getActiveIngestJob(Integer documentId) {
        return documentIngestJobService.getActiveJob(documentId);
    }

    private String getFileExtension(String filename) {
        return Optional.ofNullable(filename)
                .filter(f -> f.contains("."))
                .map(f -> f.substring(filename.lastIndexOf("."))
                ).orElse("");
    }

    private SourceDocumentVO toVO(SourceDocument sourceDocument) {
        return SourceDocumentVO.builder()
                .id(sourceDocument.getId())
                .title(sourceDocument.getTitle())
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
