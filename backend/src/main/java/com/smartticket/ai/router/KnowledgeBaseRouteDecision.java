package com.smartticket.ai.router;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class KnowledgeBaseRouteDecision {

    private List<Long> knowledgeBaseIds = new ArrayList<>();

    private String reason;
}
