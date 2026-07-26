package com.smartticket.service.impl;

import com.smartticket.mapper.ModelCallLogMapper;
import com.smartticket.vo.ModelLatencyDailyStatVO;
import com.smartticket.vo.StatisticsVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ModelCallLogLatencyChartTest {

    private ModelCallLogMapper modelCallLogMapper;
    private ModelCallLogServiceImpl modelCallLogService;

    @BeforeEach
    void setUp() {
        modelCallLogMapper = mock(ModelCallLogMapper.class);
        modelCallLogService = new ModelCallLogServiceImpl();
        ReflectionTestUtils.setField(modelCallLogService, "modelCallLogMapper", modelCallLogMapper);
    }

    @Test
    void alignsDailyStatsToRequestedDatesAndFillsGapsWithNull() {
        LocalDate day1 = LocalDate.of(2026, 7, 20);
        LocalDate day2 = LocalDate.of(2026, 7, 21);
        LocalDate day3 = LocalDate.of(2026, 7, 22);
        when(modelCallLogMapper.selectDailyLatencyStats(any()))
                // 只有首尾两天有样本，中间一天没人对话
                .thenReturn(List.of(stat(day1, 800L, 1500L, 4200L, 9000L, 12L),
                        stat(day3, 640L, 1100L, 3900L, 8100L, 30L)));

        StatisticsVO.LatencyChartData chart =
                modelCallLogService.buildLatencyChartData(List.of(day1, day2, day3));

        // 查询区间以 dateList 的第一天为起点，只查一次
        verify(modelCallLogMapper).selectDailyLatencyStats(day1);
        assertThat(chart.getDateList()).containsExactly(day1, day2, day3);
        assertThat(chart.getAvgTtftMsList()).containsExactly(800L, null, 640L);
        assertThat(chart.getP95TtftMsList()).containsExactly(1500L, null, 1100L);
        assertThat(chart.getAvgTotalMsList()).containsExactly(4200L, null, 3900L);
        assertThat(chart.getP95TotalMsList()).containsExactly(9000L, null, 8100L);
        // 无样本的日期计数补 0，而不是 null
        assertThat(chart.getSampleCountList()).containsExactly(12L, 0L, 30L);
    }

    @Test
    void returnsAllNullSeriesWhenNoRowCarriesLatencyYet() {
        LocalDate day = LocalDate.of(2026, 7, 22);
        when(modelCallLogMapper.selectDailyLatencyStats(any())).thenReturn(List.of());

        StatisticsVO.LatencyChartData chart = modelCallLogService.buildLatencyChartData(List.of(day));

        assertThat(chart.getAvgTtftMsList()).containsExactly((Long) null);
        assertThat(chart.getP95TotalMsList()).containsExactly((Long) null);
        assertThat(chart.getSampleCountList()).containsExactly(0L);
    }

    private ModelLatencyDailyStatVO stat(LocalDate date, Long avgTtft, Long p95Ttft,
                                         Long avgTotal, Long p95Total, Long sampleCount) {
        ModelLatencyDailyStatVO stat = new ModelLatencyDailyStatVO();
        stat.setStatDate(date);
        stat.setAvgTtftMs(avgTtft);
        stat.setP95TtftMs(p95Ttft);
        stat.setAvgTotalMs(avgTotal);
        stat.setP95TotalMs(p95Total);
        stat.setSampleCount(sampleCount);
        return stat;
    }
}
