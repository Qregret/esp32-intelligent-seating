# ESP32 智能选座系统

本项目是一个基于 ESP32 与微服务架构的智能座位预约与管理系统。集成了人脸识别、RFID 刷卡双重认证机制。

## 项目结构
- **frontend (前端)**：基于 Vue 构建的用户交互与管理界面。
- **backend (后端)**：基于 Java Spring Boot 构建的核心业务逻辑服务端。
- **face_recognition_service (微服务)**：基于 Python 的人脸识别微服务，提供高精度的身份核验能力。

## 核心特性
- ESP32 物联网设备实时状态同步。
- 网页端一键选座与远程监控。
- 多重身份验证（RFID 卡片 + 实时人脸识别）。

## 快速启动
1. 启动 backend 目录下的 Spring Boot 服务。
2. 启动 face_recognition_service 目录下的人脸识别服务（需配置相应的 Python 运行环境）。
3. 在 frontend 目录下运行 
pm install 与 
pm run dev 启动前端面板。


## ⚠️ 安全与配置提示
- **API Keys**：本项目的人脸识别微服务对接了**阿里云视觉服务 API**。默认通过系统环境变量 \ALIBABA_CLOUD_ACCESS_KEY_ID\ 与 \ALIBABA_CLOUD_ACCESS_KEY_SECRET\ 读取。请使用您自己的阿里云 API 凭证来启动微服务。
- **数据库与 MQTT**：在 \ackend/src/main/resources/application.yml\ 中，所有的数据库密码与 MQTT Broker 密码已被重置为占位符。请根据您的服务器环境进行修改配置。
- **前端地址**：复制 `frontend/.env.example` 为未跟踪的本地 `.env`，再填写部署地址。仓库中的示例配置不包含个人服务器 IP 或域名。
- **部署配置**：数据库、MQTT、阿里云凭据和 Vercel 重写地址必须放在服务器环境或未跟踪的本地配置中，不要提交真实值或构建压缩包。
