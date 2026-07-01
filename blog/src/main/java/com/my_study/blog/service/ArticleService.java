package com.my_study.blog.service;

import com.my_study.blog.mapper.ArticleMapper;
import com.my_study.blog.model.Article;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class ArticleService {

    private final ArticleMapper articleMapper;

    public ArticleService(ArticleMapper articleMapper){this.articleMapper = articleMapper;}

    public List<Article> listAll(){
        return articleMapper.findAll();
    }

    public Article findById(Integer id){
        return articleMapper.findById(id);
    }

    public List<Article> search(String keyword){
        return articleMapper.searchByTitle(keyword);
    }

    public Article add(Article article){
        Article existing = articleMapper.findById(article.getId());
        if (existing==null) {
            articleMapper.insert(article);
            return article;
        } else {
            return null;
        }
    }

    public Article update(Article article){
        Article existing = articleMapper.findById(article.getId());
        if (existing!=null) {
            articleMapper.update(article);
            return article;
        } else {
            return null;
        }
    }

    public boolean delete(Integer id){
        Article existing = articleMapper.findById(id);
        if (existing!=null) {
            articleMapper.deleteById(id);
            return true;
        } else {
            return false;
        }
    }

}