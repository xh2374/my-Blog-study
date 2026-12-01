package com.my_study.blog.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 🔴【视图数据对象】：兼容 Thymeleaf 原生渲染与大模型 Agent 工具调用
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ArticleVO implements Serializable {

    private Integer id;
    private String title;

    // --- 兼容旧版 Thymeleaf 模板字段 ---
    private String concept;         // 核心概念
    private String codeExample;     // 代码示例
    private String pitfalls;        // 避坑指南
    private String understanding;   // 个人理解
    private Double viewCount;       // 兼容前端 ${article.viewCount} 展示

    // --- 为后续阶段 10 Agent @Tool 调用准备的高聚合字段 ---
    private String summary;         // 摘要
    private String content;         // 全文整合内容
    private Double hotScore;        // ZSet 实时热度分

    private LocalDateTime createdAt;

    /**
     * 空对象标识（用于缓存穿透防御）
     */
    public static final ArticleVO EMPTY = new ArticleVO(-1, "NON_EXIST", "", "", "", "", 0.0, "", "", 0.0, null);

    public boolean isEmpty() {
        return this.id != null && this.id == -1;
    }
}