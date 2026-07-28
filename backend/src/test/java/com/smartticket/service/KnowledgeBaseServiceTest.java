package com.smartticket.service;

import com.smartticket.dto.KnowledgeBaseDTO;
import com.smartticket.entity.KnowledgeBase;
import com.smartticket.exception.BusinessException;
import com.smartticket.mapper.KnowledgeBaseMapper;
import com.smartticket.mapper.SourceDocumentMapper;
import com.smartticket.service.impl.RagEvalDatasetServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class KnowledgeBaseServiceTest {

    private KnowledgeBaseService service;
    private KnowledgeBaseMapper mapper;
    private SourceDocumentMapper sourceDocumentMapper;
    private RagEvalDatasetServiceImpl ragEvalDatasetService;

    @BeforeEach
    void setUp() {
        service = new KnowledgeBaseService();
        mapper = mock(KnowledgeBaseMapper.class);
        sourceDocumentMapper = mock(SourceDocumentMapper.class);
        ragEvalDatasetService = mock(RagEvalDatasetServiceImpl.class);
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "sourceDocumentMapper", sourceDocumentMapper);
        ReflectionTestUtils.setField(service, "ragEvalDatasetService", ragEvalDatasetService);
    }

    @Test
    void createTrimsAndEnablesKnowledgeBase() {
        when(mapper.insert(any(KnowledgeBase.class))).thenAnswer(invocation -> {
            invocation.<KnowledgeBase>getArgument(0).setId(7L);
            return 1;
        });
        KnowledgeBaseDTO dto = dto("  Employee Rules  ", "  HR policies  ");

        var result = service.create(dto);

        assertEquals(7L, result.getId());
        assertEquals("Employee Rules", result.getName());
        assertEquals("HR policies", result.getDescription());
        assertEquals(1, result.getStatus());
    }

    @Test
    void createRejectsBlankDescription() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.create(dto("KB", " ")));

        assertTrue(error.getMessage().contains("描述"));
        verifyNoInteractions(mapper);
    }

    @Test
    void deleteRejectsNonEmptyKnowledgeBase() {
        KnowledgeBase knowledgeBase = new KnowledgeBase();
        knowledgeBase.setId(7L);
        when(mapper.selectById(7L)).thenReturn(knowledgeBase);
        when(sourceDocumentMapper.selectCount(any())).thenReturn(1L);

        assertThrows(BusinessException.class, () -> service.deleteEmpty(7L));
        verify(mapper, never()).deleteById(any(java.io.Serializable.class));
    }

    @Test
    void statusOnlyAcceptsZeroOrOne() {
        assertThrows(BusinessException.class, () -> service.updateStatus(7L, 2));
        verifyNoInteractions(mapper);
    }

    @Test
    void statusChangeMarksRelatedEvaluationCasesForReview() {
        KnowledgeBase knowledgeBase = new KnowledgeBase();
        knowledgeBase.setId(7L);
        knowledgeBase.setName("KB");
        knowledgeBase.setDescription("Description");
        knowledgeBase.setStatus(1);
        when(mapper.selectById(7L)).thenReturn(knowledgeBase);
        when(sourceDocumentMapper.selectCount(any())).thenReturn(0L);

        service.updateStatus(7L, 0);

        verify(ragEvalDatasetService).markCasesReviewNeededByKnowledgeBase(7L);
    }

    @Test
    void routingMetadataChangeMarksRelatedEvaluationCasesForReview() {
        KnowledgeBase knowledgeBase = new KnowledgeBase();
        knowledgeBase.setId(7L);
        knowledgeBase.setName("Old");
        knowledgeBase.setDescription("Old description");
        knowledgeBase.setStatus(1);
        when(mapper.selectById(7L)).thenReturn(knowledgeBase);
        when(sourceDocumentMapper.selectCount(any())).thenReturn(0L);

        service.update(7L, dto("New", "New description"));

        verify(ragEvalDatasetService).markCasesReviewNeededByKnowledgeBase(7L);
    }

    private KnowledgeBaseDTO dto(String name, String description) {
        KnowledgeBaseDTO dto = new KnowledgeBaseDTO();
        dto.setName(name);
        dto.setDescription(description);
        return dto;
    }
}
