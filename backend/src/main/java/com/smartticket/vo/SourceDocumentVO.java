package com.smartticket.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@Builder
@AllArgsConstructor
public class SourceDocumentVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    private String title;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long knowledgeBaseId;

    private String knowledgeBaseName;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;

    private Integer status;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long currentIngestJobId;

    private String ingestJobStatus;

    private String readyIngestVersion;

    private String ingestPhase;

    private Integer ingestProgressCurrent;

    private Integer ingestProgressTotal;

    private String ingestErrorMessage;

}
