package com.smartticket.service.impl;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.smartticket.entity.SourceDocument;
import com.smartticket.exception.BusinessException;
import com.smartticket.service.DocumentIngestBatchMetricsService;
import com.smartticket.service.DocumentIngestJobService;
import com.smartticket.vo.DocumentBatchIngestResultVO;
import com.smartticket.vo.DocumentIngestJobVO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SourceDocumentServiceImplTest {

    @Test
    void ingestBatchDeduplicatesIdsAndReportsPerDocumentFailures() {
        SourceDocumentServiceImpl service = new SourceDocumentServiceImpl();
        DocumentIngestJobService jobService = mock(DocumentIngestJobService.class);
        DocumentIngestBatchMetricsService batchMetricsService = mock(DocumentIngestBatchMetricsService.class);
        ReflectionTestUtils.setField(service, "documentIngestJobService", jobService);
        ReflectionTestUtils.setField(service, "documentIngestBatchMetricsService", batchMetricsService);

        DocumentIngestJobVO submittedJob = DocumentIngestJobVO.builder()
                .id(11L)
                .documentId(1L)
                .status("PENDING")
                .build();
        when(jobService.submit(1L)).thenReturn(submittedJob);
        when(jobService.submit(2L)).thenThrow(new BusinessException("文档正在处理中"));
        when(batchMetricsService.register(anyInt(), anyList(), any(LocalDateTime.class))).thenReturn("batch-1");

        DocumentBatchIngestResultVO result = service.ingestBatch(List.of(1L, 1L, 2L));

        assertEquals("batch-1", result.getBatchId());
        verify(batchMetricsService).register(eq(2), eq(List.of(11L)), any(LocalDateTime.class));
        assertEquals(2, result.getRequestedCount());
        assertEquals(1, result.getSubmittedCount());
        assertEquals(1, result.getFailedCount());
        assertEquals(2, result.getResults().size());
        assertEquals(submittedJob, result.getResults().get(0).getJob());
        assertEquals("文档正在处理中", result.getResults().get(1).getMessage());
        verify(jobService).submit(1L);
        verify(jobService).submit(2L);
    }

    @Test
    void ingestBatchAcceptsLegacyNegativeDocumentId() {
        SourceDocumentServiceImpl service = new SourceDocumentServiceImpl();
        DocumentIngestJobService jobService = mock(DocumentIngestJobService.class);
        DocumentIngestBatchMetricsService batchMetricsService = mock(DocumentIngestBatchMetricsService.class);
        ReflectionTestUtils.setField(service, "documentIngestJobService", jobService);
        ReflectionTestUtils.setField(service, "documentIngestBatchMetricsService", batchMetricsService);
        DocumentIngestJobVO job = DocumentIngestJobVO.builder()
                .id(12L)
                .documentId(-499113983L)
                .status("PENDING")
                .build();
        when(jobService.submit(-499113983L)).thenReturn(job);

        DocumentBatchIngestResultVO result = service.ingestBatch(List.of(-499113983L));

        assertEquals(1, result.getSubmittedCount());
        assertEquals(job, result.getResults().get(0).getJob());
    }

    @Test
    void sourceDocumentUsesDatabaseAutoIncrementIds() throws NoSuchFieldException {
        TableId tableId = SourceDocument.class.getDeclaredField("id").getAnnotation(TableId.class);

        assertEquals(IdType.AUTO, tableId.type());
    }

    @Test
    void ingestBatchRejectsEmptySelection() {
        SourceDocumentServiceImpl service = new SourceDocumentServiceImpl();

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.ingestBatch(List.of())
        );

        assertEquals("请至少选择一个文档", exception.getMessage());
    }
}
