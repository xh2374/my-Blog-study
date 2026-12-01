package com.my_study.blog;

import com.my_study.blog.component.RedisAutoStarter;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class BlogSystemApplication {

    public static void main(String[] args) {

        // 注册 Redis 自动拉起初始化器
        SpringApplication app = new SpringApplication(BlogSystemApplication.class);
        app.addInitializers(new RedisAutoStarter());

        // 正式启动
        app.run(args);
        System.out.println("请访问http://localhost:8081/articles\n");
    }

}