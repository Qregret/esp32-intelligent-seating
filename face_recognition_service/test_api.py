import requests
import os

# 1. 配置你的微服务地址
API_URL = "http://127.0.0.1:5000/verify"

# 2. 挑选一张你要测试的图片路径
# 建议直接从你的 known_faces 文件夹里挑一张现成的图片来测
IMAGE_PATH = "unknow_face/a.jpg"


def test_face_recognition():
    if not os.path.exists(IMAGE_PATH):
        print(f"错误：找不到测试图片 {IMAGE_PATH}")
        return

    # 3. 模拟文件上传
    with open(IMAGE_PATH, "rb") as f:
        files = {"file": (os.path.basename(IMAGE_PATH), f, "image/jpeg")}

        print(f"正在发送请求到: {API_URL} ...")
        try:
            response = requests.post(API_URL, files=files)

            # 4. 解析结果
            if response.status_code == 200:
                result = response.json()
                print("\n✅ 调用成功！")
                print(f"是否检测到人脸: {result['face_found']}")
                print(f"识别到的人数: {result['count']}")
                print(f"识别结果名单: {result['names']}")
            else:
                print(f"\n❌ 调用失败，状态码: {response.status_code}")
                print(f"错误详情: {response.text}")

        except Exception as e:
            print(f"\n❌ 发生异常: {e}")


if __name__ == "__main__":
    test_face_recognition()