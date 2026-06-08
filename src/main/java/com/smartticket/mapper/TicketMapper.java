package com.smartticket.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smartticket.dto.TicketPageQueryDTO;
import com.smartticket.entity.Ticket;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
@Mapper
public interface TicketMapper extends BaseMapper<Ticket> {

    Page<Ticket> pageQuery(IPage<Ticket> page,
                           @Param("userId") Long userId,
                           @Param("assigneeId") Long assigneeId,
                           @Param("status") Integer status,
                           @Param("searchQuery") String searchQuery);
}
