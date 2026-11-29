package com.smartticket.ai.parsing;

import java.util.List;

/** Parser-neutral semantic block. Page numbers are one-based; null means unknown. */
public record ParsedBlock(String id, String type, String text, Integer level, Integer page,
                          List<List<String>> tableRows, List<String> assets) {
    public ParsedBlock {
        tableRows = tableRows == null ? List.of() : tableRows.stream().map(List::copyOf).toList();
        assets = assets == null ? List.of() : List.copyOf(assets);
        text = text == null ? "" : text;
    }
}
