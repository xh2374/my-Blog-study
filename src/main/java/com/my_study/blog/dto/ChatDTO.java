package com.my_study.blog.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.util.List;

/**
 * 知识库问答交互 DTO
 */
public class ChatDTO {

    // 前端提问请求体
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Request {
        private String question;
    }

    // 后端响应体（包含大模型正文 + 真实可信的引用文章列表）
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Response {
        private String answer;                  // 大模型回答正文
        private List<SourceCitation> sources;  // 🔴 真实的参考来源列表（防幻觉溯源）
    }

    // 🔴【RAG 核心数据结构】：用于前端渲染跳转的引用溯源项
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SourceCitation {
        private Integer index;     // 引用角标 [1], [2]
        private String title;      // 文章真实标题
        private Integer articleId; // 文章真实 ID（用于前端点击跳转）
    }
}