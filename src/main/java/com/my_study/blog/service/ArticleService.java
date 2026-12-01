package com.my_study.blog.service;

import com.my_study.blog.mapper.ArticleMapper;
import com.my_study.blog.model.Article;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 🔴【文章基础服务】：专注于 MySQL 核心 CRUD 基础业务
 */
@Service
@Slf4j
public class ArticleService {

    @Autowired
    private RedisTemplate<String, Object> redisTemplate;

    private final ArticleMapper articleMapper;

    public ArticleService(ArticleMapper articleMapper) {
        this.articleMapper = articleMapper;
    }

    private static final String CACHE_PREFIX = "article:";

    // 1. 列表全量查询
    public List<Article> listAll() {
        return articleMapper.findAll();
    }

    // 2. 基础按 ID 查询（用于后台编辑回显）
    public Article findById(Integer id) {
        String cacheKey = CACHE_PREFIX + id;
        try {
            Article cached = (Article) redisTemplate.opsForValue().get(cacheKey);
            if (cached != null) return cached;
        } catch (Exception e) {
            log.error("Redis 连接失败，跳过缓存查库: {}", e.getMessage());
        }

        Article article = articleMapper.findById(id);

        try {
            if (article != null) {
                redisTemplate.opsForValue().set(cacheKey, article, 30, TimeUnit.MINUTES);
            }
        } catch (Exception e) {
            log.error("Redis 写入失败: {}", e.getMessage());
        }

        return article;
    }

    // 3. 标题模糊搜索
    public List<Article> search(String keyword) {
        return articleMapper.searchByTitle(keyword);
    }

    // 4. 新增文章
    public Article add(Article article) {
        Article existing = articleMapper.findById(article.getId());
        if (existing == null) {
            articleMapper.insert(article);
            return article;
        }
        return null;
    }

    // 5. 更新文章
    public Article update(Article article) {
        Article existing = articleMapper.findById(article.getId());
        if (existing != null) {
            articleMapper.update(article);
            redisTemplate.delete(CACHE_PREFIX + article.getId());
            log.info("====> [Cache Evict] 数据更新，已清除基础缓存: {}", article.getId());
            return article;
        }
        return null;
    }

    // 6. 删除文章
    public boolean delete(Integer id) {
        Article existing = articleMapper.findById(id);
        if (existing != null) {
            articleMapper.deleteById(id);
            redisTemplate.delete(CACHE_PREFIX + id);
            log.info("====> [Cache Clear] 数据删除，已清理基础缓存: {}", id);
            return true;
        }
        return false;
    }
}