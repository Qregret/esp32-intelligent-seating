package com.example.smartlab.dto;

import lombok.Data;

@Data
public class Esp32CamFaceAuthRequest {

    /**
     * Required for ESP32: JPEG image encoded as Base64. A data URL prefix is also accepted
     * for browser tests, but ESP32 should send the raw Base64 string.
     */
    private String imageBase64;

    /**
     * Required for ESP32: device/client identifier, for example "esp32s3cam-01".
     */
    private String clientId;

}
