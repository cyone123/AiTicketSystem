package com.smartticket.ai.parsing;

import java.util.List;

public record ParsedDocument(String parserVersion, List<ParsedBlock> blocks) {
    public ParsedDocument {
        blocks = List.copyOf(blocks);
    }
}
