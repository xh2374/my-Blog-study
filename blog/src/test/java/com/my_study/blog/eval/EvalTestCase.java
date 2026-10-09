package com.my_study.blog.eval;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * 评测用例映射数据实体 (Java 21 Record)
 */
public record EvalTestCase(
        @JsonProperty("id") String id,
        @JsonProperty("category") Category category,
        @JsonProperty("query") String query,
        @JsonProperty("ground_truth_anchors") List<String> groundTruthAnchors,
        @JsonProperty("expected_answer") String expectedAnswer
) {
    public enum Category {
        DEFINITION,      // 定义/事实类
        MULTI_HOP,       // 多跳跨段落对比类
        BOUNDARY_TRAP    // 边界陷阱/否定类
    }
}