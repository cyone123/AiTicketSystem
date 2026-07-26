package com.smartticket.vo;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DocumentBatchIngestItemVO {

    @JsonSerialize(using = ToStringSerializer.class)
    private Long documentId;
    private Boolean success;
    private String message;
    private DocumentIngestJobVO job;
}
