package com.smartticket.aspect.pointcut;

import dev.langchain4j.model.output.TokenUsage;
import org.springframework.stereotype.Component;

@Component
public class AiMessagePointcut {

    public void aiStreamDone(String memoryId, String aiMessage, Long tokenUsage){

    }
}
