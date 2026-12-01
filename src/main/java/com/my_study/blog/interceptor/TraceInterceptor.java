package com.my_study.blog.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.UUID;

/**
 * 🔴【全链路日志追踪拦截器】
 * 原理：
 * 1. 利用 SLF4J MDC（Mapped Diagnostic Context）将唯一 traceId 绑定到当前线程（ThreadLocal）。
 * 2. 在请求入口生成或继承 traceId；在请求彻底离开（afterCompletion）时无条件清理，防止 Tomcat 线程池污染。
 */
@Slf4j
@Component
public class TraceInterceptor implements HandlerInterceptor {

    public static final String TRACE_ID_HEADER = "X-Trace-Id";
    public static final String MDC_TRACE_ID_KEY = "traceId";

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // 1. 优先从请求头获取 traceId（支持前端或微服务网关透传），没有则自主生成
        String traceId = request.getHeader(TRACE_ID_HEADER);
        if (traceId == null || traceId.trim().isEmpty()) {
            traceId = UUID.randomUUID().toString().replace("-", "");
        }

        // 2. 注入当前线程 MDC 上下文
        // 底层原理：Logback 的 MDCAdapter 维护了一个 ThreadLocal<Map<String, String>>
        MDC.put(MDC_TRACE_ID_KEY, traceId);

        // 3. 将 traceId 回写到响应头，方便前端在控制台/网络面板即时比对排障
        response.setHeader(TRACE_ID_HEADER, traceId);

        log.debug("[MDC 链路初始化] 请求进入: uri=[{}], method=[{}], traceId=[{}]",
                request.getRequestURI(), request.getMethod(), traceId);
        return true;
    }

    /**
     * 🔴【核心避坑点：为什么必须在 afterCompletion 清理而不是 postHandle？】
     * 1. 若 Controller 或 Service 抛出未捕获异常，Spring MVC 将跳过 postHandle，直接执行 afterCompletion。
     * 2. 如果写在 postHandle，异常请求会导致 MDC 残留在当前线程中。
     * 3. Tomcat 复用该工作线程处理新请求时，若新请求未生成 traceId，就会沿用旧 traceId 造成“日志串线”；
     *    且长期持有的静态引用可能导致 ThreadLocal 内存泄漏。
     */
    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        try {
            log.debug("[MDC 链路终结] 请求结束: status=[{}]", response.getStatus());
        } finally {
            // 严格无条件清理当前线程的所有上下文数据
            MDC.remove(MDC_TRACE_ID_KEY);
            MDC.clear();
        }
    }
}