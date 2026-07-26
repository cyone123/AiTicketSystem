package com.smartticket.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Builder;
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
@Builder
public class ModelCallLog implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    private Long userId;

    private Long sessionId;

    private Long totalTokenUsage;

    /** 首token延迟(ms)：请求进入本轮对话 -> 首个token产出 */
    private Long ttftMs;

    /** 本轮对话总耗时(ms)：请求进入本轮对话 -> 流式输出结束 */
    private Long totalDurationMs;

    private LocalDateTime lastConversationTime;

}
