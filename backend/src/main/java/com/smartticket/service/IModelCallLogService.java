package com.smartticket.service;

import com.smartticket.entity.ModelCallLog;
import com.baomidou.mybatisplus.extension.service.IService;
import com.smartticket.result.Result;
import com.smartticket.vo.StatisticsVO;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
public interface IModelCallLogService extends IService<ModelCallLog> {

    StatisticsVO getStatistics();
}
