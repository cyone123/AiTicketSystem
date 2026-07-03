package com.smartticket.ai.service.impl;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class MainAiServiceImplArchitectureTest {

    @Test
    void productionChatAndStructuredEvaluationShareCoreRagOrchestration() throws Exception {
        String source = Files.readString(Path.of(
                "src/main/java/com/smartticket/ai/service/impl/MainAiServiceImpl.java"
        ));
        String chatMethod = methodBody(source, "public Flux<String> chat");
        String evaluationMethod = methodBody(source, "public RagEvalStructuredResponseVO evaluateStructured");

        assertTrue(chatMethod.contains("getRetrieverAugmentMessage"));
        assertTrue(chatMethod.contains("streamWithFallback"));
        assertTrue(evaluationMethod.contains("getRetrieverAugmentMessage"));
        assertTrue(evaluationMethod.contains("streamWithFallback"));
    }

    private String methodBody(String source, String signaturePrefix) {
        int start = source.indexOf(signaturePrefix);
        assertTrue(start >= 0, "method not found: " + signaturePrefix);
        int brace = source.indexOf('{', start);
        int depth = 0;
        for (int i = brace; i < source.length(); i++) {
            char ch = source.charAt(i);
            if (ch == '{') {
                depth++;
            } else if (ch == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(brace, i + 1);
                }
            }
        }
        throw new AssertionError("method body not closed: " + signaturePrefix);
    }
}
