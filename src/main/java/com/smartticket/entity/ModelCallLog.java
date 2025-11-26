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
@TableName("model_call_log")
@Data
public class ModelCallLog implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    private Long userId;

    private Long conversationId;

    private Integer totalTokenUsage;

    private LocalDateTime createTime;

    private LocalDateTime lastConversationTime;

}
