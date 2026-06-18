# ESP32-S3-CAM face auth integration

## Run order

1. Start the Python face service:

```powershell
cd face_recognition_service
python facklink.py
```

2. Start the Spring Boot backend on port `8080`.
3. Start the Vite frontend.

The backend calls the microservice at:

```text
POST http://127.0.0.1:5000/verify
multipart/form-data field: file=<JPEG>
```

The Python service returns:

```json
{
  "face_found": true,
  "names": ["陈以安"],
  "count": 1,
  "best_name": "陈以安",
  "best_score": 92.35,
  "threshold": 70.0
}
```

For production matching, the recognized name must match:

```text
iot_users.full_name
```

So each registered file under `known_faces` should be named with the database user name, such as `示例用户.jpg`.
The uploaded ESP32 image filename is ignored; only the matched known-face filename is used as the recognized name.

## ESP32 must send this data

MQTT topic:

```text
face/upload
```

Payload option A, recommended JSON:

```json
{
  "imageBase64": "<JPEG bytes encoded as raw Base64>",
  "clientId": "esp32s3cam-01"
}
```

Payload option B, also accepted:

```text
<JPEG bytes encoded as raw Base64>
```

Notes for ESP32 firmware:

- `imageBase64` is required.
- Send JPEG bytes only, Base64 encoded.
- Do not include `data:image/jpeg;base64,`.
- `clientId` is required in JSON mode and should identify the device.
- Do not send a user name from ESP32. The backend gets the user name from face recognition plus `iot_users.full_name`.

Backend publishes the result to:

```text
face/result
```

Success payload:

```json
{
  "success": true,
  "user": "示例用户",
  "userId": 8,
  "authToken": "short-lived-token",
  "ttlSeconds": 120
}
```

Failure payload:

```json
{
  "success": false,
  "reason": "Face not found"
}
```

## Seat selection after auth

MQTT topic:

```text
seat/select
```

Payload:

```json
{
  "seat": "Seat-02",
  "authToken": "the-token-from-face-result",
  "clientId": "esp32s3cam-01"
}
```

The token expires after `app.esp32cam.auth-token-ttl-seconds`, default `120` seconds.

## RFID optional path

MQTT topic:

```text
rfid/upload
```

Payload:

```json
{
  "uid": "9FE42955",
  "clientId": "esp32s3cam-01"
}
```

The reader active-report frame is longer than the real card UID. The backend follows `mainV1.lua` and extracts bytes 8-11 from a full frame, so all of these are accepted and normalized to `9FE42955`:

```text
9FE42955
040D023004EA789FE42955
04 0D 02 30 04 EA 78 9F E4 29 55
```

This normalized short UID is matched against `iot_users.rfid_uid`. The local demo user `示例用户` is bound to `00112233`.

Backend publishes the result to:

```text
rfid/result
```

Success payload:

```json
{
  "success": true,
  "user": "示例用户",
  "userId": 8,
  "authToken": "short-lived-token",
  "ttlSeconds": 120,
  "rfidUid": "9FE42955"
}
```

## Local fake test

The frontend now has an upload button in the auth panel. It sends a browser-selected image to:

```text
POST /api/esp32cam/face-auth-file
multipart/form-data:
  file=<JPEG>
  clientId=web-face-test
```

The uploaded browser filename is ignored, just like the real ESP32 upload.

You can also use the script:

```powershell
cd backend
python scripts\mock_esp32cam_face_upload.py
```
