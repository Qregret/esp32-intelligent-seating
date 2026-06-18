package com.example.smartlab.dto;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

@Data
public class Esp32CamAuthResponse {

    private boolean success;
    private String method;
    private String clientId;
    private Long authEventId;
    private Long userId;
    private String userName;
    private String authToken;
    private String reason;
    private String rfidUid;
    private boolean faceFound;
    private int count;
    private List<String> names = new ArrayList<>();
    private BigDecimal similarity = BigDecimal.ZERO;
    private String cameraStatus;
    private String flowState;
    private String authResult;
    private String statusText;
    private String esp32Topic;
    private String esp32Payload;
}
