package com.smartticket.dto;

import lombok.Data;

import java.util.List;

@Data
public class DocumentBatchIngestDTO {

    private List<Long> documentIds;
}
