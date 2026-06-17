package com.smartticket.ai.utils;

/**
 * 标记异常：流式响应已经向客户端输出过 token 之后才发生的错误。
 * 此类错误不可安全重试或降级（会导致已输出内容重复），用于让 Retry / 降级逻辑跳过。
 */
public class StreamAlreadyStartedException extends RuntimeException {

    public StreamAlreadyStartedException(Throwable cause) {
        super("流式响应已开始输出，发生错误后不可安全重试或降级", cause);
    }
}
