package com.my_study.blog.mapper;

import com.my_study.blog.model.Article;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface ArticleMapper {

    // 1. 查询所有（按 id 倒序）
    @Select("SELECT * FROM article ORDER BY id DESC")
    List<Article> findAll();
    // ↑ 返回 List，MyBatis 自动把每行数据转成 Article 对象

    // 2. 按 id 查询
    @Select("SELECT * FROM article WHERE id = #{id}")
    Article findById(@Param("id") Integer id);
    // ↑ 返回单个对象，没有找到时返回 null

    // 3. 按标题搜索
    @Select("SELECT * FROM article WHERE title LIKE CONCAT('%', #{keyword}, '%')")
    List<Article> searchByTitle(@Param("keyword") String keyword);
    // ↑ CONCAT 拼接 %，实现模糊查询

    // 4. 插入文章
    @Insert("INSERT INTO article(title, concept, code_example, pitfalls, understanding) VALUES(#{title}, #{concept}, #{codeExample}, #{pitfalls}, #{understanding})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Article article);
    // ↑ 返回影响行数（通常是 1）

    // 5. 更新文章
    @Update("UPDATE article SET title=#{title}, concept=#{concept}, code_example=#{codeExample}, pitfalls=#{pitfalls}, understanding=#{understanding} WHERE id = #{id}")
    int update(Article article);
    // ↑ 返回影响行数（0 或 1）

    // 6. 删除文章
    @Delete("DELETE FROM article WHERE id = #{id}")
    int deleteById(@Param("id") Integer id);
    // ↑ 返回影响行数

}
