package com.smartticket.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartticket.entity.ModelConfig;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ModelConfigMapper extends BaseMapper<ModelConfig> {

    void updateByModelConfig(ModelConfig newModelConfig);
}
