package com.smartticket.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DocumentBatchIngestResultVO {

    private String batchId;
    private Integer requestedCount;
    private Integer submittedCount;
    private Integer failedCount;
    private List<DocumentBatchIngestItemVO> results;
}
