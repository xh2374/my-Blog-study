package com.my_study.blog.component;

import com.my_study.blog.mapper.ArticleMapper;
import com.my_study.blog.model.Article;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import dev.langchain4j.store.embedding.EmbeddingStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 🔴【工业级 RAG 离线管道】：支持自动分批处理（Batching），彻底防止切片过多撑爆外部 API 限制
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BlogKnowledgeInitializer implements ApplicationRunner {

    private final ArticleMapper articleMapper;
    private final EmbeddingModel embeddingModel;
    private final EmbeddingStore<TextSegment> embeddingStore;

    @Value("${ai.rag.chunk-size:400}")
    private Integer chunkSize;

    @Value("${ai.rag.chunk-overlap:50}")
    private Integer chunkOverlap;

    // 智谱/OpenAI 安全批次大小（单次请求不超过 32 条切片）
    private static final int BATCH_SIZE = 32;

    @Override
    public void run(ApplicationArguments args) {
        log.info(">>>>>> [RAG 初始化] 正在从 MySQL 读取博客文章构建向量索引...");

        List<Article> articles = articleMapper.findAll();
        if (articles == null || articles.isEmpty()) {
            log.warn("MySQL 中没有文章数据，跳过 RAG 知识库初始化");
            return;
        }

        // 1. 初始化切分器
        DocumentSplitter splitter = DocumentSplitters.recursive(chunkSize, chunkOverlap);
        List<TextSegment> allSegments = new ArrayList<>();

        // 2. 将所有文章解析并切分为 TextSegment 列表
        for (Article article : articles) {
            String markdownContent = String.format("""
                    # 文章标题：《%s》
                    ## 1. 核心概念
                    %s
                    ## 2. 代码示例
                    ```java
                    %s
                    ```
                    ## 3. 常见踩坑与注意事项
                    %s
                    ## 4. 个人理解与通俗类比
                    %s
                    """,
                    article.getTitle(),
                    article.getConcept() == null ? "暂无" : article.getConcept(),
                    article.getCodeExample() == null ? "// 暂无代码" : article.getCodeExample(),
                    article.getPitfalls() == null ? "暂无" : article.getPitfalls(),
                    article.getUnderstanding() == null ? "暂无" : article.getUnderstanding()
            );

            Metadata metadata = Metadata.from("article_id", String.valueOf(article.getId()))
                    .add("title", article.getTitle());

            Document doc = Document.from(markdownContent, metadata);
            // 收集当前文章切分出的所有片段
            allSegments.addAll(splitter.split(doc));
        }

        log.info(">>>>>> [切分完成] 总计切分为 {} 个知识片段，开始分批次向量化入库...", allSegments.size());

        // 🔴【核心修复点】：采用滑动批次（每次最多取 32 条发给 API，杜绝超过 64 条报错）
        for (int i = 0; i < allSegments.size(); i += BATCH_SIZE) {
            int end = Math.min(i + BATCH_SIZE, allSegments.size());
            List<TextSegment> batch = allSegments.subList(i, end);

            // 批量计算当前批次的 Embedding 向量
            Response<List<Embedding>> embeddingResponse = embeddingModel.embedAll(batch);

            // 存入内存向量库
            embeddingStore.addAll(embeddingResponse.content(), batch);

            log.info("-> 已成功入库切片进度: {} / {}", end, allSegments.size());
        }

        log.info(">>>>>> [RAG 初始化完成] 成功安全向量化全部 {} 篇博客（共 {} 个切片）！",
                articles.size(), allSegments.size());
    }
}