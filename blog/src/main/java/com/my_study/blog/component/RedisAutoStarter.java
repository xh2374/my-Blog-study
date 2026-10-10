package com.my_study.blog.component;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * 🔴【增强版 Redis 自动保活启动器】
 * 动态读取 Spring 绑定的端口并带有健壮的重试机制与路径自检
 */
@Slf4j
public class RedisAutoStarter implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    // 🔴【必须修改项】：请务必改成你电脑上真实的 redis-server.exe 物理绝对路径！
    // 如果路径包含空格或反斜杠，注意使用双反斜杠 \\ 转义
    private static final String REDIS_EXE_PATH = "C:\\Users\\20279\\Redis-8.8.0-Windows-x64-cygwin\\redis-server.exe";

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        // 🔴【原生保底】：在 Spring 启动前，优先手动加载 .env 文件进系统属性
        loadDotEnv();
        // 1. 动态从 Spring 环境读取 host 和 port，保证与 application.yml 完全一致
        String host = context.getEnvironment().getProperty("spring.redis.host", "127.0.0.1");
        int port = Integer.parseInt(context.getEnvironment().getProperty("spring.redis.port", "6379"));

        if (isPortListening(host, port)) {
            log.info(" [Redis 探测] 检测到 {}:{} 处于正常运行状态，跳过自动拉起。", host, port);
            return;
        }

        log.warn("⚠️ [Redis 未启动] 正在尝试自动启动本地 Redis 进程...");

        // 2. 检查本地执行文件是否存在
        File exeFile = new File(REDIS_EXE_PATH);
        if (!exeFile.exists()) {
            log.error("💥 [启动致命错误] 找不到 Redis 可执行文件！");
            log.error("👉 当前配置路径: {}", REDIS_EXE_PATH);
            log.error("👉 请打开 RedisAutoStarter.java，将 REDIS_EXE_PATH 改为你本地真实的 redis-server.exe 路径！");
            return;
        }

        try {
            // 3. 后台启动进程（继承父进程错误流，方便暴露报错信息）
            ProcessBuilder processBuilder = new ProcessBuilder(REDIS_EXE_PATH);
            processBuilder.directory(exeFile.getParentFile()); // 将工作目录设为 redis 所在目录（自动读取同级 conf）
            processBuilder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            processBuilder.redirectError(ProcessBuilder.Redirect.DISCARD);
            processBuilder.start();

            // 4. 循环自旋探测（最多等待 3 秒，直到端口真正被监听）
            int maxRetries = 15;
            for (int i = 0; i < maxRetries; i++) {
                Thread.sleep(200);
                if (isPortListening(host, port)) {
                    log.info(" [Redis 启动成功] 端口 {}:{} 已经成功监听！耗时约 {} ms", host, port, (i + 1) * 200);
                    return;
                }
            }
            log.error("💥 [Redis 启动超时] 3 秒内未探测到端口被监听，请检查 Redis 是否启动崩溃。");
        } catch (Exception e) {
            log.error("💥 [Redis 自动拉起异常]: {}", e.getMessage(), e);
        }
    }

    private boolean isPortListening(String host, int port) {
        try (Socket socket = new Socket(host, port)) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * 自动寻找并加载 .env 文件，彻底解决多层目录和 IDEA 路径识别问题
     */
    private static void loadDotEnv() {
        File envFile = new File(".env");
        if (!envFile.exists()) {
            envFile = new File("blog/.env"); // 兼容父目录启动的情况
        }

        if (envFile.exists()) {
            try (BufferedReader reader = new BufferedReader(new FileReader(envFile, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (!line.isEmpty() && !line.startsWith("#") && line.contains("=")) {
                        int index = line.indexOf('=');
                        String key = line.substring(0, index).trim();
                        String value = line.substring(index + 1).trim();
                        // 去除可能包裹的双引号或单引号
                        if ((value.startsWith("\"") && value.endsWith("\"")) ||
                                (value.startsWith("'") && value.endsWith("'"))) {
                            value = value.substring(1, value.length() - 1);
                        }
                        // 注入系统全局属性，Spring Boot 的 ${KEY} 会自动优先读取它！
                        System.setProperty(key, value);
                    }
                }
                System.out.println("✅ [成功加载环境变量] 来源: " + envFile.getAbsolutePath());
            } catch (Exception e) {
                System.err.println("⚠️ 加载 .env 异常: " + e.getMessage());
            }
        } else {
            System.err.println("⚠️ 未找到 .env 文件，当前工作路径为: " + new File(".").getAbsolutePath());
        }
    }
}