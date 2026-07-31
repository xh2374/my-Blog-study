-- 1. 创建数据库
CREATE DATABASE IF NOT EXISTS `blog_db` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;

USE `blog_db`;

-- 2. 创建 article 表 (完全匹配你的截图)
CREATE TABLE IF NOT EXISTS `article` (
                                         `id` INT AUTO_INCREMENT PRIMARY KEY,
                                         `title` VARCHAR(200) NOT NULL,
    `concept` VARCHAR(1000) NOT NULL,
    `code_example` TEXT,
    `pitfalls` VARCHAR(1000),
    `understanding` VARCHAR(1000),
    -- 优化：增加默认值，这样你插入数据时不需要手动传时间
    `created_at` TIMESTAMP DEFAULT CURRENT_TIMESTAMP
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 3. 插入一条初始数据（用于测试）
INSERT INTO `article` (`title`, `concept`, `understanding`) VALUES
    ('Docker 部署成功', '容器化技术', '通过 Docker Compose 成功实现了数据库自动初始化');