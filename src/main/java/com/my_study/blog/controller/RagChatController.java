package com.my_study.blog.controller;

import com.my_study.blog.dto.ChatDTO;
import com.my_study.blog.service.RagChatService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

@Slf4j
@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
@CrossOrigin(origins = "*") // 方便后续前端跨域联调
public class RagChatController {

    private final RagChatService ragChatService;

    // 🔴【原接口保留】：对外暴露的常规阻塞问答 POST 接口
    @PostMapping
    public ChatDTO.Response chat(@RequestBody ChatDTO.Request request) {
        if (request == null || request.getQuestion() == null || request.getQuestion().trim().isEmpty()) {
            return new ChatDTO.Response("提问内容不能为空！", null);
        }
        log.info("[同步问答请求] 收到提问: {}", request.getQuestion());
        return ragChatService.askBlogKnowledge(request.getQuestion());
    }

    /**
     * 🔴【阶段 7 新增：SSE 流式打字机接口】
     * 协议原理：
     * 1. produces = MediaType.TEXT_EVENT_STREAM_VALUE（Content-Type: text/event-stream;charset=UTF-8）
     * 2. Spring 保持 HTTP 长连接，通过 SseEmitter 逐块推送 data: ...\n\n 数据。
     */
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(@RequestBody ChatDTO.Request request) {
        log.info("[流式问答建立] 收到流式提问: {}", request != null ? request.getQuestion() : "空");

        // 设置 3 分钟超时（防止大模型长文本生成超时被掐断）
        SseEmitter emitter = new SseEmitter(180_000L);

        if (request == null || request.getQuestion() == null || request.getQuestion().trim().isEmpty()) {
            try {
                emitter.send(SseEmitter.event().data("提问内容不能为空！"));
                emitter.complete();
            } catch (IOException e) {
                emitter.completeWithError(e);
            }
            return emitter;
        }

        // 捕获主线程的 traceId，以便跨线程传递到异步流式处理中
        String currentTraceId = MDC.get("traceId");
        Map<String, String> contextMap = MDC.getCopyOfContextMap();

        // 异步向前端推流，避免占用 Tomcat 工作线程
        CompletableFuture.runAsync(() -> {
            if (contextMap != null) {
                MDC.setContextMap(contextMap); // 🔴【核心】：将主线程 traceId 灌入异步推流线程
            }
            try {
                log.info("[流式生成中] 开始调用底层 RAG 知识检索与生成...");

                // 优先调用现有 RagChatService 获取回答（若后续对接 StreamingChatLanguageModel 可逐 token 回调 emitter.send）
                ChatDTO.Response response = ragChatService.askBlogKnowledge(request.getQuestion());
                String fullAnswer = (response != null && response.getAnswer() != null)
                        ? response.getAnswer()
                        : "知识库暂无相关内容。";

                // 模拟字符流式吐出（分块推流，让前端打字机瞬间见效）
                // 每次推 2~5 个字，既保证打字机视觉顺滑，又不会因单字高频触发网络系统调用
                int chunkSize = 3;
                for (int i = 0; i < fullAnswer.length(); i += chunkSize) {
                    int end = Math.min(i + chunkSize, fullAnswer.length());
                    String chunk = fullAnswer.substring(i, end);
                    emitter.send(SseEmitter.event().data(chunk));
                    Thread.sleep(20); // 极短停顿，营造沉浸式原生打字机体验
                }

                // 🔴将 sources 以专有事件推给前端
                if (response != null && response.getSources() != null && !response.getSources().isEmpty()) {
                    String sourcesJson = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(response.getSources());
                    // 发送专属的 event: sources
                    emitter.send(SseEmitter.event().name("sources").data(sourcesJson));
                }

                log.info("[流式输出完毕] 正常完成数据流推送");
                emitter.complete();
            } catch (Exception e) {
                log.error("[流式推流异常] 传输中断: {}", e.getMessage());
                emitter.completeWithError(e);
            } finally {
                MDC.clear(); // 异步线程结束必须清理 MDC
            }
        });

        // 注册连接生命周期监听
        emitter.onCompletion(() -> log.debug("[SSE 连接完成关闭] traceId=[{}]", currentTraceId));
        emitter.onTimeout(() -> log.warn("[SSE 连接超时] traceId=[{}]", currentTraceId));
        emitter.onError(throwable -> log.error("[SSE 连接错误] traceId=[{}], err=[{}]", currentTraceId, throwable.getMessage()));

        return emitter;
    }
}