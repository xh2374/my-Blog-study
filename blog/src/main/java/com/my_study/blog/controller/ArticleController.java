package com.my_study.blog.controller;

import org.springframework.ui.Model;
import com.my_study.blog.model.Article;
import com.my_study.blog.service.ArticleService;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Controller
@RequestMapping("/articles")
public class ArticleController {

    private final ArticleService articleService;

    public ArticleController(ArticleService articleService){this.articleService = articleService;}

    // 1. 获取文章列表
    @GetMapping
    public String list(Model model) {
        List<Article> articles = articleService.listAll();
        model.addAttribute("articles", articles);
        return "article/top";
    }

    // 新路径：根据热度获取前5篇文章
    @GetMapping("/hot")
    public String showHotRanking(Model model) {
        List<Article> hotArticles = articleService.listHotArticles(5);
        model.addAttribute("hotArticles", hotArticles);
        return "article/hot_rank"; // 返回页面
    }

    // 2. 关键词搜索
    @GetMapping("/search")
    public String search(@RequestParam(required = false) String keyword, Model model) {
        List<Article> articles = articleService.search(keyword);
        model.addAttribute("articles", articles);
        model.addAttribute("keyword", keyword);
        return "article/top";
    }

    // 3. 查询具体文章
    @GetMapping("/{id}")
    public String detail(@PathVariable Integer id, Model model) {
        Article article = articleService.findById(id);
        if (article!=null) {
            articleService.recordView(id);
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
        if (article!=null) {
            model.addAttribute("article", article);
            return "article/form";
        } else {
            return "article/404";
        }
    }

    // 7. 更新文章
    @PostMapping("/update")
    public String update(Article article) {
        articleService.update(article);
        return "redirect:/articles/" + article.getId();
    }

    // 8. 删除单个文章
    @GetMapping("/delete/{id}")
    public String delete(@PathVariable Integer id) {
        articleService.delete(id);
        return "redirect:/articles";
    }

}