package com.example.smartlab.dto;

import lombok.Data;

/**
 * ESP32-S3-CAM 发来的 RFID 认证请求体。
 *
 * ESP32 端通过 MQTT topic: rfid/upload
 * 发送的 JSON 格式:
 * {
 *   "uid":      "9FE42955",
 *   "clientId": "esp32s3_face_login"
 * }
 */
@Data
public class Esp32CamRfidAuthRequest {

    /** RFID 卡的 UID 字符串；也兼容读卡器完整上报帧，后端会提取第 8-11 字节作为短 UID。 */
    private String uid;

    /** ESP32 客户端 ID */
    private String clientId;
}
