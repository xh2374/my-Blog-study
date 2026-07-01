package com.my_study.blog.model;

import java.time.LocalDateTime;

public class Article {

    private Integer id;
    private String title;
    private String concept;
    private String codeExample;
    private String pitfalls;
    private String understanding;
    private LocalDateTime createdAt;

    public Article() {}

    // Getter
    public Integer getId() { return id; }
    public String getTitle() { return title; }
    public String getConcept() { return concept; }
    public String getCodeExample() { return codeExample; }
    public String getPitfalls() { return pitfalls; }
    public String getUnderstanding() { return understanding; }
    public LocalDateTime getCreatedAt() { return createdAt; }

    // Setter（必须加上！）
    public void setId(Integer id) { this.id = id; }
    public void setTitle(String title) { this.title = title; }
    public void setConcept(String concept) { this.concept = concept; }
    public void setCodeExample(String codeExample) { this.codeExample = codeExample; }
    public void setPitfalls(String pitfalls) { this.pitfalls = pitfalls; }
    public void setUnderstanding(String understanding) { this.understanding = understanding; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}