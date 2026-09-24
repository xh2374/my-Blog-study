package com.my_study.blog.controller;

import com.my_study.blog.dto.ChatDTO;
import com.my_study.blog.service.RagChatService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
@CrossOrigin(origins = "*") // 方便后续前端跨域联调
public class RagChatController {

    private final RagChatService ragChatService;

    // 🔴【RAG 核心代码 11】：对外暴露的知识库问答 POST 接口
    @PostMapping
    public ChatDTO.Response chat(@RequestBody ChatDTO.Request request) {
        if (request == null || request.getQuestion() == null || request.getQuestion().trim().isEmpty()) {
            return new ChatDTO.Response("提问内容不能为空！", null);
        }
        return ragChatService.askBlogKnowledge(request.getQuestion());
    }
}