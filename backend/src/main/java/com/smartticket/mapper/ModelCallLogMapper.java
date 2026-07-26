package com.smartticket.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartticket.entity.ModelCallLog;
import com.smartticket.vo.ModelLatencyDailyStatVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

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

    /**
     * 按日聚合主对话响应延迟：均值 + P95（一次查询覆盖整个区间，避免按天 N 次往返）。
     * <p>
     * MySQL 8 没有百分位聚合函数，这里用 percent_rank() 开窗后取「排位 ≤ 0.95 的最大值」近似 P95。
     * 迁移前的历史行两个指标均为 NULL，直接排除，因此 sampleCount 是真实参与统计的轮数。
     */
    @Select("""
            select stat_date                                                as statDate,
                   round(avg(ttft_ms))                                      as avgTtftMs,
                   max(case when ttft_rank <= 0.95 then ttft_ms end)        as p95TtftMs,
                   round(avg(total_duration_ms))                            as avgTotalMs,
                   max(case when total_rank <= 0.95 then total_duration_ms end) as p95TotalMs,
                   count(*)                                                 as sampleCount
            from (select date(last_conversation_time) as stat_date,
                         ttft_ms,
                         total_duration_ms,
                         percent_rank() over (partition by date(last_conversation_time) order by ttft_ms) as ttft_rank,
                         percent_rank() over (partition by date(last_conversation_time) order by total_duration_ms) as total_rank
                  from model_call_log
                  where last_conversation_time >= #{startDate}
                    and ttft_ms is not null
                    and total_duration_ms is not null) t
            group by stat_date
            order by stat_date
            """)
    List<ModelLatencyDailyStatVO> selectDailyLatencyStats(@Param("startDate") LocalDate startDate);
}
