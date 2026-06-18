package com.smartticket.ai.preprocessor;

import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.regex.Pattern;

/**
 * 文本清洗工具类
 * 用于RAG文档预处理，去除噪音、规范化格式
 */
@Component
public class TextCleaner {

    // 预编译正则表达式以提升性能
    private static final Pattern PAGE_NUMBER_PATTERN = Pattern.compile("页码：\\d+|第\\s*\\d+\\s*页");
    private static final Pattern URL_PATTERN = Pattern.compile("https?://\\S+");
    private static final Pattern EXCESS_HORIZONTAL_WHITESPACE_PATTERN = Pattern.compile("[ \\t\\x0B\\f\\r]{3,}");
    private static final Pattern CONTROL_CHAR_PATTERN = Pattern.compile("[\\x00-\\x1F\\x7F]");
    private static final Pattern QUOTES_PATTERN = Pattern.compile("['`]");
    private static final Pattern CN_QUOTES_PATTERN = Pattern.compile("[\"“”《》]");
    private static final Pattern HORIZONTAL_WHITESPACE_PATTERN = Pattern.compile("[ \\t\\x0B\\f\\r]+");
    private static final Pattern EXCESS_BLANK_LINES_PATTERN = Pattern.compile("\\n{3,}");

    /**
     * 完整清洗流程
     * @param text 原始文本
     * @return 清洗后的文本
     */
    public String clean(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }

        text = removeNoise(text);
        text = normalize(text);

        return text;
    }

    /**
     * 去除无意义内容
     * @param text 原始文本
     * @return 去噪后的文本
     */
    public String removeNoise(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }

        // 1. 去除页眉页脚（页码）
        text = PAGE_NUMBER_PATTERN.matcher(text).replaceAll("");

        // 2. 去除或替换URL（保留[链接]占位符）
        text = URL_PATTERN.matcher(text).replaceAll("[链接]");

        // 3. 去除多余横向空白，保留换行供后续按段落切片
        text = EXCESS_HORIZONTAL_WHITESPACE_PATTERN.matcher(text).replaceAll(" ");

        // 4. 去除控制字符，但保留换行和制表符
        text = CONTROL_CHAR_PATTERN.matcher(text).replaceAll(matchResult -> {
            String value = matchResult.group();
            return "\n".equals(value) || "\t".equals(value) ? value : "";
        });

        return text;
    }

    /**
     * 格式规范化
     * @param text 文本
     * @return 规范化后的文本
     */
    public String normalize(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }

        // 1. 统一引号（英文）
        text = QUOTES_PATTERN.matcher(text).replaceAll("'");

        // 2. 统一引号（中文）
        text = CN_QUOTES_PATTERN.matcher(text).replaceAll("\"");

        // 3. 空白规范化，保留段落边界
        text = HORIZONTAL_WHITESPACE_PATTERN.matcher(text).replaceAll(" ");
        text = EXCESS_BLANK_LINES_PATTERN.matcher(text).replaceAll("\n\n");

        // 4. 去除首尾空白
        text = text.trim();

        return text;
    }

    /**
     * 计算文本MD5哈希（用于去重）
     * @param text 文本
     * @return MD5十六进制字符串
     */
    public String calculateHash(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] hash = md.digest(text.getBytes());
            StringBuilder hexString = new StringBuilder();
            for (byte b : hash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) {
                    hexString.append('0');
                }
                hexString.append(hex);
            }
            return hexString.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("MD5算法不可用", e);
        }
    }

    /**
     * 检查文本质量（长度、信息密度）
     * @param text 文本
     * @param minLength 最小长度
     * @param maxLength 最大长度
     * @return 是否通过质量检查
     */
    public boolean isQualityText(String text, int minLength, int maxLength) {
        if (text == null) {
            return false;
        }

        int length = text.length();

        // 长度检查
        if (length < minLength || length > maxLength) {
            return false;
        }

        // 信息密度检查：非空白字符占比
        long nonWhitespaceCount = text.chars()
                .filter(c -> !Character.isWhitespace(c))
                .count();

        double density = (double) nonWhitespaceCount / length;

        // 至少50%非空白字符
        return density >= 0.5;
    }
}
