package com.smartticket.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class RagEvalChunkOptionVO {

    /**
     * 与Trace/评估一致的chunk标识：sourceDocId:chunkIndex
     */
    private String chunkId;

    private Integer chunkIndex;

    private String textPreview;
}
