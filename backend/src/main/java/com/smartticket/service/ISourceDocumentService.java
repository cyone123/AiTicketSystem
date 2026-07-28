package com.smartticket.service;

import com.smartticket.dto.DocumentPageQueryDTO;
import com.smartticket.entity.SourceDocument;
import com.baomidou.mybatisplus.extension.service.IService;
import com.smartticket.result.PageResult;
import com.smartticket.vo.DocumentBatchIngestResultVO;
import com.smartticket.vo.DocumentIngestJobVO;
import com.smartticket.vo.SourceDocumentVO;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
public interface ISourceDocumentService extends IService<SourceDocument> {

    DocumentIngestJobVO ingest(Long documentId);

    DocumentBatchIngestResultVO ingestBatch(List<Long> documentIds);

    SourceDocumentVO upload(Long knowledgeBaseId, MultipartFile file) throws IOException;

    PageResult<SourceDocumentVO> pageQuery(DocumentPageQueryDTO documentPageQueryDTO);

    void delete(Long documentId);

    DocumentIngestJobVO getIngestJob(Long jobId);

    DocumentIngestJobVO getActiveIngestJob(Long documentId);
}
