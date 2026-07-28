package com.smartticket.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smartticket.constant.KnowledgeBaseStatus;
import com.smartticket.constant.SourceDocumentStatus;
import com.smartticket.dto.KnowledgeBaseDTO;
import com.smartticket.entity.KnowledgeBase;
import com.smartticket.entity.SourceDocument;
import com.smartticket.exception.BusinessException;
import com.smartticket.mapper.KnowledgeBaseMapper;
import com.smartticket.mapper.SourceDocumentMapper;
import com.smartticket.service.impl.RagEvalDatasetServiceImpl;
import com.smartticket.vo.KnowledgeBaseVO;
import jakarta.annotation.Resource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Service
public class KnowledgeBaseService extends ServiceImpl<KnowledgeBaseMapper, KnowledgeBase> {

    @Resource
    private SourceDocumentMapper sourceDocumentMapper;
    @Resource
    private RagEvalDatasetServiceImpl ragEvalDatasetService;

    public List<KnowledgeBaseVO> listKnowledgeBases() {
        return query().orderByDesc("id").list().stream().map(this::toVO).toList();
    }

    public List<KnowledgeBase> listEnabled() {
        return query()
                .eq("status", KnowledgeBaseStatus.ENABLED)
                .orderByAsc("id")
                .list();
    }

    @Transactional(rollbackFor = Exception.class)
    public KnowledgeBaseVO create(KnowledgeBaseDTO dto) {
        KnowledgeBase knowledgeBase = new KnowledgeBase();
        applyAndValidate(knowledgeBase, dto);
        knowledgeBase.setStatus(KnowledgeBaseStatus.ENABLED);
        LocalDateTime now = LocalDateTime.now();
        knowledgeBase.setCreateTime(now);
        knowledgeBase.setUpdateTime(now);
        try {
            save(knowledgeBase);
        } catch (DuplicateKeyException e) {
            throw new BusinessException("知识库名称已存在");
        }
        return toVO(knowledgeBase);
    }

    @Transactional(rollbackFor = Exception.class)
    public KnowledgeBaseVO update(Long id, KnowledgeBaseDTO dto) {
        KnowledgeBase knowledgeBase = requireKnowledgeBase(id);
        String previousName = knowledgeBase.getName();
        String previousDescription = knowledgeBase.getDescription();
        applyAndValidate(knowledgeBase, dto);
        boolean routingMetadataChanged = !Objects.equals(previousName, knowledgeBase.getName())
                || !Objects.equals(previousDescription, knowledgeBase.getDescription());
        knowledgeBase.setUpdateTime(LocalDateTime.now());
        try {
            updateById(knowledgeBase);
        } catch (DuplicateKeyException e) {
            throw new BusinessException("知识库名称已存在");
        }
        if (routingMetadataChanged) {
            ragEvalDatasetService.markCasesReviewNeededByKnowledgeBase(id);
        }
        return toVO(knowledgeBase);
    }

    @Transactional(rollbackFor = Exception.class)
    public KnowledgeBaseVO updateStatus(Long id, Integer status) {
        if (status == null || (status != KnowledgeBaseStatus.ENABLED && status != KnowledgeBaseStatus.DISABLED)) {
            throw new BusinessException("知识库状态只能为0或1");
        }
        KnowledgeBase knowledgeBase = requireKnowledgeBase(id);
        boolean statusChanged = !Objects.equals(knowledgeBase.getStatus(), status);
        knowledgeBase.setStatus(status);
        knowledgeBase.setUpdateTime(LocalDateTime.now());
        updateById(knowledgeBase);
        if (statusChanged) {
            ragEvalDatasetService.markCasesReviewNeededByKnowledgeBase(id);
        }
        return toVO(knowledgeBase);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteEmpty(Long id) {
        requireKnowledgeBase(id);
        Long documentCount = sourceDocumentMapper.selectCount(
                new QueryWrapper<SourceDocument>().eq("knowledge_base_id", id));
        if (documentCount != null && documentCount > 0) {
            throw new BusinessException("知识库内仍有文档，无法删除");
        }
        ragEvalDatasetService.markCasesReviewNeededByKnowledgeBase(id);
        removeById(id);
    }

    public KnowledgeBase requireEnabled(Long id) {
        KnowledgeBase knowledgeBase = requireKnowledgeBase(id);
        if (knowledgeBase.getStatus() == null || knowledgeBase.getStatus() != KnowledgeBaseStatus.ENABLED) {
            throw new BusinessException("知识库已停用");
        }
        return knowledgeBase;
    }

    public KnowledgeBase requireKnowledgeBase(Long id) {
        if (id == null) {
            throw new BusinessException("知识库ID不能为空");
        }
        KnowledgeBase knowledgeBase = getById(id);
        if (knowledgeBase == null) {
            throw new BusinessException("知识库不存在");
        }
        return knowledgeBase;
    }

    private void applyAndValidate(KnowledgeBase knowledgeBase, KnowledgeBaseDTO dto) {
        if (dto == null) {
            throw new BusinessException("知识库参数不能为空");
        }
        String name = dto.getName() == null ? null : dto.getName().trim();
        String description = dto.getDescription() == null ? null : dto.getDescription().trim();
        if (!StringUtils.hasText(name) || name.length() > 128) {
            throw new BusinessException("知识库名称长度必须为1到128个字符");
        }
        if (!StringUtils.hasText(description) || description.length() > 500) {
            throw new BusinessException("知识库描述长度必须为1到500个字符");
        }
        knowledgeBase.setName(name);
        knowledgeBase.setDescription(description);
    }

    private KnowledgeBaseVO toVO(KnowledgeBase knowledgeBase) {
        Long documentCount = sourceDocumentMapper.selectCount(
                new QueryWrapper<SourceDocument>().eq("knowledge_base_id", knowledgeBase.getId()));
        Long readyCount = sourceDocumentMapper.selectCount(
                new QueryWrapper<SourceDocument>()
                        .eq("knowledge_base_id", knowledgeBase.getId())
                        .eq("status", SourceDocumentStatus.READY)
                        .isNotNull("ready_ingest_version"));
        return KnowledgeBaseVO.builder()
                .id(knowledgeBase.getId())
                .name(knowledgeBase.getName())
                .description(knowledgeBase.getDescription())
                .status(knowledgeBase.getStatus())
                .documentCount(documentCount == null ? 0 : documentCount)
                .readyDocumentCount(readyCount == null ? 0 : readyCount)
                .createTime(knowledgeBase.getCreateTime())
                .updateTime(knowledgeBase.getUpdateTime())
                .build();
    }
}
