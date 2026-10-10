package com.my_study.blog.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 🔴【视图数据对象】：用于热榜简报展示与详情展示解耦
 * 实现 Serializable 接口配合 RedisConfig 的 Jackson 序列化
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ArticleVO implements Serializable {

    private Integer id;
    private String title;
    private String summary;       // 文章摘要/核心概念 (对应 concept)
    private String content;       // 文章全文详情 (为 Agent Tool 调研提供支撑)
    private Double hotScore;      // Redis ZSet 实时热度分数
    private LocalDateTime createdAt;

    /**
     * 空对象标识（用于缓存穿透防御）
     */
    public static final ArticleVO EMPTY = new ArticleVO(-1, "NON_EXIST", "", "", 0.0, null);

    public boolean isEmpty() {
        return this.id != null && this.id == -1;
    }
}