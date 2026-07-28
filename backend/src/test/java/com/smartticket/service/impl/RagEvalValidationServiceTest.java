package com.smartticket.service.impl;

import com.smartticket.dto.RagEvalCaseDTO;
import com.smartticket.dto.RagEvalDatasetDTO;
import com.smartticket.dto.RagEvalRunCreateDTO;
import com.smartticket.exception.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RagEvalValidationServiceTest {

    private final RagEvalValidationService validationService = new RagEvalValidationService();

    @Test
    void rejectsDatasetWithoutName() {
        assertThrows(BusinessException.class, () -> validationService.validateDataset(new RagEvalDatasetDTO()));
    }

    @Test
    void validatesCaseRouteAndEvidenceJson() {
        RagEvalCaseDTO dto = new RagEvalCaseDTO();
        dto.setDatasetId(1L);
        dto.setQuestion("question");
        dto.setExpectedRoute("LOCAL_KB");
        dto.setExpectedKnowledgeBaseIds("[1,2]");
        dto.setExpectedSourceDocIds("[\"1\"]");
        dto.setExpectedChunkIds("[\"1:0\"]");
        assertDoesNotThrow(() -> validationService.validateCase(dto));
    }

    @Test
    void rejectsInvalidRoute() {
        RagEvalCaseDTO dto = new RagEvalCaseDTO();
        dto.setDatasetId(1L);
        dto.setQuestion("question");
        dto.setExpectedRoute("UNKNOWN");
        assertThrows(BusinessException.class, () -> validationService.validateCase(dto));
    }

    @Test
    void rejectsInvalidKnowledgeBaseGroundTruth() {
        RagEvalCaseDTO dto = new RagEvalCaseDTO();
        dto.setDatasetId(1L);
        dto.setQuestion("question");
        dto.setExpectedRoute("LOCAL_KB");
        dto.setExpectedKnowledgeBaseIds("[\"1\"]");
        assertThrows(BusinessException.class, () -> validationService.validateCase(dto));

        dto.setExpectedKnowledgeBaseIds("[]");
        assertThrows(BusinessException.class, () -> validationService.validateCase(dto));
    }

    @Test
    void rejectsKnowledgeBasesForNonLocalRoute() {
        RagEvalCaseDTO dto = new RagEvalCaseDTO();
        dto.setDatasetId(1L);
        dto.setQuestion("question");
        dto.setExpectedRoute("NO_ANSWER");
        dto.setExpectedKnowledgeBaseIds("[1]");
        assertThrows(BusinessException.class, () -> validationService.validateCase(dto));
    }

    @Test
    void rejectsRouteThatCurrentEvaluationPipelineCannotProduce() {
        RagEvalCaseDTO dto = new RagEvalCaseDTO();
        dto.setDatasetId(1L);
        dto.setQuestion("question");
        dto.setExpectedRoute("WEB_SEARCH");
        assertThrows(BusinessException.class, () -> validationService.validateCase(dto));
    }

    @Test
    void validatesRunSnapshots() {
        RagEvalRunCreateDTO dto = new RagEvalRunCreateDTO();
        dto.setDatasetId(1L);
        dto.setModelId("default");
        dto.setRetrievalConfigSnapshot("{}");
        dto.setEvaluatorConfigSnapshot("{}");
        assertDoesNotThrow(() -> validationService.validateRun(dto));
    }
}
