"""
标镜 OCR 服务（可选组件）。

契约与后端 HttpOcrProvider 对齐：
  POST /recognize  {"image": "<base64>", "filename": "a.jpg"}
  → {"fields": [{"fieldKey","fieldLabel","fieldValue","unit","confidence",
                 "bboxX","bboxY","bboxW","bboxH"}], "warning": "可选提示"}

为什么必须有 bbox 与 confidence：
  没有坐标就没法在原图上指出证据位置；没有置信度就没法区分
  「识别不清」与「确实不合规」。低置信度字段后端会转成「需核实」，不会当结论。

识别策略：
  1) 用 PaddleOCR 拿到逐行文本 + 坐标 + 行置信度；
  2) 把整页文本按行拼起来，用正则抽出标签字段；
  3) 每个字段取命中行的坐标作为证据框，置信度取该行置信度。
  这是规则抽取，不是大模型判案：抽不出来的字段就留空，由人工补录。
"""
import base64
import io
import os
import re
from typing import Any, Dict, List, Optional, Tuple

from fastapi import FastAPI
from fastapi.responses import JSONResponse
from pydantic import BaseModel

app = FastAPI(title="biaojing-ocr", version="0.1.0")

_engine = None


def engine():
    """延迟加载，避免 import 阶段就把模型塞进内存。"""
    global _engine
    if _engine is None:
        from paddleocr import PaddleOCR  # 只有真正调用时才要求安装
        _engine = PaddleOCR(use_angle_cls=True, lang="ch", show_log=False)
    return _engine


class OcrRequest(BaseModel):
    image: str
    filename: Optional[str] = "label.jpg"


def lines_of(image_bytes: bytes) -> List[Tuple[str, float, List[int]]]:
    """返回 [(文本, 置信度, [x, y, w, h])]，按 y 从上到下排序。"""
    import numpy as np
    from PIL import Image

    img = Image.open(io.BytesIO(image_bytes)).convert("RGB")
    arr = np.array(img)
    result = engine().ocr(arr, cls=True)
    out: List[Tuple[str, float, List[int]]] = []
    for page in result or []:
        for item in page or []:
            box, (text, score) = item[0], item[1]
            xs = [p[0] for p in box]
            ys = [p[1] for p in box]
            x, y = int(min(xs)), int(min(ys))
            w, h = int(max(xs) - x), int(max(ys) - y)
            out.append((str(text), float(score), [x, y, w, h]))
    out.sort(key=lambda t: (t[2][1], t[2][0]))
    return out


FIELD_SPECS = [
    # fieldKey, 中文名, 正则（作用于整页文本）, 单位
    ("food_name", "食品名称", r"(?:产品名称|食品名称|品名)[：:\s]*([^\s，,。;；]{2,24})", None),
    ("net_content", "净含量", r"净含量[：:\s]*([0-9.]+\s*(?:g|kg|克|千克|mL|ml|毫升|L|升))", None),
    ("ingredient_text", "配料表", r"配料[：:]\s*(.+?)(?=生产者|生产商|制造商|生产许可证|贮存|执行标准|生产日期|$)", None),
    ("manufacturer", "生产者", r"(?:生产者|生产商|制造商)[：:\s]*([^\s，,。;；]{2,30}公司)", None),
    ("sc_code", "生产许可证编号", r"(SC\d{14})", None),
    ("storage_condition", "贮存条件", r"贮存条件[：:\s]*([^\s，,。;；]{2,20})", None),
    ("standard_no", "执行标准", r"(?:执行标准|产品标准号)[：:\s]*((?:GB|GB/T|SB/T|QB/T|NY/T|DBS)\s?[\d.\-]+)", None),
    ("production_date", "生产日期", r"生产日期[：:\s]*(\d{4}[-年/]\d{1,2}[-月/]\d{1,2}日?)", None),
    ("shelf_life_end", "保质期到期日", r"(?:保质期到期日|到期日)[：:\s]*(\d{4}[-年/]\d{1,2}[-月/]\d{1,2}日?)", None),
    ("energy", "能量", r"能量[：:\s]*([0-9.]+)\s*(kJ|千焦|kcal|千卡)", "kJ"),
    ("protein", "蛋白质", r"蛋白质[：:\s]*([0-9.]+)\s*(g|克)", "g"),
    ("fat", "脂肪", r"脂肪[：:\s]*([0-9.]+)\s*(g|克)", "g"),
    ("carbohydrate", "碳水化合物", r"碳水化合物[：:\s]*([0-9.]+)\s*(g|克)", "g"),
    ("sodium", "钠", r"钠[：:\s]*([0-9.]+)\s*(mg|毫克)", "mg"),
    ("sugar", "糖", r"(?<!总)糖[：:\s]*([0-9.]+)\s*(g|克)", "g"),
    ("saturated_fat", "饱和脂肪", r"饱和脂肪(?:酸)?[：:\s]*([0-9.]+)\s*(g|克)", "g"),
]


def extract(lines: List[Tuple[str, float, List[int]]]) -> Dict[str, Any]:
    joined = "\n".join(t for t, _, _ in lines)
    flat = re.sub(r"\s+", " ", joined)
    fields: List[Dict[str, Any]] = []
    for key, label, pattern, unit in FIELD_SPECS:
        m = re.search(pattern, flat)
        if not m:
            continue
        value = (m.group(1) or "").strip()
        if not value:
            continue
        # 用命中的文字反查行，拿到坐标与置信度
        anchor = value[:6]
        box, conf = None, 0.6
        for text, score, b in lines:
            if anchor and anchor[:4] in text:
                box, conf = b, score
                break
        item = {
            "fieldKey": key,
            "fieldLabel": label,
            "fieldValue": value,
            "confidence": round(conf, 4),
        }
        if unit:
            item["unit"] = unit
        if box:
            item["bboxX"], item["bboxY"], item["bboxW"], item["bboxH"] = box
        fields.append(item)
    return {"fields": fields, "warning": "识别结果需人工确认后再核对"}


@app.get("/health")
def health() -> Dict[str, Any]:
    return {"status": "ok", "engine": "paddleocr" if _engine else "not-loaded"}


@app.post("/recognize")
async def recognize(req: OcrRequest):
    try:
        raw = base64.b64decode(req.image, validate=False)
    except Exception:
        return JSONResponse(status_code=400, content={"message": "image 不是合法 base64"})
    try:
        lines = lines_of(raw)
    except Exception as exc:  # 模型/依赖缺失时给出可操作的信息
        return JSONResponse(status_code=503,
                            content={"message": f"OCR 引擎不可用: {exc}"})
    if not lines:
        return JSONResponse(status_code=422, content={"message": "没有识别到文字"})
    payload = extract(lines)
    if not payload["fields"]:
        return JSONResponse(status_code=422,
                            content={"message": "识别到文字但没抽到结构化字段，请人工录入"})
    return payload


if __name__ == "__main__":
    import uvicorn
    uvicorn.run(app, host="0.0.0.0", port=int(os.getenv("PORT", "8866")))
