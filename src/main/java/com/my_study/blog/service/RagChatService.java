package com.my_study.blog.service;

import com.my_study.blog.dto.ChatDTO;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.chat.ChatLanguageModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.content.retriever.EmbeddingStoreContentRetriever;
import dev.langchain4j.rag.query.Query;
import dev.langchain4j.store.embedding.EmbeddingStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 🔴【RAG 在线管道】：负责向量近似检索、上下文组装、防幻觉 Prompt 注入与引用溯源提取
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RagChatService {

    private final ChatLanguageModel chatModel;
    private final EmbeddingModel embeddingModel;
    private final EmbeddingStore<TextSegment> embeddingStore;

    @Value("${ai.rag.top-k:3}")
    private Integer topK;

    @Value("${ai.rag.min-score:0.60}")
    private Double minScore;

    public ChatDTO.Response askBlogKnowledge(String userQuestion) {
        log.info("[RAG 检索] 收到用户提问: {}", userQuestion);

        // 🔴【RAG 核心代码 7】：构造带有 Top-K 与相似度门禁（MinScore）的检索引擎
        ContentRetriever retriever = EmbeddingStoreContentRetriever.builder()
                .embeddingStore(embeddingStore)
                .embeddingModel(embeddingModel)
                .maxResults(topK)
                .minScore(minScore)
                .build();

        // 🔴【RAG 核心代码 8】：执行 ANN 向量相似度检索
        List<Content> retrievedContents = retriever.retrieve(Query.from(userQuestion));

        // 兜底分支：如果没有达到 0.60 相似度阈值的切片，直接阻断，不调 LLM，省 Token 且防胡编
        if (retrievedContents == null || retrievedContents.isEmpty()) {
            log.info("[RAG 门禁触发] 未找到相似度高于 {} 的知识切片", minScore);
            return new ChatDTO.Response("抱歉，在我的技术博客知识库中未找到与该问题相关的内容。", List.of());
        }

        // 🔴【RAG 核心代码 9】：上下文拼装与元数据真实溯源提取
        StringBuilder contextBuilder = new StringBuilder();
        Map<Integer, ChatDTO.SourceCitation> uniqueSourcesMap = new LinkedHashMap<>();
        int displayIndex = 1;

        for (int i = 0; i < retrievedContents.size(); i++) {
            TextSegment segment = retrievedContents.get(i).textSegment();
            Metadata meta = segment.metadata();
            Integer articleId = Integer.parseInt(meta.getString("article_id"));
            String title = meta.getString("title");

            // 1. 上下文全量拼接（大模型需要所有相关细节，不丢弃切片）
            contextBuilder.append(String.format("[%d] 来源: 《%s》\n内容:\n%s\n\n",
                    (i + 1), title, segment.text()));

            // 2. 🔴 溯源列表按 articleId 去重：如果这篇文章已经出现过，就不重复添加链接
            if (!uniqueSourcesMap.containsKey(articleId)) {
                uniqueSourcesMap.put(articleId, new ChatDTO.SourceCitation(
                        displayIndex++, // 独立的展示序号 [1], [2]
                        title,
                        articleId
                ));
            }
        }

        // 提取去重后的干净列表
        List<ChatDTO.SourceCitation> sources = new ArrayList<>(uniqueSourcesMap.values());

        // 构造带有防幻觉指令的系统与用户混合提示词
        String prompt = String.format("""
                你是由博主个人技术博客驱动的 AI 知识库问答助手。
                请严格依据下方提供的【参考资料】回答用户问题。
                【严格规则】：
                1. 严禁依据参考资料以外的内容进行臆测或扩展；
                2. 针对引用的事实与结论，请在句子末尾标注对应的引用序号（例如 [1] 或 [2]）；
                3. 如果参考资料不足以完整回答，请如实告知没有相关知识文章。

                【参考资料】：
                %s
                【用户提问】：
                %s
                """, contextBuilder.toString().trim(), userQuestion);

        // 🔴【RAG 核心代码 10】：调用外部 LLM 产生最终回答
        String llmAnswer = chatModel.generate(prompt);

        log.info("[RAG 完成] 命中切片数: {}, 生成字数: {}", retrievedContents.size(), llmAnswer.length());
        return new ChatDTO.Response(llmAnswer, sources);
    }
}