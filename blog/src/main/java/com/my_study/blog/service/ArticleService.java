package com.my_study.blog.service;

import com.my_study.blog.mapper.ArticleMapper;
import com.my_study.blog.model.Article;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;

@Service
@Slf4j // 方便在控制台看命中/未命中日志
public class ArticleService {

    @Autowired
    private RedisTemplate<String, Object> redisTemplate;

    private final ArticleMapper articleMapper;
    public ArticleService(ArticleMapper articleMapper) {
        this.articleMapper = articleMapper;
    }

    // 定义 Key 常量（规范化）
    private static final String CACHE_PREFIX = "article:";
    private static final String LOCK_PREFIX = "lock:article:";
    private static final String HOT_RANK_KEY = "article:hot_rank";

    public List<Article> listAll() {
        // 列表查询暂时走 DB，复杂的列表缓存建议等阶段 4.7 再学
        return articleMapper.findAll();
    }

    public List<Article> listHotArticles(int limit) {
        try {
            // 1. 准备 Key（使用 Service 内部定义的常量）
            String rankKey = "article:hot_rank";

            // 2. 直接使用自己的 redisTemplate，不再需要通过 getter 或者公开变量
            Set<ZSetOperations.TypedTuple<Object>> typedTuples =
                    redisTemplate.opsForZSet().reverseRangeWithScores(rankKey, 0, limit - 1);

            List<Article> hotList = new ArrayList<>();

            if (typedTuples != null) {
                for (ZSetOperations.TypedTuple<Object> tuple : typedTuples) {
                    // 获取 ID 和分数
                    Object value = tuple.getValue();
                    if (value == null) continue;

                    Integer id = Integer.parseInt(value.toString());
                    Double score = tuple.getScore();

                    // 3. 直接调用内部方法 findById (它自带 Redis 缓存逻辑)
                    Article article = findById(id);

                    if (article != null) {
                        // 将热度分注入对象，供前端显示
                        article.setViewCount(score);
                        hotList.add(article);
                    }
                }
            }
            return hotList;
        } catch (Exception e) {
            log.error("Redis 获取排行榜失败: {}", e.getMessage());
            return articleMapper.findAll(); // 降级：Redis 挂了就给用户看普通列表
        }
    }

    /**
     * 核心改进：查询详情页（带缓存 + 分布式锁 + 热度统计）
     */
    public Article findById(Integer id) {
        String cacheKey = CACHE_PREFIX + id;

        // --- 第一步：尝试从缓存读，报错了就跳过 ---
        try {
            Article cached = (Article) redisTemplate.opsForValue().get(cacheKey);
            if (cached != null) return cached;
        } catch (Exception e) {
            // 如果 Redis 挂了，只打印一行日志，不要让整个方法崩溃
            log.error("Redis 连接失败，正在跳过缓存直接查询数据库: {}", e.getMessage());
        }

        // --- 第二步：查询数据库（这是兜底逻辑） ---
        // 注意：如果 Redis 挂了，分布式锁 setIfAbsent 也会报错，所以这里也要处理
        Article article = articleMapper.findById(id);

        // --- 第三步：尝试写回缓存，报错了也跳过 ---
        try {
            if (article != null) {
                redisTemplate.opsForValue().set(cacheKey, article, 30, TimeUnit.MINUTES);
            }
        } catch (Exception e) {
            log.error("Redis 写入失败: {}", e.getMessage());
        }

        return article;
    }

    /**
     * 业务上的阅读：用于详情页展示，计分
     */
    public void recordView(Integer id) {
        try {
            redisTemplate.opsForZSet().incrementScore(HOT_RANK_KEY, id.toString(), 1);
        } catch (Exception e) {
            // Redis 挂了就不计分了，没关系，不能让用户看不了文章
            log.error("Redis 计分失败: {}", e.getMessage());
        }
    }

    public List<Article> search(String keyword) {
        return articleMapper.searchByTitle(keyword);
    }

    public Article add(Article article) {
        // 插入数据库，通常不需要立刻加缓存
        Article existing = articleMapper.findById(article.getId());
        if (existing == null) {
            articleMapper.insert(article);
            return article;
        }
        return null;
    }

    /**
     * 改进：更新逻辑（双写一致性）
     */
    public Article update(Article article) {
        Article existing = articleMapper.findById(article.getId());
        if (existing != null) {
            // 1. 先更新数据库
            articleMapper.update(article);
            // 2. 核心操作：删除旧缓存（失效模式）
            // 为什么删而不更新？因为更新开销大，且容易有并发问题
            redisTemplate.delete(CACHE_PREFIX + article.getId());
            log.info("====> [Cache Evict] 数据更新，已清除缓存: {}", article.getId());
            return article;
        }
        return null;
    }

    /**
     * 改进：删除逻辑
     */
    public boolean delete(Integer id) {
        Article existing = articleMapper.findById(id);
        if (existing != null) {
            // 1. 先删库
            articleMapper.deleteById(id);
            // 2. 顺手把缓存也删了
            redisTemplate.delete(CACHE_PREFIX + id);
            // 3. 把排行榜里的热度也清了
            redisTemplate.opsForZSet().remove(HOT_RANK_KEY, id.toString());
            log.info("====> [Cache Clear] 数据删除，已清理相关缓存及热度: {}", id);
            return true;
        }
        return false;
    }
}