package com.example.smartlab.dto;

import lombok.Data;

/**
 * ESP32-S3-CAM 选座请求体。
 *
 * 认证成功后，用户在 ST7789 屏幕上选好座位，ESP32 通过 MQTT topic: seat/select
 * 发送的 JSON 格式:
 * {
 *   "seat":     "seat01",
 *   "user":     "张三",
 *   "clientId": "esp32s3_face_login"
 * }
 *
 * 注意：此请求由认证流程内部调用，ESP32 选座触发后，
 * 后端直接对该已认证用户开启对应座位，不走临时用户逻辑。
 */
@Data
public class Esp32CamSeatSelectRequest {

    /**
     * 座位编码，格式为 "seat01" ~ "seat06"（大小写不敏感）
     * 后端通过 normalizeSeatCode 转换，与 iot_seats.seat_code 匹配
     */
    private String seat;

    /**
     * 认证用户的姓名（用于日志展示，最终以数据库 userId 为准）
     * 仅作辅助信息，真正的 userId 在 authToken 中携带
     */
    private String user;

    /** ESP32 客户端 ID */
    private String clientId;

    /**
     * 认证令牌：认证成功后后端通过 MQTT 下发给 ESP32 的短期票据，
     * 格式为 userId 的字符串，用于选座时校验用户身份，防止伪造。
     * 例如 "42"（即 iot_users.id）
     */
    private String authToken;
}
