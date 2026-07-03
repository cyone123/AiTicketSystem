package com.smartticket.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartticket.entity.RagEvalRun;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RagEvalRunMapper extends BaseMapper<RagEvalRun> {

    int claimPendingRun(@Param("runId") Long runId,
                        @Param("workerId") String workerId,
                        @Param("workerVersion") String workerVersion);
}
