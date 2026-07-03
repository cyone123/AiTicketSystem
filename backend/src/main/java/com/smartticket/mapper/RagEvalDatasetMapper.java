package com.smartticket.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartticket.entity.RagEvalDataset;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RagEvalDatasetMapper extends BaseMapper<RagEvalDataset> {

    Long countCases(@Param("datasetId") Long datasetId, @Param("enabled") Boolean enabled);
}
