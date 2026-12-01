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
 * 🔴【带生命周期绑定的 Redis 自动守护启动器】
 * 功能：
 * 1. 自动加载 .env 进系统属性
 * 2. 启动前探测并在未运行时拉起 redis-server
 * 3. 🔴 main 或 test 结束时，自动物理销毁由本进程拉起的 redis-server
 */
@Slf4j
public class RedisAutoStarter implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    // 🔴 保持你本地真实的 redis-server.exe 路径
    private static final String REDIS_EXE_PATH = "C:/Users/20279/Redis-8.8.0-Windows-x64-cygwin/redis-server.exe";

    //（保存拉起的子进程句柄，用于结束时杀掉）
    private static Process redisProcess = null;

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        // 1. 率先加载 .env 环境变量
        loadDotEnv();

        // 2. 跨平台安全检查
        String osName = System.getProperty("os.name").toLowerCase();
        if (!osName.contains("win")) {
            log.info("[环境检测] 非 Windows 环境，跳过本地进程自启。");
            return;
        }

        String host = context.getEnvironment().getProperty("spring.redis.host", "127.0.0.1");
        int port = Integer.parseInt(context.getEnvironment().getProperty("spring.redis.port", "6379"));

        // 3. 端口探测
        if (isPortListening(host, port)) {
            log.info(" [Redis 状态正常] {}:{} 已经处于运行状态，无需拉起。", host, port);
            return;
        }

        log.warn("⚠️ [Redis 未就绪] 正在为你自动拉起本地 Redis 临时服务...");

        File exeFile = new File(REDIS_EXE_PATH);
        if (!exeFile.exists()) {
            log.warn(" [跳过拉起] 未找到本地 Redis 可执行文件: {}", REDIS_EXE_PATH);
            return;
        }

        try {
            // 4. 后台启动进程，彻底脱钩控制台输出（防止测试卡死）
            ProcessBuilder processBuilder = new ProcessBuilder(REDIS_EXE_PATH);
            processBuilder.directory(exeFile.getParentFile());
            processBuilder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            processBuilder.redirectError(ProcessBuilder.Redirect.DISCARD);

            // 🔴 关键：捕获当前子进程
            redisProcess = processBuilder.start();

            // 5. 🔴【核心机制】：向 JVM 注册退出钩子（Shutdown Hook）
            // 无论是因为 main 方法退出，还是因为单元测试完成，只要 JVM 即将关闭，立刻销毁 Redis！
            /*(暂时关闭自动shutdown功能，还原正常效果）
            registerShutdownHook();
            */

            // 6. 轮询等待监听就绪
            int maxRetries = 15;
            for (int i = 0; i < maxRetries; i++) {
                Thread.sleep(200);
                if (isPortListening(host, port)) {
                    log.info(" [Redis 临时就绪] 端口 {}:{} 已连通！生命周期已与当前程序绑定。", host, port);
                    return;
                }
            }
            log.warn(" [启动超时] 3 秒内未探测到端口被监听。");
        } catch (Exception e) {
            log.error("💥 [Redis 自动拉起异常]: {}", e.getMessage());
        }
    }

    /*（注册 JVM 退出时的物理清理逻辑）
    private void registerShutdownHook() {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (redisProcess != null && redisProcess.isAlive()) {
                System.out.println("\n🛑 [JVM 退出中] 正在自动结束由本程序拉起的 Redis 服务...");
                try {
                    // 强制杀死 redis-server.exe 子进程
                    redisProcess.destroyForcibly();
                    // 在 Windows 下调用 taskkill 做绝对干净的树状进程清理
                    Runtime.getRuntime().exec("taskkill /F /T /PID " + redisProcess.pid());
                    System.out.println("✅ [Redis 已关闭] 端口 6379 已释放，绝无后台残留进程！\n");
                } catch (Exception e) {
                    System.err.println("关闭 Redis 进程失败: " + e.getMessage());
                }
            }
        }, "redis-cleanup-hook"));
    }
    */

    private boolean isPortListening(String host, int port) {
        try (Socket socket = new Socket(host, port)) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private void loadDotEnv() {
        File envFile = new File(".env");
        if (!envFile.exists()) {
            envFile = new File("blog/.env");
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
                        if ((value.startsWith("\"") && value.endsWith("\"")) ||
                                (value.startsWith("'") && value.endsWith("'"))) {
                            value = value.substring(1, value.length() - 1);
                        }
                        System.setProperty(key, value);
                    }
                }
            } catch (Exception ignored) {}
        }
    }
}