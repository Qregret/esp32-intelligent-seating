import os
import cv2
import numpy as np
import face_recognition

# 自动获取当前脚本的绝对路径，100%匹配到known_faces文件夹
BASE_DIR = os.path.dirname(os.path.abspath(__file__))
KNOWN_FACES_DIR = os.path.join(BASE_DIR, "known_faces")

# 下面的配置保持不变
TOLERANCE = 0.45
FRAME_RESIZE = 0.25
CAMERA_INDEX = 0

def load_known_faces(known_dir):
    known_encodings = []
    known_names = []

    if not os.path.exists(known_dir):
        raise FileNotFoundError(f"找不到目录: {known_dir}")

    for filename in os.listdir(known_dir):
        filepath = os.path.join(known_dir, filename)

        if not os.path.isfile(filepath):
            continue

        name, ext = os.path.splitext(filename)
        if ext.lower() not in [".jpg", ".jpeg", ".png"]:
            continue

        image = face_recognition.load_image_file(filepath)
        encodings = face_recognition.face_encodings(image)

        if len(encodings) == 0:
            print(f"[跳过] {filename}：没有检测到人脸")
            continue

        if len(encodings) > 1:
            print(f"[警告] {filename}：检测到多张人脸，只使用第一张")

        known_encodings.append(encodings[0])
        known_names.append(name)
        print(f"[已加载] {name}")

    if len(known_encodings) == 0:
        raise RuntimeError("没有成功加载任何已知人脸，请检查 known_faces 里的图片")

    return known_encodings, known_names


def main():
    print("正在加载已知人脸...")
    known_encodings, known_names = load_known_faces(KNOWN_FACES_DIR)
    print(f"已加载 {len(known_names)} 个身份")

    cap = cv2.VideoCapture(CAMERA_INDEX)
    if not cap.isOpened():
        raise RuntimeError("摄像头打开失败，请检查 CAMERA_INDEX 或摄像头权限")

    print("摄像头已打开，按 Q 退出")

    while True:
        ret, frame = cap.read()
        if not ret:
            print("读取摄像头画面失败")
            break

        # OpenCV 读取是 BGR，face_recognition 需要 RGB
        small_frame = cv2.resize(frame, (0, 0), fx=FRAME_RESIZE, fy=FRAME_RESIZE)
        rgb_small_frame = cv2.cvtColor(small_frame, cv2.COLOR_BGR2RGB)

        # 检测人脸位置和特征
        face_locations = face_recognition.face_locations(rgb_small_frame)
        face_encodings = face_recognition.face_encodings(rgb_small_frame, face_locations)

        face_names = []

        for face_encoding in face_encodings:
            name = "Unknown"

            # 计算当前人脸与已知人脸的距离
            face_distances = face_recognition.face_distance(known_encodings, face_encoding)
            best_match_index = np.argmin(face_distances)

            if face_distances[best_match_index] < TOLERANCE:
                name = known_names[best_match_index]

            face_names.append(name)

        # 画框和名字
        for (top, right, bottom, left), name in zip(face_locations, face_names):
            # 由于前面缩小了图像，这里要放大回原尺寸
            top = int(top / FRAME_RESIZE)
            right = int(right / FRAME_RESIZE)
            bottom = int(bottom / FRAME_RESIZE)
            left = int(left / FRAME_RESIZE)

            color = (0, 255, 0) if name != "Unknown" else (0, 0, 255)

            cv2.rectangle(frame, (left, top), (right, bottom), color, 2)
            cv2.rectangle(frame, (left, bottom - 35), (right, bottom), color, cv2.FILLED)
            cv2.putText(
                frame,
                name,
                (left + 6, bottom - 8),
                cv2.FONT_HERSHEY_SIMPLEX,
                0.8,
                (255, 255, 255),
                2
            )

        cv2.imshow("Face Recognition", frame)

        key = cv2.waitKey(1) & 0xFF
        if key == ord("q"):
            break

    cap.release()
    cv2.destroyAllWindows()


if __name__ == "__main__":
    main()