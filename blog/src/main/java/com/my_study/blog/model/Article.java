package com.my_study.blog.model;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
public class Article {

    private Integer id;
    private String title;
    private String concept;
    private String codeExample;
    private String pitfalls;
    private String understanding;
    private LocalDateTime createdAt;
    private Double viewCount; // 用于展示热度分

    public Article() {}

}