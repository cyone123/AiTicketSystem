package com.smartticket.aspect.pointcut;

import com.smartticket.ai.metrics.ChatMetricsSnapshot;
import dev.langchain4j.model.output.TokenUsage;
import org.springframework.stereotype.Component;

@Component
public class AiMessagePointcut {

    /**
     * 流式对话正常结束的切点。
     *
     * @param metrics 本轮响应指标快照（TTFT、总耗时等），不可为 null
     */
    public void aiStreamDone(String memoryId, String aiMessage, Long tokenUsage,
                             ChatMetricsSnapshot metrics){

    }
}
