package com.my_study.blog.config;

import com.my_study.blog.interceptor.TraceInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 🔴【Web MVC 基础配置】：注册全局拦截器并排除静态资源
 */
@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final TraceInterceptor traceInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(traceInterceptor)
                // 拦截所有应用请求
                .addPathPatterns("/**")
                // 排除静态页面、css、js、favicon 等无状态静态文件，避免大量静态资源产生无意义 traceId 刷屏
                .excludePathPatterns(
                        "/",
                        "/index.html",
                        "/favicon.ico",
                        "/static/**",
                        "/css/**",
                        "/js/**",
                        "/images/**"
                );
    }
}