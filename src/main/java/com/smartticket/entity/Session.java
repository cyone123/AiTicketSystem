package com.smartticket.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

@Data
public class Session {

    private String id;

    private Long userId;

    private String title;

    private LocalDateTime updateTime;

    private LocalDateTime createTime;

    private String userFeedback;
}
