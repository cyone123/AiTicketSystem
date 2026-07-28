package com.smartticket.ai.router;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class KnowledgeBaseRouteDecision {

    private String routeDecision;

    private List<Long> knowledgeBaseIds = new ArrayList<>();

    private String reason;
}
