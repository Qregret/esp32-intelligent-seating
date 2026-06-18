import argparse
import base64
import json
from pathlib import Path
import requests


DEFAULT_IMAGE = Path(__file__).resolve().parents[2] / "face_recognition_service" / "known_faces" / "sample.jpg"


def build_payload(image_path: Path, client_id: str) -> dict:
    # ESP32 must send imageBase64 and clientId. The uploaded filename is not used for identity.
    return {
        "imageBase64": base64.b64encode(image_path.read_bytes()).decode("ascii"),
        "clientId": client_id,
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="Simulate an ESP32-S3-CAM face upload.")
    parser.add_argument("--url", default="http://127.0.0.1:8080/api/esp32cam/face-auth")
    parser.add_argument("--image", default=str(DEFAULT_IMAGE))
    parser.add_argument("--client-id", default="esp32s3cam-local-test")
    args = parser.parse_args()

    image_path = Path(args.image)
    if not image_path.exists():
        raise SystemExit(f"Image not found: {image_path}")

    payload = build_payload(image_path, args.client_id)
    response = requests.post(args.url, json=payload, timeout=30)
    print(f"POST {args.url}")
    print(f"status={response.status_code}")
    try:
        print(json.dumps(response.json(), ensure_ascii=False, indent=2))
    except ValueError:
        print(response.text)


if __name__ == "__main__":
    main()
