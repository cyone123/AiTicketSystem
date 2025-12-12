package com.smartticket.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartticket.entity.SystemPrompt;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface SystemPromptMapper extends BaseMapper<SystemPrompt> {

    void updatePrompt(SystemPrompt systemPrompt);

}
