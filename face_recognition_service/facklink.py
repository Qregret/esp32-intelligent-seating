import os
from fastapi import FastAPI, UploadFile, File
from alibabacloud_facebody20191230.client import Client
from alibabacloud_facebody20191230.models import CompareFaceAdvanceRequest
from alibabacloud_tea_openapi.models import Config
from alibabacloud_tea_util.models import RuntimeOptions

# ==========================================
# 1. 阿里云 AccessKey 配置 (部署到公开环境时请注意保密)
# ==========================================
ALIBABA_CLOUD_ACCESS_KEY_ID = os.getenv("ALIBABA_CLOUD_ACCESS_KEY_ID", "")
ALIBABA_CLOUD_ACCESS_KEY_SECRET = os.getenv("ALIBABA_CLOUD_ACCESS_KEY_SECRET", "")

if not ALIBABA_CLOUD_ACCESS_KEY_ID or not ALIBABA_CLOUD_ACCESS_KEY_SECRET:
    raise RuntimeError("Missing Alibaba Cloud face API credentials.")

# 初始化阿里云视觉客户端
config = Config(
    access_key_id=ALIBABA_CLOUD_ACCESS_KEY_ID,
    access_key_secret=ALIBABA_CLOUD_ACCESS_KEY_SECRET,
    # 人脸人体服务的接入地址
    endpoint="facebody.cn-shanghai.aliyuncs.com",
    region_id="cn-shanghai"
)
client = Client(config)

app = FastAPI(title="SmartLab Face API (Aliyun Edition)")

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
KNOWN_FACES_DIR = os.path.join(BASE_DIR, "known_faces")


@app.post("/verify")
async def verify_face(file: UploadFile = File(...)):
    # 1. 临时保存前端/Java后端传来的待比对图片
    temp_path = os.path.join(BASE_DIR, "temp_upload.jpg")
    with open(temp_path, "wb") as f:
        f.write(await file.read())

    results = []
    best_name = ""
    best_score = 0.0

    # 2. 遍历底图库进行 1:1 比对
    for filename in os.listdir(KNOWN_FACES_DIR):
        if not filename.lower().endswith(('.png', '.jpg', '.jpeg')):
            continue

        known_path = os.path.join(KNOWN_FACES_DIR, filename)
        name, _ = os.path.splitext(filename)

        # 提前定义文件对象变量，确保能在 finally 中安全关闭
        f_a = None
        f_b = None
        try:
            f_a = open(temp_path, 'rb')
            f_b = open(known_path, 'rb')

            # 【终极拼写修正】注意这里的参数名：urlaobject，中间没有下划线！
            request = CompareFaceAdvanceRequest(
                image_urlaobject=f_a,
                image_urlbobject=f_b
            )

            runtime = RuntimeOptions()
            # 发起调用 (服务器部署在阿里云时，属于内网极速通讯)
            response = client.compare_face_advance(request, runtime)

            # 解析比对置信度 (0-100分，大于70分判定为同一人)
            score = response.body.data.confidence
            print(f"[比对结果] 与 {name} 的相似度为: {score:.2f}")

            if score > best_score:
                best_score = float(score)
                best_name = name

            if score > 70.0:
                results.append(name)

        except Exception as e:
            print(f"[报错] 比对 {name} 时发生错误: {e}")
        finally:
            # 无论成功失败，必须关闭文件流，解除系统占用 (解决 Windows 报错核心)
            if f_a:
                f_a.close()
            if f_b:
                f_b.close()

    # 3. 查验完毕，清理临时文件
    if os.path.exists(temp_path):
        try:
            os.remove(temp_path)
        except Exception as e:
            print(f"清理临时文件失败: {e}")

    # 4. 返回标准 JSON 结果给 Java 后端
    return {
        "face_found": len(results) > 0,
        "names": results,
        "count": len(results),
        "best_name": best_name,
        "best_score": round(best_score, 2),
        "threshold": 70.0
    }


if __name__ == "__main__":
    import uvicorn

    # 监听 5000 端口，保持前后端接口调用地址一致
    uvicorn.run(app, host="0.0.0.0", port=5000)
