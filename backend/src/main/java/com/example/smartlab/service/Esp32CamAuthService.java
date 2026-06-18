package com.example.smartlab.service;

import com.example.smartlab.dto.Esp32CamAuthResponse;

public interface Esp32CamAuthService {

    void handleFaceAuth(String imageBase64, String clientId);

    void handleRfidAuth(String uid, String clientId);

    void handleSeatSelect(String seat, String authToken, String clientId);

    Esp32CamAuthResponse authenticateFace(String imageBase64, String clientId, boolean publishToMqtt);

    Esp32CamAuthResponse authenticateFaceBytes(byte[] jpegBytes, String clientId, boolean publishToMqtt);

    Esp32CamAuthResponse authenticateRfid(String uid, String clientId, boolean publishToMqtt);

    Esp32CamAuthResponse selectSeat(String seat, String authToken, String clientId, boolean publishToMqtt);
}
