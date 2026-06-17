package com.smartticket.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import lombok.AllArgsConstructor;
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
@Data
@AllArgsConstructor
public class Ticket implements Serializable {

    public Ticket(){
    }

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String title;

    private String content;

    private Long userId;

    /**
     * 1：待受理，2：已分派，3：处理中，4：已关闭，5：已取消
     */
    private Integer status;

    private Long assigneeId;

    private LocalDateTime createTime;

    private LocalDateTime assignedAt;

    private LocalDateTime updateTime;

    private LocalDateTime closedAt;

    private LocalDateTime cancelledAt;

    private Integer version;
}
