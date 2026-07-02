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
                Article article = this.findById(id);

                if (article != null) {
                    // 将热度分注入对象，供前端显示
                    article.setViewCount(score);
                    hotList.add(article);
                }
            }
        }
        return hotList;
    }

    /**
     * 核心改进：查询详情页（带缓存 + 分布式锁 + 热度统计）
     */
    public Article findById(Integer id) {
        String cacheKey = CACHE_PREFIX + id;

        // 1. 先查 Redis
        Article cached = (Article) redisTemplate.opsForValue().get(cacheKey);
        if (cached != null) {
            log.info("====> [Redis HIT] 命中缓存，ID: {}", id);
            return cached;
        }

        // 2. 缓存失效，尝试抢占分布式锁（防止击穿）
        String lockKey = LOCK_PREFIX + id;
        Boolean isLock = redisTemplate.opsForValue().setIfAbsent(lockKey, "1", 10, TimeUnit.SECONDS);

        if (Boolean.TRUE.equals(isLock)) {
            try {
                log.info("====> [Redis MISS] 抢锁成功，查询数据库，ID: {}", id);
                // 3. 查数据库
                Article article = articleMapper.findById(id);

                // 4. 重建缓存 (设置 30-40 分钟随机过期时间，防止雪崩)
                if (article != null) {
                    long expire = 30 + new Random().nextInt(10);
                    redisTemplate.opsForValue().set(cacheKey, article, expire, TimeUnit.MINUTES);
                }
                return article;
            } finally {
                // 5. 释放锁
                redisTemplate.delete(lockKey);
            }
        } else {
            // 6. 没抢到锁的，等 100ms 再重试（递归）
            try {
                Thread.sleep(100);
            }
            catch (InterruptedException e) {}
            return findById(id);
        }
    }

    /**
     * 业务上的阅读：用于详情页展示，计分
     */
    public void recordView(Integer id) {
        // 手动增加热度
        redisTemplate.opsForZSet().incrementScore(HOT_RANK_KEY, id.toString(), 1);
        // 紧接着设置/重置过期时间（比如 1 天）
        // 每次有人点，这个 1 天就会重新计时
        redisTemplate.expire(HOT_RANK_KEY, 1, TimeUnit.DAYS);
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