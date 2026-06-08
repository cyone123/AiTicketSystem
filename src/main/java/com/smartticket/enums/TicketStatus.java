package com.smartticket.enums;

import com.smartticket.exception.BusinessException;

import java.util.Arrays;

public enum TicketStatus {
    NEW(1, "待受理", false),
    ASSIGNED(2, "已分派", false),
    IN_PROGRESS(3, "处理中", false),
    CLOSED(4, "已关闭", true),
    CANCELLED(5, "已取消", true);

    private final Integer code;
    private final String label;
    private final boolean terminal;

    TicketStatus(Integer code, String label, boolean terminal) {
        this.code = code;
        this.label = label;
        this.terminal = terminal;
    }

    public Integer getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    public boolean isTerminal() {
        return terminal;
    }

    public static TicketStatus fromCode(Integer code) {
        return Arrays.stream(values())
                .filter(status -> status.code.equals(code))
                .findFirst()
                .orElseThrow(() -> new BusinessException("未知工单状态: " + code));
    }
}
