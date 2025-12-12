package com.smartticket.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("system_prompt")
public class SystemPrompt {
    private Integer id;
    private String title;
    private String content;
    private Integer status;
}
