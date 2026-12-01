package com.my_study.blog.config;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.chat.ChatLanguageModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiEmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
public class RagConfig {

    @Value("${ai.api-key}")
    private String apiKey;

    @Value("${ai.base-url}")
    private String baseUrl;

    @Value("${ai.chat.model-name:glm-4-flash}")
    private String chatModelName;

    @Value("${ai.chat.temperature:0.1}")
    private Double temperature;

    @Value("${ai.embedding.model-name:embedding-3}")
    private String embeddingModelName;

    @Value("${ai.embedding.dimension:1024}")
    private Integer dimension;

    // 🔴【RAG 核心代码 1】：装配大模型推理客户端 (ChatLanguageModel)
    @Bean
    public ChatLanguageModel chatLanguageModel() {
        return OpenAiChatModel.builder()
                .apiKey(apiKey)
                .baseUrl(baseUrl)
                .modelName(chatModelName)
                .temperature(temperature) // 低温度控制，降低发散
                .timeout(Duration.ofSeconds(60))
                .logRequests(false)
                .logResponses(false)
                .build();
    }

    // 🔴【RAG 核心代码 2】：装配文本向量化客户端 (EmbeddingModel)
    @Bean
    public EmbeddingModel embeddingModel() {
        return OpenAiEmbeddingModel.builder()
                .apiKey(apiKey)
                .baseUrl(baseUrl)
                .modelName(embeddingModelName)
                .dimensions(dimension)
                .timeout(Duration.ofSeconds(30))
                .build();
    }

    // 🔴【RAG 核心代码 3】：装配内存向量数据库 (EmbeddingStore)
    @Bean
    public EmbeddingStore<TextSegment> embeddingStore() {
        // 基于内存存储切片与向量，开发调试极快，无需外部 Docker
        return new InMemoryEmbeddingStore<>();
    }
}