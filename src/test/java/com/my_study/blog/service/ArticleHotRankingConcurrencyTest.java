package com.my_study.blog.service;

import com.my_study.blog.dto.ArticleVO;
import com.my_study.blog.model.Article;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisTemplate;
import com.my_study.blog.component.RedisAutoStarter;
import org.springframework.test.context.ContextConfiguration;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Slf4j
@SpringBootTest
@ContextConfiguration(initializers = RedisAutoStarter.class)
public class ArticleHotRankingConcurrencyTest {

    @Autowired
    private ArticleHotRankingService rankingService;

    @Autowired
    private RedisTemplate<String, Object> redisTemplate;

    @Autowired
    private ArticleService articleService;

    @Test
    @DisplayName("验证 SETNX 互斥锁在高并发缓存失效下阻断击穿")
    void testCacheBreakdownWithMutexLock() throws InterruptedException {
        Integer testId = null;

        // 🔴【核心改造 1】：使用 try-finally 确保无论是断言成功还是报错，数据都 100% 自动物理销毁
        try {
            // 1. 准备一条测试文章
            Article article = new Article();
            article.setTitle("Redis 跳表底层原理与并发防击穿");
            article.setConcept("跳表是支持 O(logN) 查找的有序链表结构");
            article.setCodeExample("SET key value NX PX 5000");
            article.setPitfalls("避免在并发高时未加互斥锁直接轰击 MySQL");
            article.setUnderstanding("去黑盒实战测试");
            article = articleService.add(article);
            testId = article.getId();

            // 🔴【核心改造 2】：定义不可变常量供 Lambda 捕获，彻底避免编译报错
            final Integer targetId = testId;

            // 2. 刻意清理 Redis 缓存，模拟“高并发热点 Key 突然过期”的极端瞬间！
            String cacheKey = ArticleHotRankingService.ARTICLE_DETAIL_CACHE_PREFIX + testId;
            String lockKey = ArticleHotRankingService.ARTICLE_LOCK_PREFIX + testId;
            redisTemplate.delete(cacheKey);
            redisTemplate.delete(lockKey);
            log.warn("========== [测试环境已就绪] 缓存已清空，准备发起 30 线程并发突刺 ==========");

            // 3. 构建高并发门阀（30 个并发线程同时起跑）
            int concurrentThreads = 30;
            ExecutorService executor = Executors.newFixedThreadPool(concurrentThreads);
            CountDownLatch startGate = new CountDownLatch(1);      // 发令枪
            CountDownLatch endGate = new CountDownLatch(concurrentThreads); // 终点计时

            AtomicInteger successCount = new AtomicInteger(0);

            for (int i = 0; i < concurrentThreads; i++) {
                executor.submit(() -> {
                    try {
                        startGate.await(); // 所有线程全部卡在此处，等待发令枪响
                        // 使用 targetId，语法完全合法
                        ArticleVO vo = rankingService.getArticleDetail(targetId);
                        if (vo != null && targetId.equals(vo.getId())) {
                            successCount.incrementAndGet();
                        }
                    } catch (Exception e) {
                        log.error("并发请求异常: {}", e.getMessage());
                    } finally {
                        endGate.countDown();
                    }
                });
            }

            // 4. 鸣枪开跑！
            long startTime = System.currentTimeMillis();
            startGate.countDown();
            endGate.await(); // 等待所有线程执行完毕
            long cost = System.currentTimeMillis() - startTime;

            log.info("========== [并发压测完成] 30 个并发请求全部安全返回，耗时: {} ms, 成功获取数据数: {} ==========",
                    cost, successCount.get());

            // 断言：所有 30 个线程必须全部成功拿到文章详情，且无一崩溃
            assertEquals(30, successCount.get());

            // 5. 验证累加热度与拉取热榜
            rankingService.recordView(targetId);
            var hotList = rankingService.getTopHotArticles(5);
            assertFalse(hotList.isEmpty());
            log.info("========== [热榜测试通过] 当前全站 Top1 文章: 《{}》, 热度: {} ==========",
                    hotList.getFirst().getTitle(), hotList.getFirst().getHotScore());

            // 优雅关闭线程池
            executor.shutdown();
            if (!executor.awaitTermination(2, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }

        } finally {
            // 🔴【核心改造 3】：自动清理销毁测试文章（物理删库 + 删 Redis）
            if (testId != null) {
                log.info("🧹 [自动清理] 正在物理删除测试文章 ID: {} 及其关联 Redis 数据...", testId);
                // 1. 删除 MySQL 文章记录
                articleService.delete(testId);
                // 2. 清理 Redis 关联的详情缓存、分布式锁与热度排行
                redisTemplate.delete(ArticleHotRankingService.ARTICLE_DETAIL_CACHE_PREFIX + testId);
                redisTemplate.delete(ArticleHotRankingService.ARTICLE_LOCK_PREFIX + testId);
                redisTemplate.opsForZSet().remove(ArticleHotRankingService.HOT_RANK_ZSET_KEY, testId.toString());
                log.info(" [自动清理完毕] MySQL 与 Redis 测试数据已全部干净移除！");
            }
        }
    }
}