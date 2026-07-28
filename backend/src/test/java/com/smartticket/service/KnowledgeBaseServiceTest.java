package com.smartticket.service;

import com.smartticket.dto.KnowledgeBaseDTO;
import com.smartticket.entity.KnowledgeBase;
import com.smartticket.exception.BusinessException;
import com.smartticket.mapper.KnowledgeBaseMapper;
import com.smartticket.mapper.SourceDocumentMapper;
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

    @BeforeEach
    void setUp() {
        service = new KnowledgeBaseService();
        mapper = mock(KnowledgeBaseMapper.class);
        sourceDocumentMapper = mock(SourceDocumentMapper.class);
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "sourceDocumentMapper", sourceDocumentMapper);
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

    private KnowledgeBaseDTO dto(String name, String description) {
        KnowledgeBaseDTO dto = new KnowledgeBaseDTO();
        dto.setName(name);
        dto.setDescription(description);
        return dto;
    }
}
