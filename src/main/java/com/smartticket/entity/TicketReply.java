package com.smartticket.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * <p>
 * 
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
@TableName("ticket_reply")
@Data
public class TicketReply implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    private Long ticketId;

    private Integer userId;

    private String replyText;

    private LocalDateTime createTime;

}
