package com.smartticket.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartticket.entity.Ticket;
import com.smartticket.entity.TicketReply;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.springframework.stereotype.Service;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
@Mapper
public interface TicketReplyMapper extends BaseMapper<TicketReply> {

    @Select("select * from ticket_reply where ticket_id = #{ticketId}")
    TicketReply getByTicketId(Long ticketId);

}
