# 标镜 OCR 服务

可选组件。主流程不依赖它：默认 `OCR_PROVIDER=stub`，后端用示例数据演示；
接真实识别时把这一个服务拉起来，后端切 `OCR_PROVIDER=http`。

## 为什么单独一个服务

* PaddleOCR 依赖 paddlepaddle，装完接近 900MB，塞进 Spring Boot 镜像会让后端镜像膨胀十倍。
* 2C4G 服务器上 OCR 是内存大头，单独一个容器才能单独限内存、单独停。
* 接口只有两个（`/health`、`/recognize`），换模型（PaddleOCR / 云厂商 / 自训）不影响后端。

## 接口契约

```
POST /recognize
{"image": "<base64>", "filename": "label.jpg"}

200 →
{"fields": [
  {"fieldKey": "energy", "fieldLabel": "能量", "fieldValue": "2100", "unit": "kJ",
   "confidence": 0.93, "bboxX": 120, "bboxY": 640, "bboxW": 300, "bboxH": 48}
], "warning": "识别结果需人工确认后再核对"}
```

`bbox` 与 `confidence` 是硬要求：没有坐标就指不出证据位置，没有置信度就分不清
「识别不清」和「确实不合规」。后端对 `confidence < app.check.confidence-threshold`
（默认 0.85）的字段一律判为「需核实」。

## 本地跑（不建镜像）

```powershell
cd S:\food\ocr-service
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
$env:PORT=8866; python app.py
```

然后把后端切过去：

```powershell
$env:OCR_PROVIDER="http"; $env:OCR_ENDPOINT="http://127.0.0.1:8866"
```

## 容器里跑

```bash
docker compose --profile ocr up -d ocr
```

服务器 2C4G 上构建 paddle 镜像容易 OOM，建议先在本地 build 再 `docker save` / 推镜像仓库。

## 已知边界

* 只做**规则抽取**（正则 + 行坐标），不做语义推断，抽不到的字段留空让人补。
* 营养成分表的行列关系靠文本顺序，遇到竖排/表格跨行会漏抽。
* 没有做图片预处理（透视矫正、去反光），拍歪的照片识别率会明显下降。
