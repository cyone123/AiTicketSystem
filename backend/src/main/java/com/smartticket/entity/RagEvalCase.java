package com.smartticket.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("rag_eval_case")
public class RagEvalCase {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long datasetId;
    private String question;
    private String expectedAnswer;
    private String expectedRoute;
    private String expectedKnowledgeBaseIds;
    private String expectedSourceDocIds;
    private String expectedChunkIds;
    private String category;
    private String difficulty;
    private String tags;
    private Boolean enabled;
    private String reviewStatus;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
