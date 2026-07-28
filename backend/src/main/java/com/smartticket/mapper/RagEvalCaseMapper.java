package com.smartticket.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartticket.entity.RagEvalCase;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RagEvalCaseMapper extends BaseMapper<RagEvalCase> {

    int markReviewNeededBySourceDocument(@Param("sourceDocId") String sourceDocId);

    int markReviewNeededByKnowledgeBase(@Param("knowledgeBaseIdJson") String knowledgeBaseIdJson);
}
