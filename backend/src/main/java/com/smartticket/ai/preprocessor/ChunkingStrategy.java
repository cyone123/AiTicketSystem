package com.smartticket.ai.preprocessor;

/**
 * 文档切片策略配置
 * 根据文档类型和内容特点选择合适的切片参数
 */
public class ChunkingStrategy {

    private final int chunkSize;
    private final int overlapSize;
    private final String[] separators;

    public ChunkingStrategy(int chunkSize, int overlapSize, String[] separators) {
        this.chunkSize = chunkSize;
        this.overlapSize = overlapSize;
        this.separators = separators;
    }

    public int getChunkSize() {
        return chunkSize;
    }

    public int getOverlapSize() {
        return overlapSize;
    }

    public String[] getSeparators() {
        return separators;
    }

    // 中文文档分隔符优先级：段落 > 句子 > 分句标点 > 空格
    private static final String[] CHINESE_SEPARATORS = {
        "\n\n",   // 段落
        "\n",     // 换行
        "。",     // 句号
        "！",     // 感叹号
        "？",     // 问号
        "；",     // 分号
        "，",     // 逗号
        ".",      // 英文句号
        " "       // 空格（最后兜底）
    };

    // 英文文档分隔符
    private static final String[] ENGLISH_SEPARATORS = {
        "\n\n",
        "\n",
        ". ",
        "! ",
        "? ",
        "; ",
        ", ",
        " "
    };

    /**
     * PDF文档策略：大chunk，保留更多上下文
     */
    public static ChunkingStrategy forPDF() {
        return new ChunkingStrategy(800, 100, CHINESE_SEPARATORS);
    }

    /**
     * Word/DOCX文档策略：中等chunk
     */
    public static ChunkingStrategy forWord() {
        return new ChunkingStrategy(600, 80, CHINESE_SEPARATORS);
    }

    /**
     * 文本文档策略：标准chunk
     */
    public static ChunkingStrategy forText() {
        return new ChunkingStrategy(100, 20, CHINESE_SEPARATORS);
    }

    /**
     * Markdown文档策略：按段落切分
     */
    public static ChunkingStrategy forMarkdown() {
        return new ChunkingStrategy(600, 60, new String[]{"\n## ", "\n### ", "\n\n", "\n"});
    }

    /**
     * 默认策略
     */
    public static ChunkingStrategy defaultStrategy() {
        return forText();
    }
}
