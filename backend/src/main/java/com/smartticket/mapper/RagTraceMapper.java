package com.smartticket.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartticket.entity.RagTrace;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

@Mapper
public interface RagTraceMapper extends BaseMapper<RagTrace> {

    int deleteExpiredOnlineTraces(@Param("expireBefore") LocalDateTime expireBefore);
}
