# 1. 使用 Java 21 运行环境
FROM docker.m.daocloud.io/library/eclipse-temurin:21-jre-alpine

# 2. 设置容器内的工作目录
WORKDIR /app

# 3. 复制打包好的 jar 包
# 这里的名字必须匹配你 pom.xml 里的 artifactId 和 version
COPY target/blog-0.0.1-SNAPSHOT.jar app.jar

# 4. 设置时区
ENV TZ=Asia/Shanghai

# 5. 暴露你在 application.yml 中定义的 8081 端口
EXPOSE 8081

# 6. 启动命令
ENTRYPOINT ["java", "-jar", "app.jar"]