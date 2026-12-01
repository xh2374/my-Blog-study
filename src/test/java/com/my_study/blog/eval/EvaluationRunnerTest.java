package com.my_study.blog.eval;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingSearchResult;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Slf4j
@SpringBootTest
public class EvaluationRunnerTest {

    @Autowired
    private EmbeddingModel embeddingModel; // 复用 Spring 容器中配置好的智谱 Embedding 模型

    private final ObjectMapper objectMapper = new ObjectMapper();

    // 记录单次实验结果的数据模型
    private record ExperimentResult(
            int chunkSize,
            int chunkOverlap,
            int topK,
            double hitRate,
            double mrr,
            List<String> failedCaseIds
    ) {}

    @Test
    @DisplayName("执行 RAG 检索分块正交评估矩阵测试")
    void runOrthogonalEvaluation() throws Exception {
        log.info("========== [阶段 5] RAG 自动化评估体系：正交实验开始 ==========");

        // 1. 加载基准语料与评测集
        String corpusText = loadClasspathFile("eval/sample_blog_corpus.txt");
        Document corpusDoc = Document.from(corpusText);

        String jsonTestset = loadClasspathFile("eval/eval-testset.json");
        List<EvalTestCase> testCases = objectMapper.readValue(jsonTestset, new TypeReference<>() {});
        log.info("成功加载测试文档（长度: {} 字符），评测集数量: {} 条", corpusText.length(), testCases.size());

        // 2. 定义正交实验变量矩阵
        int[] chunkSizes = {256, 512, 1024};
        double[] overlapRatios = {0.10, 0.20}; // 10% vs 20%
        int[] topKs = {2, 3, 5};

        List<ExperimentResult> results = new ArrayList<>();
        Map<String, List<String>> badCaseDiagnosticMap = new LinkedHashMap<>();

        // 3. 嵌套遍历正交实验组
        for (int chunkSize : chunkSizes) {
            for (double overlapRatio : overlapRatios) {
                int overlap = (int) (chunkSize * overlapRatio);

                // 3.1 内存中切分文档
                DocumentSplitter splitter = DocumentSplitters.recursive(chunkSize, overlap);
                List<TextSegment> rawSegments = splitter.split(corpusDoc);

                // 3.2 注入唯一 Chunk 标识
                List<TextSegment> enrichedSegments = new ArrayList<>();
                for (int i = 0; i < rawSegments.size(); i++) {
                    TextSegment raw = rawSegments.get(i);
                    Metadata meta = raw.metadata().copy();
                    meta.put("chunk_id", String.format("chunk_%03d", i));
                    enrichedSegments.add(TextSegment.from(raw.text(), meta));
                }

                // 3.3 重建全新的 InMemoryEmbeddingStore
                InMemoryEmbeddingStore<TextSegment> memoryStore = new InMemoryEmbeddingStore<>();

                // 批量向量化并存入堆内存
                List<Embedding> embeddings = embeddingModel.embedAll(enrichedSegments).content();
                memoryStore.addAll(embeddings, enrichedSegments);

                // 3.4 针对不同 Top-K 评测同一套向量索引
                for (int topK : topKs) {
                    double totalHit = 0.0;
                    double totalReciprocalRank = 0.0;
                    List<String> failedCasesThisRun = new ArrayList<>();

                    for (EvalTestCase tc : testCases) {
                        // 向量化 Query
                        Embedding queryEmbedding = embeddingModel.embed(tc.query()).content();

                        // 在内存向量库中执行余弦相似度检索
                        EmbeddingSearchRequest searchRequest = EmbeddingSearchRequest.builder()
                                .queryEmbedding(queryEmbedding)
                                .maxResults(topK)
                                .minScore(0.0) // 评估召回能力，不设门禁拦截
                                .build();

                        EmbeddingSearchResult<TextSegment> searchResult = memoryStore.search(searchRequest);
                        List<EmbeddingMatch<TextSegment>> matches = searchResult.matches();

                        // 判定是否命中 Ground Truth 锚点
                        int rankFound = -1;
                        for (int rank = 0; rank < matches.size(); rank++) {
                            String chunkContent = matches.get(rank).embedded().text();
                            if (isGroundTruthHit(chunkContent, tc.groundTruthAnchors())) {
                                rankFound = rank + 1; // 1-based index
                                break;
                            }
                        }

                        if (rankFound > 0) {
                            totalHit += 1.0;
                            totalReciprocalRank += (1.0 / rankFound);
                        } else {
                            failedCasesThisRun.add(tc.id());
                            // 记录 Bad Case 详情用于诊断
                            String diagKey = String.format("[%s][%s] (Chunk:%d, Overlap:%d, TopK:%d)",
                                    tc.id(), tc.category(), chunkSize, overlap, topK);
                            badCaseDiagnosticMap.computeIfAbsent(diagKey, k -> new ArrayList<>())
                                    .add(String.format("Query: '%s' | 未能命中锚点: %s", tc.query(), tc.groundTruthAnchors()));
                        }
                    }

                    double hitRate = (totalHit / testCases.size()) * 100.0;
                    double mrr = totalReciprocalRank / testCases.size();

                    results.add(new ExperimentResult(chunkSize, overlap, topK, hitRate, mrr, failedCasesThisRun));
                }
            }
        }

        // 4. 控制台打印美化 Markdown 表格与 Bad Case 剖析
        printMarkdownReport(results, badCaseDiagnosticMap);
    }

    /**
     * 判断文档切片是否命中了标准答案包含的所有锚点关键词
     */
    private boolean isGroundTruthHit(String chunkContent, List<String> anchors) {
        if (anchors == null || anchors.isEmpty()) return false;
        // 必须包含全部锚点才视为准确命中
        for (String anchor : anchors) {
            if (!chunkContent.contains(anchor)) {
                return false;
            }
        }
        return true;
    }

    private String loadClasspathFile(String path) throws Exception {
        ClassPathResource resource = new ClassPathResource(path);
        try (InputStream is = resource.getInputStream()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void printMarkdownReport(List<ExperimentResult> results, Map<String, List<String>> badCases) {
        StringBuilder sb = new StringBuilder();
        sb.append("\n\n==================== [README 沉淀：RAG 正交实验对比矩阵] ====================\n\n");
        sb.append("| 实验组 | Chunk Size | Chunk Overlap | Top-K | Hit Rate@K (%) | MRR@K  | 未命中案例 (Bad Cases) |\n");
        sb.append("| :---: | :---: | :---: | :---: | :---: | :---: | :--- |\n");

        int expIndex = 1;
        ExperimentResult best = null;

        for (ExperimentResult res : results) {
            if (best == null || res.hitRate > best.hitRate || (res.hitRate == best.hitRate && res.mrr > best.mrr)) {
                best = res;
            }
            sb.append(String.format("| #%02d | %d 字符 | %d 字符 | %d | **%.1f%%** | **%.3f** | %s |\n",
                    expIndex++,
                    res.chunkSize,
                    res.chunkOverlap,
                    res.topK,
                    res.hitRate,
                    res.mrr,
                    res.failedCaseIds.isEmpty() ? "全部召回 (无)" : String.join(", ", res.failedCaseIds)
            ));
        }

        sb.append("\n### 🏆 最佳调优参数建议:\n");
        sb.append(String.format("- **最佳配置**: Chunk Size = **%d** 字符, Overlap = **%d** 字符, Top-K = **%d**\n",
                best.chunkSize, best.chunkOverlap, best.topK));
        sb.append(String.format("- **最佳基准**: Hit Rate@%d = **%.1f%%**, MRR@%d = **%.3f**\n\n",
                best.topK, best.hitRate, best.topK, best.mrr));

        sb.append("### 🔍 典型 Bad Case 归因剖析 (节选 3 例):\n");
        int count = 0;
        for (var entry : badCases.entrySet()) {
            if (count++ >= 3) break;
            sb.append(String.format("1. **案例**: `%s`\n", entry.getKey()));
            sb.append(String.format("   - **根因分析**: %s\n", entry.getValue().getFirst()));
            sb.append("   - **归因解释**: 专有名词（如中英文缩写或特殊命令）未被向量强相关捕捉，或切片过小导致锚点被截断分散在不同切片。\n");
        }
        sb.append("\n=========================================================================\n");

        System.out.println(sb.toString());
    }
}