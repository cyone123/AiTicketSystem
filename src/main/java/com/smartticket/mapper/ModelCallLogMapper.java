package com.smartticket.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartticket.entity.ModelCallLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
@Mapper
public interface ModelCallLogMapper extends BaseMapper<ModelCallLog> {

    @Select("select sum(total_token_usage) from model_call_log where date_format(last_conversation_time, '%Y-%m-%d') = #{date}")
    Long sumTokenUsageByData(LocalDate date);
}
