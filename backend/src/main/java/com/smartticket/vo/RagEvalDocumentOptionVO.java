package com.smartticket.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class RagEvalDocumentOptionVO {

    private Long id;

    private String title;

    private Long knowledgeBaseId;

    private String knowledgeBaseName;

    private Integer status;

    /**
     * 是否有已就绪的入库版本（可列出Chunk）
     */
    private Boolean ready;
}
