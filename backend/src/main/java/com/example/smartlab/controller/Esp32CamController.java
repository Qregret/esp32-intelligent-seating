package com.example.smartlab.controller;

import com.example.smartlab.dto.Esp32CamAuthResponse;
import com.example.smartlab.dto.Esp32CamFaceAuthRequest;
import com.example.smartlab.dto.Esp32CamRfidAuthRequest;
import com.example.smartlab.dto.Esp32CamSeatSelectRequest;
import com.example.smartlab.service.Esp32CamAuthService;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/esp32cam")
@RequiredArgsConstructor
public class Esp32CamController {

    private final Esp32CamAuthService esp32CamAuthService;

    @PostMapping("/face-auth")
    public Esp32CamAuthResponse faceAuth(@RequestBody Esp32CamFaceAuthRequest request) {
        return esp32CamAuthService.authenticateFace(
                request.getImageBase64(),
                request.getClientId(),
                false);
    }

    @PostMapping(value = "/face-auth-file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Esp32CamAuthResponse faceAuthFile(@RequestPart("file") MultipartFile file,
                                             @RequestParam(defaultValue = "web-face-test") String clientId)
            throws IOException {
        return esp32CamAuthService.authenticateFaceBytes(file.getBytes(), clientId, false);
    }

    @PostMapping("/rfid-auth")
    public Esp32CamAuthResponse rfidAuth(@RequestBody Esp32CamRfidAuthRequest request) {
        return esp32CamAuthService.authenticateRfid(request.getUid(), request.getClientId(), false);
    }

    @PostMapping("/seat-select")
    public Esp32CamAuthResponse seatSelect(@RequestBody Esp32CamSeatSelectRequest request) {
        return esp32CamAuthService.selectSeat(request.getSeat(), request.getAuthToken(), request.getClientId(), false);
    }
}
