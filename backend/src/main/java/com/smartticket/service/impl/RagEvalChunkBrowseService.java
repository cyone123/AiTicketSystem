package com.smartticket.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.smartticket.ai.elasticsearch.ElasticsearchChunkDocument;
import com.smartticket.ai.elasticsearch.ElasticsearchChunkIndexService;
import com.smartticket.constant.SourceDocumentStatus;
import com.smartticket.entity.KnowledgeBase;
import com.smartticket.entity.SourceDocument;
import com.smartticket.exception.BusinessException;
import com.smartticket.mapper.KnowledgeBaseMapper;
import com.smartticket.mapper.SourceDocumentMapper;
import com.smartticket.vo.RagEvalChunkOptionVO;
import com.smartticket.vo.RagEvalDocumentOptionVO;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 评估样例编辑时的文档/Chunk选择支持：列出可用文档及其当前ready版本的chunk。
 */
@Service
public class RagEvalChunkBrowseService {

    private static final int MAX_CHUNKS = 2000;
    private static final int PREVIEW_CHARS = 150;

    @Resource
    private SourceDocumentMapper sourceDocumentMapper;
    @Resource
    private KnowledgeBaseMapper knowledgeBaseMapper;
    @Resource
    private ElasticsearchChunkIndexService elasticsearchChunkIndexService;

    public List<RagEvalDocumentOptionVO> listDocuments() {
        List<SourceDocument> documents = sourceDocumentMapper.selectList(
                new QueryWrapper<SourceDocument>().orderByDesc("id"));
        List<Long> knowledgeBaseIds = documents.stream()
                .map(SourceDocument::getKnowledgeBaseId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, KnowledgeBase> knowledgeBases = knowledgeBaseIds.isEmpty()
                ? Map.of()
                : knowledgeBaseMapper.selectBatchIds(knowledgeBaseIds).stream()
                        .collect(Collectors.toMap(KnowledgeBase::getId, Function.identity()));
        return documents.stream()
                .map(document -> RagEvalDocumentOptionVO.builder()
                        .id(document.getId())
                        .title(document.getTitle())
                        .knowledgeBaseName(knowledgeBases.containsKey(document.getKnowledgeBaseId())
                                ? knowledgeBases.get(document.getKnowledgeBaseId()).getName()
                                : null)
                        .status(document.getStatus())
                        .ready(document.getStatus() != null
                                && document.getStatus() == SourceDocumentStatus.READY
                                && StringUtils.hasText(document.getReadyIngestVersion()))
                        .build())
                .toList();
    }

    public List<RagEvalChunkOptionVO> listChunks(Long documentId) {
        if (documentId == null) {
            throw new BusinessException("文档ID不能为空");
        }
        SourceDocument document = sourceDocumentMapper.selectById(documentId);
        if (document == null) {
            throw new BusinessException("文档不存在");
        }
        if (!StringUtils.hasText(document.getReadyIngestVersion())) {
            throw new BusinessException("文档尚未完成入库，暂无可选择的Chunk");
        }
        if (!elasticsearchChunkIndexService.isEnabled()) {
            throw new BusinessException("Elasticsearch未启用，无法列出文档Chunk");
        }
        List<ElasticsearchChunkDocument> chunks = elasticsearchChunkIndexService
                .listBySourceDocument(documentId, document.getReadyIngestVersion(), MAX_CHUNKS);
        return chunks.stream()
                .map(chunk -> RagEvalChunkOptionVO.builder()
                        .chunkId(documentId + ":" + chunk.getChunkIndex())
                        .chunkIndex(parseIndex(chunk.getChunkIndex()))
                        .textPreview(preview(chunk.getText()))
                        .build())
                .sorted(Comparator.comparing(vo -> vo.getChunkIndex() == null ? Integer.MAX_VALUE : vo.getChunkIndex()))
                .toList();
    }

    private Integer parseIndex(String chunkIndex) {
        try {
            return Integer.valueOf(chunkIndex);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String preview(String text) {
        if (text == null) {
            return "";
        }
        String normalized = text.replaceAll("\\s+", " ").trim();
        return normalized.length() <= PREVIEW_CHARS ? normalized : normalized.substring(0, PREVIEW_CHARS) + "…";
    }
}
