package com.my_study.blog;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.my_study.blog.mapper")
public class BlogSystemApplication {

    public static void main(String[] args){
        SpringApplication.run(BlogSystemApplication.class, args);
        System.out.println("请访问http://localhost:8081/articles\n");
    }

}
