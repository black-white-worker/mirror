# 标镜 OCR 服务镜像
# 说明：paddlepaddle 体积大（约 900MB 安装后），构建慢是正常的。
#      2C4G 服务器建议构建时临时加 swap，或先在本地构建再 push 到镜像仓库。
FROM python:3.11-slim

ENV PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    TZ=Asia/Shanghai

WORKDIR /app

# paddle 运行需要 libgomp / libgl；slim 镜像里没有
RUN apt-get update && apt-get install -y --no-install-recommends \
        libgomp1 libgl1 libglib2.0-0 curl \
    && rm -rf /var/lib/apt/lists/*

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY app.py .

EXPOSE 8866
HEALTHCHECK --interval=30s --timeout=5s --retries=5 \
    CMD curl -fsS http://127.0.0.1:8866/health || exit 1

CMD ["uvicorn", "app:app", "--host", "0.0.0.0", "--port", "8866"]
