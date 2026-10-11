package com.my_study.blog.service;

import com.my_study.blog.dto.ArticleVO;
import com.my_study.blog.mapper.ArticleMapper;
import com.my_study.blog.model.Article;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

@Slf4j
@Service
@RequiredArgsConstructor
public class ArticleHotRankingService {

    private final RedisTemplate<String, Object> redisTemplate;
    private final ArticleMapper articleMapper;

    // 🔴【规范常量定义】：生产级 Key 前缀，防止 Key 冲突
    public static final String HOT_RANK_ZSET_KEY = "article:hot";
    public static final String ARTICLE_DETAIL_CACHE_PREFIX = "article:detail:";
    public static final String ARTICLE_LOCK_PREFIX = "lock:article:detail:";

    // 锁过期时间 5 秒（防止查库服务突发宕机引发永久死锁）
    private static final long LOCK_EXPIRE_MILLIS = 5000L;
    // 最大自旋重试次数
    private static final int MAX_RETRY_COUNT = 5;

    /**
     * 1. 累加文章热度分（ZINCRBY）
     * 对应命令：ZINCRBY article:hot 1 {articleId}
     */
    public void recordView(Integer articleId) {
        if (articleId == null) return;
        try {
            // Redis ZSet 底层：跳表 + 字典，O(log N) 复杂度完成热度累加与重新排序
            Double newScore = redisTemplate.opsForZSet()
                    .incrementScore(HOT_RANK_ZSET_KEY, String.valueOf(articleId), 1.0);
            log.debug("[热度累加] 文章 ID: {}, 当前最新热度分: {}", articleId, newScore);
        } catch (Exception e) {
            // 降级原则：Redis 计分失败绝不能阻断核心业务，只记错误日志
            log.error("[Redis 异常] 累加文章热度失败, ID: {}, 错误: {}", articleId, e.getMessage());
        }
    }

    /**
     * 2. 拉取全站热度排行榜 Top N
     * 对应命令：ZREVRANGE article:hot 0 (limit-1) WITHSCORES
     */
    public List<ArticleVO> getTopHotArticles(int limit) {
        log.info("[热榜拉取] 正在拉取 Top {} 热度榜单", limit);
        try {
            // 倒序拉取分数最高的 Top N
            Set<ZSetOperations.TypedTuple<Object>> typedTuples = redisTemplate.opsForZSet()
                    .reverseRangeWithScores(HOT_RANK_ZSET_KEY, 0, limit - 1);

            if (typedTuples == null || typedTuples.isEmpty()) {
                log.warn("[热榜为空] Redis 中暂无热度数据，降级回表查询最新文章");
                return queryFallbackLatestArticles(limit);
            }

            List<ArticleVO> result = new ArrayList<>();
            for (ZSetOperations.TypedTuple<Object> tuple : typedTuples) {
                if (tuple.getValue() == null) continue;
                Integer articleId = Integer.parseInt(tuple.getValue().toString());
                Double score = tuple.getScore();

                ArticleVO detail = getArticleDetail(articleId);
                if (detail != null && !detail.isEmpty()) {
                    // 🔴【核心修复 1】：同时给 hotScore 和 viewCount 赋值，确保前端任何模板都能读到！
                    detail.setHotScore(score);
                    detail.setViewCount(score);
                    result.add(detail);
                }
            }
            return result;
        } catch (Exception e) {
            log.error("[热榜异常] 拉取榜单失败，启动 MySQL 降级保活: {}", e.getMessage());
            return queryFallbackLatestArticles(limit);
        }
    }

    /**
     * 3. 查询文章详情（带原子 SETNX 互斥锁防击穿 + 动态注入实时最新热度分）
     */
    public ArticleVO getArticleDetail(Integer articleId) {
        // 1. 获取防击穿缓存文章详情
        ArticleVO vo = getArticleDetailWithRetry(articleId, 0);

        // 2. 🔴【核心修复 2】：动态从 Redis ZSet 中提取最新实时热度分组装进 VO
        if (vo != null && !vo.isEmpty()) {
            try {
                // Redis 字典查询 score 是 O(1) 内存操作，纳秒级响应
                Double realTimeScore = redisTemplate.opsForZSet()
                        .score(HOT_RANK_ZSET_KEY, String.valueOf(articleId));

                double score = (realTimeScore != null) ? realTimeScore : 0.0;
                vo.setHotScore(score);
                vo.setViewCount(score); // 强行同步，使前端详情页刷新即展示最新数字
            } catch (Exception e) {
                log.error("[热度查询异常] 无法获取实时分数: {}", e.getMessage());
            }
        }

        return vo;
    }

    /**
     * 内部递归/自旋受控查询方法
     */
    private ArticleVO getArticleDetailWithRetry(Integer articleId, int retryCount) {
        if (articleId == null) return null;

        String cacheKey = ARTICLE_DETAIL_CACHE_PREFIX + articleId;
        String lockKey = ARTICLE_LOCK_PREFIX + articleId;

        // ----------------- 第一步：Cache Aside 尝试读缓存 -----------------
        try {
            ArticleVO cached = (ArticleVO) redisTemplate.opsForValue().get(cacheKey);
            if (cached != null) {
                if (cached.isEmpty()) {
                    log.warn("[缓存防穿透触发] 命中空值缓存，阻断无效查库请求, ID: {}", articleId);
                    return null;
                }
                log.info("[缓存命中 HIT] 线程 [{}] 从 Redis 成功读取文章: {}", Thread.currentThread().getName(), articleId);
                return cached;
            }
        } catch (Exception e) {
            log.error("[Redis 读故障] 无法连接 Redis，被迫直接降级查库: {}", e.getMessage());
            return queryDbAndBuildVO(articleId);
        }

        // ----------------- 第二步：缓存未命中 (MISS)，尝试争抢分布式互斥锁 -----------------
        log.warn("[缓存未命中 MISS] 线程 [{}] 准备抢占互斥锁防击穿, ID: {}", Thread.currentThread().getName(), articleId);

        // 生成唯一 Token，防止线程 A 超时后误释放线程 B 的锁
        String lockToken = UUID.randomUUID().toString();

        // 🔴【核心代码：SET key value NX PX 5000 原语】
        Boolean acquired = false;
        try {
            acquired = redisTemplate.opsForValue()
                    .setIfAbsent(lockKey, lockToken, Duration.ofMillis(LOCK_EXPIRE_MILLIS));
        } catch (Exception e) {
            log.error("[Redis 锁故障] 加锁指令执行异常: {}", e.getMessage());
            return queryDbAndBuildVO(articleId);
        }

        // ----------------- 第三步：互斥分支处理 -----------------
        if (Boolean.TRUE.equals(acquired)) {
            // ⭐ 抢锁成功分支：由该线程独立代表全站查询 MySQL 并重构缓存
            log.info("🔥 [获取锁成功 ACQUIRED] 线程 [{}] 赢得锁抢占权，正在回表 MySQL, ID: {}",
                    Thread.currentThread().getName(), articleId);
            try {
                // 1. 查询 MySQL
                Article article = articleMapper.findById(articleId);

                // 2. 缓存穿透防御：如果数据库也没有，写一个短命空对象进缓存（60 秒），防止被黑客空查轰垮
                if (article == null) {
                    log.warn("[DB 未找到数据] 写入空值防穿透缓存, ID: {}", articleId);
                    redisTemplate.opsForValue().set(cacheKey, ArticleVO.EMPTY, Duration.ofSeconds(60));
                    return null;
                }

                // 3. 构造 VO 并回写 Redis
                ArticleVO vo = buildVO(article);

                // 🔴【防雪崩设计】：基础缓存 30 分钟 + 随机 0~300 秒扰动，打散同一批文章的过期时间点
                int jitterSeconds = ThreadLocalRandom.current().nextInt(300);
                Duration expireDuration = Duration.ofMinutes(30).plusSeconds(jitterSeconds);
                redisTemplate.opsForValue().set(cacheKey, vo, expireDuration);

                log.info(" [回写缓存成功] 线程 [{}] 已将数据重建至 Redis, TTL: {} 秒",
                        Thread.currentThread().getName(), expireDuration.getSeconds());
                return vo;
            } finally {
                // 4. 🔴【安全释放锁】：只释放由自己持有的锁，防误删
                safeReleaseLock(lockKey, lockToken);
            }
        } else {
            // ⚡ 抢锁失败分支：未抢到锁的并发线程，自旋等待后重试查缓存
            log.info("⏳ [锁竞争等待 WAITING] 线程 [{}] 抢锁失败，正在休眠等待其完成回写... 当前重试次数: {}",
                    Thread.currentThread().getName(), retryCount + 1);

            if (retryCount >= MAX_RETRY_COUNT) {
                log.error("💥 [重试超限 TIMEOUT] 线程 [{}] 超过最大重试次数，执行兜底降级查库", Thread.currentThread().getName());
                return queryDbAndBuildVO(articleId);
            }

            try {
                // 休眠 50 毫秒（给持锁线程充足的回表和写缓存时间）
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }

            // 自旋重试：再次调用自身（此时持锁线程大概率已写回缓存，这次进来将直接击中缓存！）
            return getArticleDetailWithRetry(articleId, retryCount + 1);
        }
    }

    /**
     * 安全释放锁机制
     */
    private void safeReleaseLock(String lockKey, String lockToken) {
        try {
            Object currentLockValue = redisTemplate.opsForValue().get(lockKey);
            if (lockToken.equals(currentLockValue)) {
                redisTemplate.delete(lockKey);
                log.info("🔓 [释放锁成功 RELEASED] 线程 [{}] 锁已安全释放", Thread.currentThread().getName());
            }
        } catch (Exception e) {
            log.error("[释放锁异常] Key: {}, Err: {}", lockKey, e.getMessage());
        }
    }

    private ArticleVO queryDbAndBuildVO(Integer articleId) {
        Article article = articleMapper.findById(articleId);
        return article != null ? buildVO(article) : null;
    }

    private ArticleVO buildVO(Article a) {
        String fullContent = String.format("【核心概念】: %s\n【代码示例】: %s\n【避坑要点】: %s\n【个人理解】: %s",
                a.getConcept(), a.getCodeExample(), a.getPitfalls(), a.getUnderstanding());
        Double score = a.getViewCount() != null ? a.getViewCount() : 0.0;

        return ArticleVO.builder()
                .id(a.getId())
                .title(a.getTitle())
                .concept(a.getConcept())
                .codeExample(a.getCodeExample())
                .pitfalls(a.getPitfalls())
                .understanding(a.getUnderstanding())
                .viewCount(score)
                .summary(a.getConcept())
                .content(fullContent)
                .hotScore(score)
                .createdAt(a.getCreatedAt())
                .build();
    }

    private List<ArticleVO> queryFallbackLatestArticles(int limit) {
        List<Article> articles = articleMapper.findAll();
        List<ArticleVO> list = new ArrayList<>();
        int count = 0;
        for (Article a : articles) {
            if (count++ >= limit) break;
            list.add(buildVO(a));
        }
        return list;
    }
}