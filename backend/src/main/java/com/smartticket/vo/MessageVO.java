package com.smartticket.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

@Data
public class MessageVO implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;

    private String role;
    private String content;
    private LocalDateTime time;
    private String feedback;
    private Integer aiMessageIndex;

}
