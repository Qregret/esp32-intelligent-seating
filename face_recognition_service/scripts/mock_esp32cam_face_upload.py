import argparse
import base64
import json
from pathlib import Path
from typing import Optional

import requests


DEFAULT_IMAGE = Path(__file__).resolve().parents[1] / "unknow_face" / "a.jpg"


def build_payload(image_path: Path, client_id: str, fallback_user: Optional[str]) -> dict:
    # ESP32 must send imageBase64 and clientId. fallbackUserName is for local tests only.
    payload = {
        "imageBase64": base64.b64encode(image_path.read_bytes()).decode("ascii"),
        "clientId": client_id,
    }
    if fallback_user:
        payload["fallbackUserName"] = fallback_user
    return payload


def main() -> None:
    parser = argparse.ArgumentParser(description="Simulate an ESP32-S3-CAM face upload.")
    parser.add_argument("--url", default="http://127.0.0.1:8080/api/esp32cam/face-auth")
    parser.add_argument("--image", default=str(DEFAULT_IMAGE))
    parser.add_argument("--client-id", default="esp32s3cam-local-test")
    parser.add_argument("--fallback-user", default="")
    args = parser.parse_args()

    image_path = Path(args.image)
    if not image_path.exists():
        raise SystemExit(f"Image not found: {image_path}")

    payload = build_payload(image_path, args.client_id, args.fallback_user or None)
    response = requests.post(args.url, json=payload, timeout=30)
    print(f"POST {args.url}")
    print(f"status={response.status_code}")
    try:
        print(json.dumps(response.json(), ensure_ascii=False, indent=2))
    except ValueError:
        print(response.text)


if __name__ == "__main__":
    main()
