package com.smartticket.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.smartticket.ai.config.RetrievalConfigSnapshotProvider;
import com.smartticket.dto.RagEvalRunCreateDTO;
import com.smartticket.entity.RagEvalCase;
import com.smartticket.entity.RagEvalDataset;
import com.smartticket.entity.RagEvalRun;
import com.smartticket.mapper.RagEvalCaseMapper;
import com.smartticket.mapper.RagEvalCaseResultMapper;
import com.smartticket.mapper.RagEvalDatasetMapper;
import com.smartticket.mapper.RagEvalRunMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RagEvalRunServiceImplTest {

    @Test
    void createRunPersistsServerEffectiveRetrievalSnapshot() {
        RagEvalRunServiceImpl service = org.mockito.Mockito.spy(new RagEvalRunServiceImpl());
        RagEvalDatasetMapper datasetMapper = mock(RagEvalDatasetMapper.class);
        RetrievalConfigSnapshotProvider snapshotProvider =
                mock(RetrievalConfigSnapshotProvider.class);
        ReflectionTestUtils.setField(service, "datasetMapper", datasetMapper);
        ReflectionTestUtils.setField(service, "runMapper", mock(RagEvalRunMapper.class));
        ReflectionTestUtils.setField(service, "caseMapper", mock(RagEvalCaseMapper.class));
        ReflectionTestUtils.setField(service, "resultMapper", mock(RagEvalCaseResultMapper.class));
        ReflectionTestUtils.setField(service, "validationService",
                mock(RagEvalValidationService.class));
        ReflectionTestUtils.setField(service, "retrievalConfigSnapshotProvider", snapshotProvider);
        doReturn(true).when(service).save(any(RagEvalRun.class));

        RagEvalDataset dataset = new RagEvalDataset();
        dataset.setId(9L);
        dataset.setName("golden");
        dataset.setVersion(3);
        when(datasetMapper.selectById(9L)).thenReturn(dataset);
        when(snapshotProvider.currentSnapshot())
                .thenReturn("{\"strategy\":\"VECTOR_ONLY\"}");
        RagEvalRunCreateDTO dto = new RagEvalRunCreateDTO();
        dto.setDatasetId(9L);
        dto.setModelId("default");
        dto.setRetrievalConfigSnapshot("{\"strategy\":\"CLIENT_CLAIM\"}");

        service.createRun(dto);

        ArgumentCaptor<RagEvalRun> captor = ArgumentCaptor.forClass(RagEvalRun.class);
        verify(service).save(captor.capture());
        assertEquals("{\"strategy\":\"VECTOR_ONLY\"}",
                captor.getValue().getRetrievalConfigSnapshot());
        assertEquals(3, captor.getValue().getDatasetVersion());
    }

    @Test
    void enabledCasesOnlyLoadsReadyReviewedCases() {
        RagEvalRunServiceImpl service = new RagEvalRunServiceImpl();
        RagEvalRunMapper runMapper = mock(RagEvalRunMapper.class);
        RagEvalCaseMapper caseMapper = mock(RagEvalCaseMapper.class);
        ReflectionTestUtils.setField(service, "baseMapper", runMapper);
        ReflectionTestUtils.setField(service, "runMapper", runMapper);
        ReflectionTestUtils.setField(service, "caseMapper", caseMapper);
        RagEvalRun run = new RagEvalRun();
        run.setId(5L);
        run.setDatasetId(9L);
        when(runMapper.selectById(5L)).thenReturn(run);
        when(caseMapper.selectList(any())).thenReturn(java.util.List.of());

        service.enabledCases(5L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<QueryWrapper<RagEvalCase>> captor =
                ArgumentCaptor.forClass(QueryWrapper.class);
        verify(caseMapper).selectList(captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertTrue(sql.contains("enabled"));
        assertTrue(sql.contains("review_status"));
    }
}
