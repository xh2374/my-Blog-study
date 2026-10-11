package com.my_study.blog.controller;

import com.my_study.blog.dto.ArticleVO;
import com.my_study.blog.model.Article;
import com.my_study.blog.service.ArticleHotRankingService;
import com.my_study.blog.service.ArticleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@Controller
@RequestMapping("/articles")
@RequiredArgsConstructor // 自动生成包含 final 字段的构造函数注入
public class ArticleController {

    private final ArticleService articleService;
    // 🔴【核心装配】：注入高性能热榜与防击穿服务
    private final ArticleHotRankingService rankingService;
    private final RedisTemplate<String, Object> redisTemplate;

    // 1. 获取文章列表
    @GetMapping
    public String list(Model model) {
        List<Article> articles = articleService.listAll();
        model.addAttribute("articles", articles);
        return "article/top";
    }

    // 🔴【核心改造 1】：根据热度获取前 5 篇文章
    // 原理：直接走 Redis ZSet 跳表倒序扫描（O(logN)），零 MySQL 扫表开销
    @GetMapping("/hot")
    public String showHotRanking(Model model) {
        List<ArticleVO> hotArticles = rankingService.getTopHotArticles(5);
        model.addAttribute("hotArticles", hotArticles);
        return "article/hot_rank"; // 返回排行榜页面
    }

    // 2. 关键词搜索
    @GetMapping("/search")
    public String search(@RequestParam(required = false) String keyword, Model model) {
        List<Article> articles = articleService.search(keyword);
        model.addAttribute("articles", articles);
        model.addAttribute("keyword", keyword);
        return "article/top";
    }

    // 🔴【核心改造 2】：查询具体文章详情页
    // 原理：享受 SETNX 互斥锁防击穿 + 缓存防穿透/防雪崩，并累加 ZSet 实时热度
    @GetMapping("/{id}")
    public String detail(@PathVariable Integer id, Model model) {
        // 1. 累加实时热度（ZINCRBY article:hot 1 {id}）
        rankingService.recordView(id);

        // 2. 查详情：多线程并发访问同一篇过期文章时，只有 1 个线程查库，其余自旋等待
        ArticleVO article = rankingService.getArticleDetail(id);

        if (article != null && !article.isEmpty()) {
            model.addAttribute("article", article);
            return "article/detail";
        } else {
            return "article/404";
        }
    }

    // 4. 获取空白文章表单
    @GetMapping("/new")
    public String newForm(Model model) {
        Article article = new Article();
        model.addAttribute("article", article);
        return "article/form";
    }

    // 5. 保存新文章
    @PostMapping
    public String create(Article article) {
        articleService.add(article);
        return "redirect:/articles";
    }

    // 6. 获取文章表单以编辑
    @GetMapping("/edit/{id}")
    public String editForm(@PathVariable Integer id, Model model) {
        Article article = articleService.findById(id);
        if (article != null) {
            model.addAttribute("article", article);
            return "article/form";
        } else {
            return "article/404";
        }
    }

    // 🔴【核心改造 3】：更新文章（双写一致性安全保障）
    @PostMapping("/update")
    public String update(Article article) {
        articleService.update(article);
        // 核心清理：同步清除防击穿详情缓存，防止用户读到旧版本脏数据
        String detailCacheKey = ArticleHotRankingService.ARTICLE_DETAIL_CACHE_PREFIX + article.getId();
        redisTemplate.delete(detailCacheKey);
        log.info(" [Cache Evict] 文章更新，已同步清理详情防击穿缓存 Key: {}", detailCacheKey);

        return "redirect:/articles/" + article.getId();
    }

    // 🔴【核心改造 4】：删除单个文章
    @GetMapping("/delete/{id}")
    public String delete(@PathVariable Integer id) {
        articleService.delete(id);
        // 同步清理详情缓存与锁
        String detailCacheKey = ArticleHotRankingService.ARTICLE_DETAIL_CACHE_PREFIX + id;
        redisTemplate.delete(detailCacheKey);
        rankingService.recordView(id); // 或清理 ZSet
        redisTemplate.opsForZSet().remove(ArticleHotRankingService.HOT_RANK_ZSET_KEY, id.toString());
        log.info(" [Cache Evict] 文章删除，已同步清理全套缓存与热榜数据, ID: {}", id);

        return "redirect:/articles";
    }
}