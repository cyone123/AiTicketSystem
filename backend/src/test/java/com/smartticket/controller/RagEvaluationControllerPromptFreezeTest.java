package com.smartticket.controller;

import com.smartticket.ai.service.impl.MainAiServiceImpl;
import com.smartticket.dto.RagEvalEvaluateDTO;
import com.smartticket.service.impl.RagEvalAccessService;
import com.smartticket.service.impl.RagEvalRunServiceImpl;
import com.smartticket.service.impl.SystemPromptServiceImpl;
import com.smartticket.vo.RagEvalStructuredResponseVO;
import dev.langchain4j.rag.RetrievalAugmentor;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RagEvaluationControllerPromptFreezeTest {

    @Test
    void workerEvaluationUsesPersistedRunPromptWithoutReadingActivePrompt() {
        RagEvaluationController controller = new RagEvaluationController();
        RagEvalAccessService accessService = mock(RagEvalAccessService.class);
        RagEvalRunServiceImpl runService = mock(RagEvalRunServiceImpl.class);
        MainAiServiceImpl mainAiService = mock(MainAiServiceImpl.class);
        SystemPromptServiceImpl promptService = mock(SystemPromptServiceImpl.class);
        RetrievalAugmentor retrievalAugmentor = mock(RetrievalAugmentor.class);
        ReflectionTestUtils.setField(controller, "accessService", accessService);
        ReflectionTestUtils.setField(controller, "runService", runService);
        ReflectionTestUtils.setField(controller, "mainAiService", mainAiService);
        ReflectionTestUtils.setField(controller, "systemPromptService", promptService);
        ReflectionTestUtils.setField(controller, "retrievalAugmentor", retrievalAugmentor);

        RagEvalEvaluateDTO dto = new RagEvalEvaluateDTO();
        dto.setRunId(17L);
        dto.setQuestion("question");
        dto.setModelId("model");
        dto.setSystemPrompt("claimed frozen prompt");
        RagEvalStructuredResponseVO expected = RagEvalStructuredResponseVO.builder().answer("answer").build();
        when(runService.executionPromptSnapshot(17L, "claimed frozen prompt"))
                .thenReturn("persisted frozen prompt");
        when(mainAiService.evaluateStructured(
                "question", "persisted frozen prompt", "model", retrievalAugmentor))
                .thenReturn(expected);

        RagEvalStructuredResponseVO actual = controller.workerEvaluate("token", dto).getData();

        assertSame(expected, actual);
        verify(accessService).requireWorkerToken("token");
        verify(mainAiService).evaluateStructured(
                "question", "persisted frozen prompt", "model", retrievalAugmentor);
        verifyNoInteractions(promptService);
    }
}
