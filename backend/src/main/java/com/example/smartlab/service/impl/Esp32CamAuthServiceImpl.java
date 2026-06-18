package com.example.smartlab.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.smartlab.config.MqttProperties;
import com.example.smartlab.dto.Esp32CamAuthResponse;
import com.example.smartlab.dto.SeatPowerRequest;
import com.example.smartlab.entity.IotAuthEvent;
import com.example.smartlab.entity.IotSeat;
import com.example.smartlab.entity.IotUser;
import com.example.smartlab.service.Esp32CamAuthService;
import com.example.smartlab.service.IotAuthEventService;
import com.example.smartlab.service.IotSeatService;
import com.example.smartlab.service.IotSystemLogService;
import com.example.smartlab.service.IotUserService;
import com.example.smartlab.service.SeatOperationService;
import com.example.smartlab.service.StreamService;
import com.example.smartlab.support.AppTime;
import com.example.smartlab.vo.StreamEventVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class Esp32CamAuthServiceImpl implements Esp32CamAuthService {

    private static final Logger log = LoggerFactory.getLogger(Esp32CamAuthServiceImpl.class);

    private static final String TOPIC_FACE_UPLOAD = "face/upload";
    private static final String TOPIC_FACE_RESULT = "face/result";
    private static final String TOPIC_RFID_UPLOAD = "rfid/upload";
    private static final String TOPIC_RFID_RESULT = "rfid/result";
    private static final String TOPIC_SEAT_SELECT = "seat/select";
    private static final String TOPIC_CONSUME_INFO = "consume/info";

    @Value("${app.esp32cam.face-service-url:http://127.0.0.1:5000}")
    private String faceServiceUrl;

    @Value("${app.esp32cam.auth-token-ttl-seconds:120}")
    private int authTokenTtlSeconds;

    private final MqttProperties mqttProperties;
    private final IotUserService iotUserService;
    private final IotSeatService iotSeatService;
    private final IotAuthEventService iotAuthEventService;
    private final SeatOperationService seatOperationService;
    private final IotSystemLogService iotSystemLogService;
    private final StreamService streamService;
    private final ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .version(HttpClient.Version.HTTP_1_1)
            .build();

    private final ConcurrentHashMap<String, AuthTokenEntry> authTokenCache = new ConcurrentHashMap<>();
    private final ScheduledExecutorService tokenCleaner = Executors.newSingleThreadScheduledExecutor(
            runnable -> new Thread(runnable, "esp32cam-token-cleaner"));

    private volatile MqttClient mqttClient;
    private volatile long lastMqttConnectAttemptMs;

    public Esp32CamAuthServiceImpl(MqttProperties mqttProperties,
                                   IotUserService iotUserService,
                                   IotSeatService iotSeatService,
                                   IotAuthEventService iotAuthEventService,
                                   SeatOperationService seatOperationService,
                                   IotSystemLogService iotSystemLogService,
                                   StreamService streamService,
                                   ObjectMapper objectMapper) {
        this.mqttProperties = mqttProperties;
        this.iotUserService = iotUserService;
        this.iotSeatService = iotSeatService;
        this.iotAuthEventService = iotAuthEventService;
        this.seatOperationService = seatOperationService;
        this.iotSystemLogService = iotSystemLogService;
        this.streamService = streamService;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void init() {
        connectIfNeeded();
        tokenCleaner.scheduleAtFixedRate(this::cleanExpiredTokens, 30, 30, TimeUnit.SECONDS);
    }

    @Scheduled(fixedDelayString = "${app.mqtt.reconnect-delay-ms:15000}")
    public void maintainMqttConnection() {
        connectIfNeeded();
    }

    @PreDestroy
    public void shutdown() {
        tokenCleaner.shutdownNow();
        closeMqttClient();
    }

    @Override
    public void handleFaceAuth(String imageBase64, String clientId) {
        authenticateFace(imageBase64, clientId, true);
    }

    @Override
    public void handleRfidAuth(String uid, String clientId) {
        authenticateRfid(uid, clientId, true);
    }

    @Override
    public void handleSeatSelect(String seat, String authToken, String clientId) {
        selectSeat(seat, authToken, clientId, true);
    }

    @Override
    public Esp32CamAuthResponse authenticateFace(String imageBase64, String clientId, boolean publishToMqtt) {
        if (imageBase64 == null || imageBase64.isBlank()) {
            Esp32CamAuthResponse response = failed("face", clientId, "Image payload is empty");
            finishFaceResponse(response, null, publishToMqtt);
            return response;
        }

        byte[] jpegBytes;
        try {
            jpegBytes = Base64.getDecoder().decode(cleanBase64(imageBase64));
        } catch (IllegalArgumentException exception) {
            Esp32CamAuthResponse response = failed("face", clientId, "Image payload is not valid Base64");
            finishFaceResponse(response, null, publishToMqtt);
            return response;
        }

        return authenticateFaceBytes(jpegBytes, clientId, publishToMqtt);
    }

    @Override
    public Esp32CamAuthResponse authenticateFaceBytes(byte[] jpegBytes, String clientId, boolean publishToMqtt) {
        if (jpegBytes == null || jpegBytes.length == 0) {
            Esp32CamAuthResponse response = failed("face", clientId, "Image file is empty");
            finishFaceResponse(response, null, publishToMqtt);
            return response;
        }

        FaceRecognitionResult faceResult = callFaceService(jpegBytes);
        if (faceResult == null) {
            Esp32CamAuthResponse response = failed("face", clientId, "Face service unavailable");
            finishFaceResponse(response, null, publishToMqtt);
            return response;
        }

        Esp32CamAuthResponse response = base("face", clientId);
        response.setFaceFound(faceResult.faceFound);
        response.setCount(faceResult.count);
        response.setNames(faceResult.names);
        response.setSimilarity(faceResult.bestScore);

        if (!faceResult.faceFound || faceResult.names.isEmpty()) {
            markFailed(response, "Face not found");
            finishFaceResponse(response, null, publishToMqtt);
            return response;
        }

        String recognizedName = firstText(faceResult.bestName, faceResult.names.get(0));
        if (recognizedName.isBlank() || "unknown".equalsIgnoreCase(recognizedName)) {
            markFailed(response, "Face is not registered");
            finishFaceResponse(response, null, publishToMqtt);
            return response;
        }

        IotUser user = findUserByRecognizedName(recognizedName);
        if (user == null) {
            markFailed(response, "Recognized face is not bound to a user: " + recognizedName);
            finishFaceResponse(response, null, publishToMqtt);
            return response;
        }

        if (!"active".equalsIgnoreCase(user.getIdentityStatus())) {
            markFailed(response, "User is not active");
            finishFaceResponse(response, user, publishToMqtt);
            return response;
        }

        String authToken = generateAuthToken(user.getId());
        response.setSuccess(true);
        response.setUserId(user.getId());
        response.setUserName(user.getFullName());
        response.setRfidUid(normalizeRfidUid(user.getRfidUid()));
        response.setAuthToken(authToken);
        response.setCameraStatus("recognized");
        response.setFlowState("success");
        response.setAuthResult("granted");
        response.setStatusText("Face auth granted");

        iotSystemLogService.recordLog(null, null, user.getId(), "AI", "info",
                "ESP32-CAM face auth granted: " + user.getFullName(),
                jsonText(json -> {
                    json.put("method", "face");
                    json.put("clientId", defaultClientId(clientId));
                    json.put("recognizedName", recognizedName);
                    json.put("similarity", response.getSimilarity());
                }));

        finishFaceResponse(response, user, publishToMqtt);
        return response;
    }

    @Override
    public Esp32CamAuthResponse authenticateRfid(String uid, String clientId, boolean publishToMqtt) {
        if (uid == null || uid.isBlank()) {
            Esp32CamAuthResponse response = failed("rfid", clientId, "UID is empty");
            finishAuthResponse(response, null, TOPIC_RFID_RESULT, publishToMqtt);
            return response;
        }

        String normalizedUid = normalizeRfidUid(uid);
        IotUser user = findUserByRfidUid(normalizedUid);

        if (user == null) {
            Esp32CamAuthResponse response = failed("rfid", clientId, "RFID card is not registered");
            response.setRfidUid(normalizedUid);
            finishAuthResponse(response, null, TOPIC_RFID_RESULT, publishToMqtt);
            return response;
        }

        if (!"active".equalsIgnoreCase(user.getIdentityStatus())) {
            Esp32CamAuthResponse response = failed("rfid", clientId, "User is not active");
            response.setUserId(user.getId());
            response.setUserName(user.getFullName());
            response.setRfidUid(normalizedUid);
            finishAuthResponse(response, user, TOPIC_RFID_RESULT, publishToMqtt);
            return response;
        }

        Esp32CamAuthResponse response = base("rfid", clientId);
        response.setSuccess(true);
        response.setUserId(user.getId());
        response.setUserName(user.getFullName());
        response.setRfidUid(normalizedUid);
        response.setAuthToken(generateAuthToken(user.getId()));
        response.setCameraStatus("rfid_scanned");
        response.setFlowState("success");
        response.setAuthResult("granted");
        response.setStatusText("RFID auth granted");

        iotSystemLogService.recordLog(null, null, user.getId(), "RFID", "info",
                "ESP32-CAM RFID auth granted: " + user.getFullName(),
                jsonText(json -> {
                    json.put("method", "rfid");
                    json.put("uid", normalizedUid);
                    json.put("clientId", defaultClientId(clientId));
                }));

        finishAuthResponse(response, user, TOPIC_RFID_RESULT, publishToMqtt);
        return response;
    }

    @Override
    public Esp32CamAuthResponse selectSeat(String seat, String authToken, String clientId, boolean publishToMqtt) {
        Esp32CamAuthResponse response = base("seat", clientId);

        if (authToken == null || authToken.isBlank()) {
            markFailed(response, "Auth token is empty");
            finishSeatResponse(response, publishToMqtt);
            return response;
        }

        AuthTokenEntry tokenEntry = authTokenCache.get(authToken);
        if (tokenEntry == null || System.currentTimeMillis() > tokenEntry.expireTimeMs) {
            authTokenCache.remove(authToken);
            markFailed(response, "Auth token is expired");
            finishSeatResponse(response, publishToMqtt);
            return response;
        }

        IotSeat targetSeat = findSeatByCode(seat);
        if (targetSeat == null) {
            markFailed(response, "Seat not found: " + nullSafe(seat));
            finishSeatResponse(response, publishToMqtt);
            return response;
        }

        Long userId = tokenEntry.userId;
        if ("occupied".equalsIgnoreCase(targetSeat.getSeatStatus())
                && targetSeat.getCurrentUserId() != null
                && !userId.equals(targetSeat.getCurrentUserId())) {
            markFailed(response, targetSeat.getSeatCode() + " is already occupied");
            finishSeatResponse(response, publishToMqtt);
            return response;
        }

        IotUser user = iotUserService.getById(userId);
        try {
            SeatPowerRequest powerRequest = new SeatPowerRequest();
            powerRequest.setUserId(userId);
            powerRequest.setSource("esp32cam_auth");
            powerRequest.setRemark("Power on from ESP32-CAM auth");
            IotSeat updatedSeat = seatOperationService.powerOn(targetSeat.getId(), powerRequest);

            authTokenCache.remove(authToken);

            response.setSuccess(true);
            response.setUserId(userId);
            response.setUserName(user == null ? "user-" + userId : user.getFullName());
            response.setFlowState("success");
            response.setAuthResult("granted");
            response.setCameraStatus("seat_selected");
            response.setStatusText("Seat selected");

            iotSystemLogService.recordLog(null, updatedSeat.getId(), userId, "ESP32CAM", "info",
                    "ESP32-CAM seat selected: " + updatedSeat.getSeatCode(),
                    jsonText(json -> {
                        json.put("method", "seat_select");
                        json.put("seat", updatedSeat.getSeatCode());
                        json.put("clientId", defaultClientId(clientId));
                    }));

            streamService.publish(new StreamEventVO("esp32cam-seat-opened", updatedSeat, AppTime.now()));
        } catch (Exception exception) {
            log.error("[ESP32CAM] Seat selection failed: {}", exception.getMessage(), exception);
            markFailed(response, "Seat power on failed: " + exception.getMessage());
        }

        finishSeatResponse(response, publishToMqtt);
        return response;
    }

    private void handleInboundMessage(String topic, String payload) {
        try {
            switch (topic) {
                case TOPIC_FACE_UPLOAD -> {
                    String imageBase64 = payload == null ? "" : payload.trim();
                    String clientId = "unknown";
                    if (imageBase64.startsWith("{")) {
                        JsonNode node = objectMapper.readTree(imageBase64);
                        imageBase64 = node.path("imageBase64").asText("");
                        clientId = node.path("clientId").asText("unknown");
                    }
                    handleFaceAuth(imageBase64, clientId);
                }
                case TOPIC_RFID_UPLOAD -> {
                    JsonNode node = objectMapper.readTree(payload);
                    handleRfidAuth(node.path("uid").asText(""), node.path("clientId").asText("unknown"));
                }
                case TOPIC_SEAT_SELECT -> {
                    JsonNode node = objectMapper.readTree(payload);
                    handleSeatSelect(node.path("seat").asText(""), node.path("authToken").asText(""),
                            node.path("clientId").asText("unknown"));
                }
                default -> log.warn("[ESP32CAM] Unknown MQTT topic: {}", topic);
            }
        } catch (Exception exception) {
            log.error("[ESP32CAM] MQTT message handling failed, topic={}: {}", topic, exception.getMessage(), exception);
        }
    }

    private FaceRecognitionResult callFaceService(byte[] jpegBytes) {
        try {
            String boundary = "----ESP32CAM" + UUID.randomUUID().toString().replace("-", "");
            byte[] partHeader = ("--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"file\"; filename=\"capture.jpg\"\r\n"
                    + "Content-Type: image/jpeg\r\n\r\n").getBytes(StandardCharsets.UTF_8);
            byte[] partFooter = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);

            byte[] body = new byte[partHeader.length + jpegBytes.length + partFooter.length];
            System.arraycopy(partHeader, 0, body, 0, partHeader.length);
            System.arraycopy(jpegBytes, 0, body, partHeader.length, jpegBytes.length);
            System.arraycopy(partFooter, 0, body, partHeader.length + jpegBytes.length, partFooter.length);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(trimTrailingSlash(faceServiceUrl) + "/verify"))
                    .timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.warn("[ESP32CAM] Face service returned status={}, body={}", response.statusCode(), response.body());
                return null;
            }

            JsonNode json = objectMapper.readTree(response.body());
            FaceRecognitionResult result = new FaceRecognitionResult();
            result.faceFound = json.path("face_found").asBoolean(false);
            result.bestName = json.path("best_name").asText("");
            result.bestScore = decimalFrom(json, "best_score", "confidence", "score");
            JsonNode namesNode = json.path("names");
            if (namesNode.isArray()) {
                namesNode.forEach(name -> result.names.add(name.asText()));
            }
            result.count = json.path("count").asInt(result.names.size());
            if (result.bestName.isBlank() && !result.names.isEmpty()) {
                result.bestName = result.names.get(0);
            }
            return result;
        } catch (Exception exception) {
            log.error("[ESP32CAM] Face service call failed: {}", exception.getMessage(), exception);
            return null;
        }
    }

    private void finishFaceResponse(Esp32CamAuthResponse response, IotUser user, boolean publishToMqtt) {
        finishAuthResponse(response, user, TOPIC_FACE_RESULT, publishToMqtt);
    }

    private void finishAuthResponse(Esp32CamAuthResponse response, IotUser user, String topic, boolean publishToMqtt) {
        IotAuthEvent event = saveAuthEvent(response, user);
        if (event != null) {
            response.setAuthEventId(event.getId());
        }
        streamService.publish(new StreamEventVO("auth-event-updated", response, AppTime.now()));

        response.setEsp32Topic(topic);
        response.setEsp32Payload(buildAuthPayload(response));
        if (publishToMqtt) {
            String payload = response.getEsp32Payload();
            CompletableFuture.runAsync(() -> publishMqtt(topic, payload));
        }
    }

    private void finishSeatResponse(Esp32CamAuthResponse response, boolean publishToMqtt) {
        response.setEsp32Topic(TOPIC_FACE_RESULT);
        response.setEsp32Payload(buildSeatPayload(response));
        if (publishToMqtt) {
            String payload = response.getEsp32Payload();
            CompletableFuture.runAsync(() -> publishMqtt(TOPIC_FACE_RESULT, payload));
        }
    }

    private IotAuthEvent saveAuthEvent(Esp32CamAuthResponse response, IotUser user) {
        try {
            IotAuthEvent event = new IotAuthEvent();
            event.setGatewayDeviceId(1L);
            if ("face".equalsIgnoreCase(response.getMethod())) {
                event.setCameraDeviceId(2L);
            }
            if ("rfid".equalsIgnoreCase(response.getMethod())) {
                event.setRfidDeviceId(3L);
            }
            event.setUserId(user == null ? response.getUserId() : user.getId());
            event.setRfidUid(response.getRfidUid());
            event.setCameraStatus(response.getCameraStatus());
            event.setFlowState(response.getFlowState());
            event.setSimilarity(response.getSimilarity());
            event.setAuthResult(response.getAuthResult());
            event.setStatusText(response.getStatusText());
            event.setCreatedAt(AppTime.now());
            iotAuthEventService.save(event);
            return event;
        } catch (Exception exception) {
            log.warn("[ESP32CAM] Failed to save auth event: {}", exception.getMessage());
            return null;
        }
    }

    public void publishConsumeInfo(String seatCode, String userName, String duration, String amount) {
        String payload = jsonText(json -> {
            json.put("seat", nullSafe(seatCode));
            json.put("user", nullSafe(userName));
            json.put("duration", nullSafe(duration));
            json.put("amount", nullSafe(amount));
        });
        publishMqtt(TOPIC_CONSUME_INFO, payload);
    }

    private synchronized void publishMqtt(String topic, String payload) {
        connectIfNeeded();
        if (mqttClient == null || !mqttClient.isConnected()) {
            log.warn("[ESP32CAM] MQTT is not connected, skip publish topic={}", topic);
            return;
        }
        try {
            MqttMessage message = new MqttMessage(payload.getBytes(StandardCharsets.UTF_8));
            message.setQos(mqttProperties.getQos());
            mqttClient.publish(topic, message);
            log.info("[ESP32CAM] MQTT result published: topic={}", topic);
        } catch (MqttException exception) {
            log.warn("[ESP32CAM] MQTT publish failed: {}", exception.getMessage());
        }
    }

    private synchronized void connectIfNeeded() {
        if (!mqttProperties.isEnabled()) {
            return;
        }
        if (mqttClient != null && mqttClient.isConnected()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastMqttConnectAttemptMs < Math.max(1000L, mqttProperties.getReconnectDelayMs())) {
            return;
        }
        lastMqttConnectAttemptMs = now;

        try {
            closeMqttClient();
            mqttClient = new MqttClient(
                    mqttProperties.getBrokerUrl(),
                    mqttProperties.getClientId() + "-esp32cam-auth",
                    new MemoryPersistence()
            );
            mqttClient.setCallback(new Esp32CamMqttCallback());
            mqttClient.connect(buildConnectOptions());
            subscribeTopics();
            log.info("[ESP32CAM] MQTT connected: {}", mqttProperties.getBrokerUrl());
        } catch (MqttException exception) {
            log.warn("[ESP32CAM] MQTT connect failed: {}", exception.getMessage());
        }
    }

    private void subscribeTopics() throws MqttException {
        if (mqttClient == null || !mqttClient.isConnected()) {
            return;
        }
        mqttClient.subscribe(TOPIC_FACE_UPLOAD, mqttProperties.getQos());
        mqttClient.subscribe(TOPIC_RFID_UPLOAD, mqttProperties.getQos());
        mqttClient.subscribe(TOPIC_SEAT_SELECT, mqttProperties.getQos());
    }

    private MqttConnectOptions buildConnectOptions() {
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(mqttProperties.isCleanSession());
        options.setAutomaticReconnect(mqttProperties.isAutomaticReconnect());
        options.setConnectionTimeout(mqttProperties.getConnectionTimeoutSeconds());
        options.setKeepAliveInterval(mqttProperties.getKeepAliveSeconds());
        if (mqttProperties.getUsername() != null && !mqttProperties.getUsername().isBlank()) {
            options.setUserName(mqttProperties.getUsername());
        }
        if (mqttProperties.getPassword() != null && !mqttProperties.getPassword().isBlank()) {
            options.setPassword(mqttProperties.getPassword().toCharArray());
        }
        return options;
    }

    private synchronized void closeMqttClient() {
        if (mqttClient == null) {
            return;
        }
        try {
            if (mqttClient.isConnected()) {
                mqttClient.disconnect();
            }
            mqttClient.close();
        } catch (MqttException exception) {
            log.debug("[ESP32CAM] MQTT close failed: {}", exception.getMessage());
        } finally {
            mqttClient = null;
        }
    }

    private IotUser findUserByRecognizedName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String value = name.trim();
        return iotUserService.getOne(new LambdaQueryWrapper<IotUser>()
                .eq(IotUser::getFullName, value)
                .last("LIMIT 1"), false);
    }

    private IotUser findUserByRfidUid(String normalizedUid) {
        if (normalizedUid == null || normalizedUid.isBlank()) {
            return null;
        }
        return iotUserService.list().stream()
                .filter(user -> normalizedUid.equals(normalizeRfidUid(user.getRfidUid())))
                .findFirst()
                .orElse(null);
    }

    private IotSeat findSeatByCode(String seatCode) {
        if (seatCode == null || seatCode.isBlank()) {
            return null;
        }
        String normalized = normalizeSeatCode(seatCode);
        return iotSeatService.list().stream()
                .filter(seat -> normalized.equals(normalizeSeatCode(seat.getSeatCode()))
                        || normalized.equals(normalizeSeatCode(seat.getSeatName()))
                        || normalized.equals(String.valueOf(seat.getId())))
                .findFirst()
                .orElse(null);
    }

    private String normalizeSeatCode(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim()
                .toLowerCase(Locale.ROOT)
                .replace("seat", "")
                .replace("-", "")
                .replace("_", "")
                .replace(" ", "")
                .replace("座位", "");
        if (normalized.matches("\\d+")) {
            return String.format(Locale.ROOT, "%02d", Integer.parseInt(normalized));
        }
        return normalized;
    }

    private String generateAuthToken(Long userId) {
        String token = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        long expireMs = System.currentTimeMillis() + (long) authTokenTtlSeconds * 1000;
        authTokenCache.put(token, new AuthTokenEntry(userId, expireMs));
        return token;
    }

    private void cleanExpiredTokens() {
        long now = System.currentTimeMillis();
        authTokenCache.entrySet().removeIf(entry -> now > entry.getValue().expireTimeMs);
    }

    private Esp32CamAuthResponse base(String method, String clientId) {
        Esp32CamAuthResponse response = new Esp32CamAuthResponse();
        response.setMethod(method);
        response.setClientId(defaultClientId(clientId));
        response.setCameraStatus("processing");
        response.setFlowState("processing");
        response.setAuthResult("standby");
        response.setStatusText("Auth processing");
        return response;
    }

    private Esp32CamAuthResponse failed(String method, String clientId, String reason) {
        Esp32CamAuthResponse response = base(method, clientId);
        markFailed(response, reason);
        return response;
    }

    private void markFailed(Esp32CamAuthResponse response, String reason) {
        response.setSuccess(false);
        response.setReason(reason);
        response.setCameraStatus("failed");
        response.setFlowState("error");
        response.setAuthResult("denied");
        response.setStatusText(reason);
    }

    private String buildAuthPayload(Esp32CamAuthResponse response) {
        return jsonText(json -> {
            json.put("success", response.isSuccess());
            if (response.isSuccess()) {
                json.put("user", nullSafe(response.getUserName()));
                json.put("userId", response.getUserId());
                json.put("authToken", nullSafe(response.getAuthToken()));
                json.put("ttlSeconds", authTokenTtlSeconds);
                json.put("rfidUid", nullSafe(response.getRfidUid()));
            } else {
                json.put("reason", nullSafe(response.getReason()));
            }
        });
    }

    private String buildSeatPayload(Esp32CamAuthResponse response) {
        return jsonText(json -> {
            json.put("success", response.isSuccess());
            json.put("seatMsg", response.isSuccess() ? "Seat selected" : nullSafe(response.getReason()));
        });
    }

    private String jsonText(JsonWriter writer) {
        try {
            ObjectNode json = objectMapper.createObjectNode();
            writer.write(json);
            return objectMapper.writeValueAsString(json);
        } catch (Exception exception) {
            return "{}";
        }
    }

    private BigDecimal decimalFrom(JsonNode json, String... fields) {
        for (String field : fields) {
            JsonNode node = json.path(field);
            if (node.isNumber()) {
                return BigDecimal.valueOf(node.asDouble()).setScale(2, RoundingMode.HALF_UP);
            }
            if (node.isTextual() && !node.asText().isBlank()) {
                try {
                    return new BigDecimal(node.asText()).setScale(2, RoundingMode.HALF_UP);
                } catch (NumberFormatException ignored) {
                    // Try the next field.
                }
            }
        }
        return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    }

    private String cleanBase64(String imageBase64) {
        String value = imageBase64.trim();
        int comma = value.indexOf(',');
        if (value.startsWith("data:") && comma >= 0) {
            value = value.substring(comma + 1);
        }
        return value.replaceAll("\\s+", "");
    }

    private String normalizeRfidUid(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim()
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^0-9A-F]", "");
        return extractRfidUidFromReaderFrame(normalized);
    }

    private String extractRfidUidFromReaderFrame(String normalizedHex) {
        if (normalizedHex == null || normalizedHex.isBlank()) {
            return "";
        }

        int byteCount = normalizedHex.length() / 2;
        if (normalizedHex.length() % 2 == 0
                && byteCount >= 11
                && normalizedHex.startsWith("04")
                && normalizedHex.endsWith("55")) {
            int start = (8 - 1) * 2;
            int end = 11 * 2;
            return normalizedHex.substring(start, end);
        }

        return normalizedHex;
    }

    private String defaultClientId(String clientId) {
        return clientId == null || clientId.isBlank() ? "unknown" : clientId.trim();
    }

    private String firstText(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first.trim();
        }
        return second == null ? "" : second.trim();
    }

    private String nullSafe(String value) {
        return value == null ? "" : value;
    }

    private String trimTrailingSlash(String value) {
        if (value == null || value.isBlank()) {
            return "http://127.0.0.1:5000";
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private interface JsonWriter {
        void write(ObjectNode json);
    }

    private static class AuthTokenEntry {
        final Long userId;
        final long expireTimeMs;

        AuthTokenEntry(Long userId, long expireTimeMs) {
            this.userId = userId;
            this.expireTimeMs = expireTimeMs;
        }
    }

    private static class FaceRecognitionResult {
        boolean faceFound;
        int count;
        String bestName = "";
        BigDecimal bestScore = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        List<String> names = new ArrayList<>();
    }

    private class Esp32CamMqttCallback implements MqttCallbackExtended {
        @Override
        public void connectComplete(boolean reconnect, String serverURI) {
            if (reconnect) {
                try {
                    subscribeTopics();
                } catch (MqttException exception) {
                    log.warn("[ESP32CAM] MQTT resubscribe failed: {}", exception.getMessage());
                }
            }
        }

        @Override
        public void connectionLost(Throwable cause) {
            log.warn("[ESP32CAM] MQTT connection lost: {}", cause == null ? "unknown" : cause.getMessage());
        }

        @Override
        public void messageArrived(String topic, MqttMessage message) {
            handleInboundMessage(topic, new String(message.getPayload(), StandardCharsets.UTF_8));
        }

        @Override
        public void deliveryComplete(org.eclipse.paho.client.mqttv3.IMqttDeliveryToken token) {
            // No action needed.
        }
    }
}
