package com.smartticket.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class RagEvalContextVO {

    private Integer rank;
    private String chunkId;
    private String text;
    private String sourceDocId;
    private String chunkIndex;
    private String retriever;
}
