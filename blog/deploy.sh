#!/bin/bash

echo ">>> 1. 使用 Maven 打包项目 (需本地已装 Maven)..."
# 如果你没装 maven，可以改用 ./mvnw clean package
mvn clean package -DskipTests

echo ">>> 2. 检查镜像并构建..."
# 使用 docker compose 自动根据 Dockerfile 构建 app 镜像
sudo docker compose build

echo ">>> 3. 启动全套服务 (MySQL, Redis, App)..."
sudo docker compose up -d

echo ">>> 4. 部署成功！"
echo "服务端口: 8081"
echo "提示: 如果数据库是第一次启动，可能需要几秒钟初始化。"
sudo docker compose ps