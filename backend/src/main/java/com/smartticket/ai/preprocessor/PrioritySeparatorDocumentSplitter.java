package com.smartticket.ai.preprocessor;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;

import java.util.ArrayList;
import java.util.List;

/**
 * Recursive splitter that respects a caller-provided separator priority.
 */
public class PrioritySeparatorDocumentSplitter implements DocumentSplitter {

    private final int chunkSize;
    private final int overlapSize;
    private final String[] separators;

    public PrioritySeparatorDocumentSplitter(int chunkSize, int overlapSize, String[] separators) {
        if (chunkSize <= 0) {
            throw new IllegalArgumentException("chunkSize must be greater than 0");
        }
        if (overlapSize < 0 || overlapSize >= chunkSize) {
            throw new IllegalArgumentException("overlapSize must be greater than or equal to 0 and less than chunkSize");
        }
        this.chunkSize = chunkSize;
        this.overlapSize = overlapSize;
        this.separators = separators == null ? new String[0] : separators.clone();
    }

    @Override
    public List<TextSegment> split(Document document) {
        List<TextSegment> segments = new ArrayList<>();
        if (document == null || document.text() == null || document.text().isBlank()) {
            return segments;
        }

        List<String> chunks = new ArrayList<>();
        splitText(document.text(), 0, chunks);

        Metadata metadata = document.metadata();
        for (String chunk : chunks) {
            String text = chunk.trim();
            if (!text.isEmpty()) {
                segments.add(TextSegment.from(text, metadata));
            }
        }
        return segments;
    }

    private void splitText(String text, int separatorIndex, List<String> chunks) {
        String normalizedText = text.trim();
        if (normalizedText.isEmpty()) {
            return;
        }
        if (normalizedText.length() <= chunkSize) {
            chunks.add(normalizedText);
            return;
        }

        String separator = nextUsableSeparator(normalizedText, separatorIndex);
        if (separator == null) {
            splitByWindow(normalizedText, chunks);
            return;
        }

        List<String> pieces = splitKeepingSeparator(normalizedText, separator);
        List<String> merged = mergePieces(pieces, separator);

        int nextSeparatorIndex = indexAfter(separator, separatorIndex);
        for (String chunk : merged) {
            if (chunk.length() <= chunkSize) {
                chunks.add(chunk);
            } else {
                splitText(chunk, nextSeparatorIndex, chunks);
            }
        }
    }

    private String nextUsableSeparator(String text, int startIndex) {
        for (int i = startIndex; i < separators.length; i++) {
            String separator = separators[i];
            if (separator != null && !separator.isEmpty() && text.contains(separator)) {
                return separator;
            }
        }
        return null;
    }

    private int indexAfter(String separator, int startIndex) {
        for (int i = startIndex; i < separators.length; i++) {
            if (separator.equals(separators[i])) {
                return i + 1;
            }
        }
        return separators.length;
    }

    private List<String> splitKeepingSeparator(String text, String separator) {
        List<String> pieces = new ArrayList<>();
        int start = 0;
        int separatorLength = separator.length();
        int index = text.indexOf(separator);

        while (index >= 0) {
            int end = index + separatorLength;
            addIfNotBlank(pieces, text.substring(start, end));
            start = end;
            index = text.indexOf(separator, start);
        }

        addIfNotBlank(pieces, text.substring(start));
        return pieces;
    }

    private List<String> mergePieces(List<String> pieces, String separator) {
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        for (String piece : pieces) {
            if (current.isEmpty()) {
                current.append(piece);
                continue;
            }

            if (current.length() + piece.length() <= chunkSize) {
                current.append(piece);
            } else {
                chunks.add(current.toString());
                current = new StringBuilder(overlapFrom(chunks.get(chunks.size() - 1), separator));
                current.append(piece);
            }
        }

        if (!current.isEmpty()) {
            chunks.add(current.toString());
        }
        return chunks;
    }

    private String overlapFrom(String previousChunk, String separator) {
        if (overlapSize == 0 || previousChunk.length() <= overlapSize) {
            return "";
        }

        int start = Math.max(0, previousChunk.length() - overlapSize);
        int boundary = previousChunk.indexOf(separator, start);
        if (boundary >= 0) {
            return previousChunk.substring(boundary + separator.length());
        }
        return previousChunk.substring(start);
    }

    private void splitByWindow(String text, List<String> chunks) {
        int start = 0;
        int step = chunkSize - overlapSize;

        while (start < text.length()) {
            int end = Math.min(text.length(), start + chunkSize);
            chunks.add(text.substring(start, end));
            if (end == text.length()) {
                break;
            }
            start += step;
        }
    }

    private void addIfNotBlank(List<String> pieces, String value) {
        if (value != null && !value.isBlank()) {
            pieces.add(value);
        }
    }
}
