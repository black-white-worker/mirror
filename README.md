# 标镜 · 预包装食品标签一致性与换版迁移工作台

核对仪器，不是法官。系统只做三件事：把标签变成结构化字段、按规则库逐条给出**带证据的四状态结论**、把 2011/2025 两版差异和整改结果记成台账。任何结论都标注"仅辅助核对，不构成合规认定"。

---

## 一、当前进度（1.1 识别管线 + 服务器产物部署）

| 模块 | 状态 |
| --- | --- |
| 后端 90+ 类（引擎 / 服务 / 控制器 / 存储 / OCR 抽象 / 识别管线 / 导出台账矩阵） | 编译通过 |
| 单元/接口测试 113 条（24 个测试类，见 3.5 对照表） | 全部通过（`mvn test`） |
| 前端 6 个页面 + 请求层 | `npm run build` 通过；报告/规则/会话改为“卡片总览 → 抽屉看细节” |
| 账号与登录态（Redis token + label 归属隔离） | 已接入；本地默认 `admin/admin123`，服务器使用 `.env` 中的随机初始密码 |
| 核对会话（按账号组织、快照不随重算变化） | `check_session` 表 + Redis 缓存，会话列表/详情/跳报告已跑通 |
| 规则新增/修改（版本化 + 绑定切换） | `/api/rules` 新增、`PUT /api/rules/{code}` 生成新版本；规则详情卡片可编辑 |
| 抽屉与滚动可用性 | 页面动画不再保留 transform，抽屉 append-to-body；清单落库入口与下载联动已跑通 |
| 图片识别管线（EXIF / 四点矫正 / 坐标反算 / 云-本地-预置-手动降级 / 三层落库） | 真实 HTTP 与阿里云 `cloud:aliyun` 均已跑通；服务端识别链包含 `cloud:aliyun` + `preset` |
| 规则 19 条（2025 生效）/ 条款要点 10 条 / 台账 6 行 | 启动自动导入，本机与服务器 MySQL 均已跑通 |
| 全链路冒烟 `scripts/smoke.ps1` | 15 组检查通过，连跑结果一致 |
| Excel 导出（报告 / 整改清单 / 批量矩阵） | 三份 xlsx 字节头校验通过（POI 5.3.0） |
| OCR 服务骨架 `ocr-service/` | 契约与后端对齐，`docker compose --profile ocr config` 通过 |
| 服务器产物部署（只上传 jar + dist，服务器只 COPY） | 已部署到 `101.201.208.223`；前端 8083，后端 127.0.0.1:8084 |

本地已真实跑通：建库建表 → 种子导入 → 文本/图片建标签 → 透视矫正与坐标回原图 → 三层落库 → 核对 → 轨迹 → 条款要点 → 整改模拟 → 确认保存/局部重算 → 换版 diff → 整改清单落库与勾选 → 批量矩阵 → 三份 Excel → 台账过渡期 → 沙箱发布/回滚 → CSV 导出。

---

## 二、目录结构

```
S:\food
├─ backend
│  ├─ pom.xml                       Spring Boot 3.3.5 / JDK 17 / MyBatis-Plus 3.5.7
│  ├─ Dockerfile                    本地/源码多阶段构建，服务器不需要装 JDK
│  ├─ Dockerfile.artifact           服务器产物模式：只 COPY app.jar
│  └─ src/main
│     ├─ java/com/biaojing
│     │  ├─ common/                 Result 统一响应、异常处理、跨域、JudgeSettings
│     │  ├─ enums/CheckStatus       契约一：四状态
│     │  ├─ engine/                 契约二：条件树 AST + 求值器 + 单位归一
│     │  │  └─ strategy/            NRV、ENERGY 两个固定策略
│     │  ├─ domain/entity           9 张业务表实体
│     │  ├─ domain/dto/Dtos         契约三：所有出入参（record 嵌套）
│     │  ├─ mapper/                 MyBatis-Plus Mapper
│     │  ├─ ocr/                    OcrProvider 抽象 + Stub + HTTP 两种实现
│     │  ├─ recognition/            EXIF/矫正/压缩、坐标反算、OCR 降级链、阿里云适配、结构化、三层落库
│     │  ├─ storage/                StorageService 抽象 + Local + MinIO
│     │  ├─ service/                核对、规则、条款、沙箱、换版、台账、矩阵、导出、种子
│     │  └─ controller/             10 个 REST 控制器（含账号、会话）
│     └─ resources
│        ├─ application.yml         全部配置键外置为 ${ENV:默认值}
│        ├─ db/schema.sql           业务表 DDL（幂等，无 DROP）
│        ├─ db/reset.sql            清库脚本（只在本地手动用）
│        └─ rules/                  sample-rules.json / -extra.json / labels / clauses
├─ ocr-service                     可选 OCR 服务（FastAPI + PaddleOCR，独立镜像）
├─ frontend
│  ├─ package.json / vite.config.ts / nginx.conf / Dockerfile
│  ├─ Dockerfile.dist               服务器产物模式：只 COPY dist
│  └─ src
│     ├─ api/                      http.ts 统一解包 + index.ts 接口清单
│     ├─ views/                    Check / Report / RuleLab / Matrix / Ledger / 其他
│     ├─ components/TraceTree.vue  递归渲染求值轨迹
│     └─ styles/main.css
├─ deploy
│  └─ server/redeploy.sh            服务器端重建：build COPY 镜像 + 健康检查
├─ scripts
│  ├─ deploy.ps1                    本机构建 jar/dist、打包上传、触发服务器部署
│  └─ smoke.ps1                     全链路冒烟
├─ deploy.cmd                       一键部署入口：cd S:\food; .\deploy.cmd
├─ docker-compose.yml               本地/源码 compose
├─ docker-compose.server.yml        服务器产物 compose（含 bj-redis，接入 infra-shared）
└─ docs/                            交付说明、识别管线、一键部署
```

---

## 三、本地跑起来（已在本机验证）

本地中间件不另起容器，直接用机器上已有的 MySQL 9.6 服务（3306）。容器只用于服务器部署。

### 1. 数据库（一次性）

已创建：库 `biaojing`、应用账号 `biaojing/biaojing`（只授该库权限，不用 root 跑业务）。

重建时：

```sql
DROP DATABASE IF EXISTS `biaojing`;
CREATE DATABASE `biaojing` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'biaojing'@'%' IDENTIFIED BY 'biaojing';
GRANT ALL PRIVILEGES ON `biaojing`.* TO 'biaojing'@'%';
FLUSH PRIVILEGES;
```

建表不用手动执行：应用启动时跑 `db/schema.sql`（幂等、不含 DROP）。要推倒重建用 `db/reset.sql` + `db/schema.sql`。

### 2. Redis（一次性，登录态与会话缓存）

```powershell
docker run -d --name bj-redis -p 6379:6379 redis:7.4-alpine --save '' --appendonly no
docker exec bj-redis redis-cli ping   # 期望 PONG
```

用 db3，不落盘：登录 token 和会话缓存都可以重建，不需要持久化。连接串在 `application.yml` 的 `spring.data.redis`，默认 `localhost:6379/db3`。

### 3. 后端

```powershell
cd S:\food
.\local.cmd backend
```

`local.cmd backend` 会自动使用 `B:\Java\jdk-21` 和项目约定的 Maven，再执行 `spring-boot:run`，不需要每次手写 `JAVA_HOME` 和完整 Maven 路径。默认连 `localhost:3306/biaojing`（账号 biaojing/biaojing）。要换库只改环境变量 `DB_URL` / `DB_USERNAME` / `DB_PASSWORD`，不改代码。

### 4. 前端

```powershell
cd S:\food
.\local.cmd dev
```

`dev` 会打开后端和前端两个源码窗口；如果 8084 已经有后端在跑，只打开前端。前端地址 `http://127.0.0.1:5173`，`/api` 代理到 `127.0.0.1:8084`。

也可以手动启动前端：

```powershell
cd S:\food\frontend
npm run dev
```

dev server 绑 `0.0.0.0`：Vite 默认只绑 `::1`，用 `127.0.0.1` 访问会被系统拒绝。

第一次打开会跳登录页。本地默认账号 **admin / admin123**（`DataBootstrap` 首次启动自动建，可用 `AUTH_DEFAULT_USERNAME` / `AUTH_DEFAULT_PASSWORD` 覆盖）。服务器不要套用这个默认值；首次部署前要在 `/opt/apps/biaojing/.env` 写入随机初始密码，`docker-compose.server.yml` 已改为缺少该变量时直接拒绝启动。token 存 localStorage、7 天有效；Redis 没起时登录接口会返回 503，先按上面第 2 步启动 `bj-redis`。

### 5. 冒烟（每次改完跑一遍）

```powershell
pwsh -NoProfile -File S:\food\scripts\smoke.ps1
```

按真实调用顺序走 15 组检查：元信息 → 种子标签 → 文本建标签 → 核对统计自洽 → 轨迹可解释 → 整改模拟 → 换版 diff → 台账过渡期 → 沙箱发布/回滚 → CSV BOM → 条款库 → 低置信度转需核实 → 三份 xlsx → 整改清单落库与勾选 → 批量矩阵 → 图片上传与 OCR。脚本可重复执行，连跑结果一致。

### 6. 单测（改引擎或服务必跑）

```powershell
cd S:\food\backend
& "B:\Maven\apache-maven-3.9.14\bin\mvn.cmd" test
```

共 24 个测试类、113 条用例，按"功能 ↔ 测试类"一一对应，不做无意义的覆盖率凑数：

| 功能 | 测试类 | 条数 | 守住什么 |
| --- | --- | --- | --- |
| 条件树判定引擎 | `engine/EngineContractTest` | 15 | 四状态、版本翻转、缺字段分叉、320mg vs 0.32g、量纲不一致降级、NOT+正则、OR、嵌套、kcal 反算、坏 JSON 降级 |
| 文本字段抽取 | `engine/TextFieldParserTest` | 8 | 整段标签拆字段、日期归一、保质期换算、饱和脂肪不被脂肪吞、糖不误认、强调用语 |
| 单位归一 | `engine/UnitConverterTest` | 6 | 质量/体积/能量归一、大小写与空格容错、未知单位返回 null |
| 条款索引与跨版本借用 | `service/ClauseIndexTest`、`service/ClauseServiceTest` | 3 + 3 | 基础标准号+版本+条款号不串标准、跨版本 fallback、缺失条款报 404 |
| 核对主链路 | `service/CheckServiceTest` | 7 | 统计自洽、低置信度不进不一致、报告落库、条款证据挂接 |
| 标签与字段 | `service/LabelServiceTest` | 8 | 建标签、字段覆盖人工修正、重建字段不重复、报告版本隔离 |
| 规则库 | `service/RuleServiceTest` | 5 | 版本查询、启停、规则解释、规则不存在报错 |
| 规则沙箱 | `service/SandboxServiceTest` | 7 | 草稿不写正式结论、只对翻转出 diff、发布新增版本、重复发布拒绝、回滚只切绑定 |
| 换版清单 | `service/MigrationServiceTest` | 5 | 按规则编号对齐新增/废止/翻转、清单落库保留已勾完成、未知项 404 |
| 批量矩阵 | `service/MatrixServiceTest` | 2 | 规则列与状态列等长、汇总计数与行一致 |
| Excel 导出 | `service/ExportServiceTest` | 3 | 三份 xlsx 字节头、表头与数据行、POI 单元格格式 |
| 过渡期台账 | `service/LedgerServiceTest` | 8 | 禁售日/到期日计算、四口径包装状态、空日期不误判 |
| OCR 客户端 | `ocr/HttpOcrProviderTest` | 5 | 正常字段解析、bbox 两种形态、空响应/坏响应降级 502 |
| 阿里云 OCR 映射 | `recognition/AliyunOcrClientTest` | 3 | `prism_wordsInfo` 文字/四点框、prob 0-100→0-1、缺坐标拒绝 |
| 坐标变换 | `recognition/ImageTransformTest` | 5 | 缩放/透视/裁剪/压缩反算顺序、四点映射、退化矩阵 |
| 图像预处理 | `recognition/ImageProcessorTest` | 3 | 透视矫正、中心点回算、空白灰图拒绝 |
| 识别结构化 | `recognition/LabelStructurerTest` | 2 | 行聚类、字段抽取、证据框 |
| 识别编排 | `recognition/RecognitionServiceTest` | 2 | 三层落库、质量失败跳过 OCR |
| 识别降级链 | `recognition/OcrChainTest` | 3 | 云失败降级、全禁用返回 NONE、尝试记录 |
| 人工修正局部重算 | `service/FieldRecheckTest` | 3 | 只重算依赖规则、嵌套条件字段解析 |
| 本地存储 | `storage/LocalStorageServiceTest` | 4 | 按月分目录、扩展名小写、缺文件 404、`../` 路径穿越拦截 |
| 接口响应契约 | `controller/ClauseControllerTest` | 2 | `{code,message,data}` 包裹、业务异常转 code=404 |

端到端不放在 JUnit 里（要真库真端口），由 `scripts/smoke.ps1` 的 15 组检查承担；两者分工：单测守逻辑分支，冒烟守接口串联。

### 7. 本地开发与本地 Docker 部署

日常写代码用源码模式，入口是 `local.cmd dev` 或 `local.cmd backend`；只有验证容器化部署时才用默认的 `local.cmd`。

```powershell
cd S:\food

.\local.cmd dev             # 源码模式：后端 8084 + 前端 5173 两个窗口
.\local.cmd backend         # 只启动后端源码窗口
.\local.cmd                 # Docker 模式：构建并启动 backend/frontend 容器
.\local.cmd -ForceBuild     # 强制重建 backend/frontend 镜像
.\local.cmd -SkipBuild      # 不构建，直接启动已有镜像
.\local.cmd status          # 查看容器状态和后端健康
.\local.cmd logs            # 跟踪 backend + frontend 日志
.\local.cmd down            # 停止并删除容器，保留 data/upload 和数据库
.\local.cmd clean           # 停止、删除本地应用镜像和 target/dist
.\local.cmd infra           # 只检查本机 MySQL 3306
```

源码模式直接使用本机 MySQL 3306，不需要 Docker；`dev` 会在 8084 已被占用时跳过后端启动，避免开第二个 Spring Boot。Docker 模式首次运行会自动从 `.env.example` 生成 `.env.local`，并把 `DB_URL` 的 `localhost` 改成 `host.docker.internal`，让容器访问宿主机 MySQL。`.env.local` 已加入 `.gitignore`，不要提交。

启动后前端 `http://127.0.0.1:8083`，后端健康 `http://127.0.0.1:8084/api/meta`。`clean` 不会删除 `data/upload`、数据库或 `.env.local`；需要推倒数据库时按第 3.1 节手动重建。

如果 8083/8084 已经被 IDE 里的 Spring Boot 或 Vite 占用，Docker 模式会直接报端口冲突，不会强杀进程；先停掉对应开发进程再运行。

---

## 四、三个冻结的契约

改这三样之前先想清楚，会同时波及前端、沙箱 diff、导出、答辩演示。

**1. 四状态（`enums/CheckStatus`）**

| 枚举 | 含义 | 触发条件 |
| --- | --- | --- |
| PASSED | 已通过 | 条件树求值为 TRUE |
| MISMATCH | 不一致 | 求值为 FALSE，可定位到原图证据 |
| NEED_VERIFY | 需核实 | UNKNOWN 且原因不是缺字段（解析失败、量纲不一致、策略未实现） |
| INSUFFICIENT | 信息不足 | UNKNOWN 且原因是 MISSING（字段没标或没识别出来） |

`CheckStatus.of()` 同时认英文枚举名和中文标签，未知输入降级为 INSUFFICIENT，不抛异常。

**2. 条件树（`engine/ConditionNode`）**

```json
{"type":"GROUP","op":"NOT","children":[
  {"type":"CONDITION","op":"REGEX","field":"ingredient_text","value":"(零添加|不添加)"}
]}
```

- `type`：GROUP（AND/OR/NOT）| CONDITION | STRATEGY
- `op`：EXISTS / EMPTY / EQ / NE / GT / GE / LT / LE / BETWEEN / CONTAINS / NOT_CONTAINS / REGEX
- STRATEGY 走代码实现（NRV、ENERGY），JSON 只声明用哪个

语义要点：OR 组没有真、但有未知 → UNKNOWN；AND 组有假 → FALSE 优先；NOT 的输入未知则输出未知（不做"非未知"的乐观推断）。

**3. 出入参（`domain/dto/Dtos.java`）**

所有接口的请求/响应都是这一个文件里的嵌套 record，前端 `api/index.ts` 一一对应。加接口先加 record，不允许在 controller 里临时拼 Map。

---

## 五、接口清单（前缀 `/api`）

| 分组 | 接口 |
| --- | --- |
| 账号 | `POST /auth/login`、`GET /auth/me`、`POST /auth/logout`（除 `/auth/login`、`/files/**` 外全部要 Bearer token） |
| 会话 | `GET /sessions`、`POST /sessions`（version + 可选 labelId）、`GET /sessions/{id}` |
| 标签 | `POST /labels`、`POST /labels/image`、`GET /labels`、`GET /labels/{id}`、`GET /labels/{id}/fields`、`PUT /labels/{id}/fields/{fieldKey}` |
| 识别 | `POST /recognition`（multipart：file + productName/category/skuCode/captureNote）、`GET /labels/{id}/image`、`POST /labels/{id}/fields/{fieldKey}/correct`、`GET /recognition/metrics`、`GET /recognition/samples` |
| 核对 | `POST /labels/{id}/check?version=`、`GET /labels/{id}/report?version=`、`POST /labels/{id}/rectify?version=`、`GET /labels/{id}/export?version=`(CSV)、`GET /labels/{id}/export.xlsx`、`GET /labels/statuses` |
| 规则 | `GET /rules?version=`、`GET /rules/{ruleCode}/versions`、`POST /rules/{id}/toggle?enabled=`、`GET /rules/{ruleCode}/explain?labelId=&version=` |
| 条款 | `GET /clauses?version=`、`GET /clauses/{standardCode}/{version}/{clauseNo}` |
| 沙箱 | `POST /sandbox/run`、`POST /sandbox/{runId}/publish`、`POST /sandbox/rollback?ruleCode=&version=` |
| 换版 | `GET /migration/diff?labelId=&from=&to=`、`POST /migration/plan`、`GET /migration/items`、`POST /migration/items/{id}/done`、`GET /migration/export.xlsx` |
| 矩阵 | `GET /matrix?version=`、`POST /matrix/batch-check`、`GET /matrix/export.xlsx` |
| 台账 | `GET /ledger`、`POST /ledger/transition` |
| 媒体 | `POST /files`、`GET /files/{month}/{name}`、`POST /ocr/recognize`、`GET /meta` |

响应统一 `{code, message, data}`，`code=0` 为成功。

---

## 六、配置全部外置

`application.yml` 里没有硬编码值，全部形如 `${DB_URL:默认值}`。上线只动 `.env`：

```
DB_URL / DB_USERNAME / DB_PASSWORD / DB_POOL_MAX
STORAGE_TYPE=local|minio + MINIO_* 
OCR_PROVIDER=stub|http + OCR_ENDPOINT
CLOUD_OCR_PROVIDER=http|aliyun
CLOUD_OCR_ENDPOINT / CLOUD_OCR_API_KEY / CLOUD_OCR_TIMEOUT_MS（provider=http）
ALIYUN_OCR_ACCESS_KEY_ID / ALIYUN_OCR_ACCESS_KEY_SECRET / ALIYUN_OCR_REGION_ID（provider=aliyun）
RECOGNITION_MAX_BYTES / RECOGNITION_CACHE / RECOGNITION_PRESET / RECOGNITION_LOCAL / RECOGNITION_CLOUD
CONFIDENCE_THRESHOLD=0.85
IMPLEMENT_DATE=2027-03-16
REDIS_HOST / REDIS_PORT / REDIS_DATABASE / REDIS_PASSWORD
AUTH_TOKEN_TTL_DAYS=7 / AUTH_DEFAULT_USERNAME / AUTH_DEFAULT_PASSWORD
SESSION_CACHE_MINUTES=30
UPLOAD_MAX_FILE=20MB
APP_SEED=true
```

服务器端口规划（避开现有 8080/8081/8082/8123/8899/9010/9011）：

- 前端 `0.0.0.0:8083`
- 后端 `127.0.0.1:8084`（不直接对外，前端 Nginx 容器反代）
- OCR 服务（将来）内部 `8866`

本地与服务器的差异只在环境变量：

| 项目 | 本地源码 | 本地 Docker | 服务器 |
| --- | --- | --- | --- |
| 配置文件 | `.env.local` | `.env.local` | `/opt/apps/biaojing/.env` |
| MySQL | `localhost:3306` | `host.docker.internal:3306` | `infra-mysql:3306`，网络 `infra-shared` |
| Redis | `localhost:6379/db3` | `bj-redis` | `bj-redis` |
| 前端 | Vite 5173 | 8083 | 8083 |
| 后端 | 8084 | 8084 | 127.0.0.1:8084 |

---

## 七、识别管线与已知边界

图片入口现在走 `POST /api/recognition` 一条链路：校验 → EXIF 转正 → 原图落盘 → 长边 2000 处理副本 → 四点定位与透视矫正 → 裁剪压缩 → 云/本地/预置降级识别 → 结构化 → 坐标反算回原图 → 图片层、字段层、原始层三层落库。详细设计与验收对照见 `docs/识别管线交付说明.md`。

1. **默认不是实时云识别**：`app.recognition.cloud-enabled=false`、`local-enabled=false`、`preset-enabled=true`。没有云凭据时响应一定带 `dataSource=PRESET`、`degraded=true` 和“预置结果”提示，页面不伪装成实时识别。接云 OCR 时按厂商切换 `CLOUD_OCR_PROVIDER`：通用 HTTP 网关用 `http` 配 `CLOUD_OCR_ENDPOINT/CLOUD_OCR_API_KEY`；阿里云用 `aliyun` 配 `ALIYUN_OCR_ACCESS_KEY_ID/SECRET`，由 `AliyunOcrClient` 调 `RecognizeGeneral`，上层不改。
2. **坐标只认原图**：缩放、透视矩阵、裁剪偏移、压缩系数合成一个 `ImageTransform`，入库前统一反算；前端只按 `originalWidth/Height` 叠框，不做二次换算。
3. **人工修正只重算依赖规则**：`POST /labels/{id}/fields/{fieldKey}/correct` 用条件树字段名精确匹配，不再全量重跑；未命中任何规则返回 0，不假装成功。
4. **整改模拟仍不落库**：`POST /rectify` 只在内存里算“改完会怎样”；确认改法才走 `correct` 或 `PUT` 落库。
5. **糖没有 NRV**：返回“需核实”，是刻意边界，答辩可讲“不硬凑结论”。
6. **置信度已接进判定链路**：字段置信度低于 `CONFIDENCE_THRESHOLD`，该字段参与的规则一律抬到“需核实”，理由标 `LOW_CONFIDENCE`，不会混进“不一致”。
7. **账号是轻量自建体系**：用户名 + BCrypt 密码，登录态放 Redis（7 天），标签按 `owner_id` 隔离；不引入 Spring Security 全家桶，也不做角色/团队/审批。Redis 只存 token 与会话缓存，掉电可重建。
8. **条款库是要点摘录，不是标准原文**：`clauses.json` 里 10 条都是自写摘要、`sourceUrl` 留空，界面与报告均标“要点摘录”。正式对外前必须换成核对过的条款文本或购买标准授权。
9. **未做**：手写体识别、多标签拼接、多语言、包装设计生成、“识别即判定”、多用户/权限、化妆品与药品扩域、GB 2760 全量添加剂判定、ERP/设计工具对接、装饰性大屏。

---

## 八、本轮真机验证中发现并修掉的问题

这些都是跑起来才暴露的，不是纸面设计问题：

1. **`schema.sql` 会清库**：原来是 `DROP TABLE IF EXISTS` + `CREATE DATABASE`，一旦接到启动时执行就是每次重启清空数据。已拆成幂等的 `schema.sql`（`CREATE TABLE IF NOT EXISTS`、无 DROP）和破坏性的 `reset.sql`。
2. **沙箱发布后同版本规则翻倍**：新版本绑 2025 时旧版本绑定没停，一条规则出两个结论、报告条数从 9 变 10。现在发布前把同规则同版本的旧绑定置 `DISABLED`，实测发布前后都是 9。
3. **回滚会误伤其他版本**：原来用 `rule.enabled` 一刀切，一条规则同时绑 2011/2025 时会把另一版一起关掉。改成只切绑定表的 `status`，回滚 v2 后 2025 版结论仍与种子一致。
4. **沙箱基线依赖"先核对过"**：原来 before 取 `check_result`，没核对过的标签一律显示"新增影响"。改成优先实时执行当前生效版本，没有生效版本才回落到历史结论。
5. **整改模拟会改数据**：`rectify` 原来直接 `updateField` 并覆盖 `check_result`，点一次"模拟"就把标签改了、报告也变了。现在全程内存态。
6. **规则实验室按字符串筛版本**：用 `rule.standard_version`（形如 `"2011,2025"`）过滤，共享规则在两版都查不到。改成走绑定表查询。
7. **条款要点串标准**：条款按 `版本|条款号` 建索引，结果 GB 7718 的 4.2 被 GB 28050 的 4.2 覆盖，报告里"配料表递减"会显示成"NRV 折算"。现在按 `基础标准号+版本+条款号` 建索引，跨版本借用时文本前明确标注来源版本。
8. **没写声称也算"信息不足"**：`BJ-CLM-002` 直接对 `emphasis_claim` 跑正则，标签没写声称时字段缺失 → AND 组 UNKNOWN → 需核实。补了 `EXISTS` 守卫，没声称就不适用、直接通过。
9. **导航第四项被折叠**：加了"批量矩阵"后 Element Plus 把"换版台账"收进 `…`，实际是横向菜单的 ellipsis 行为。设 `:ellipsis="false"` 并在窄屏隐藏副标题。

另外两处工程性修正：Vite 默认只绑 `::1` 导致 `127.0.0.1` 访问被拒（已设 `host: true`）；`CheckStatus.of()` 现在同时认中文标签，前端回传"不一致"不会静默降级。

---

## 九、v0.2 信息架构（2026-12-13 重构）

目标：每个页面只回答一个问题，细节收进抽屉，避免“一屏塞满”。

| 页面 | 现在只做一件事 | 点开之后 |
| --- | --- | --- |
| 标签核对 `/check` | 上传/粘贴、看标签列表；整行可点，直接进报告 | 上传照片 → 识别结果抽屉（图片可选，不是必填） |
| 核对报告 `/report/:id` | 6 张等高卡片：证据位置、问题清单、整改模拟、换版差异、整改清单、报告与导出 | 问题抽屉（规范描述 + 整改建议 + 实际/期望 + 判定轨迹）、整改造法试算、差异/清单/导出抽屉 |
| 规则实验室 `/lab` | 去重后的规则表（搜索、版本、状态），可新增规则 | 规则详情：规则信息、条款要点、期望值说明、条件树、真实标签试算、版本历史；每张卡可编辑，保存生成新版本 |
| 核对会话 `/matrix` | 历史会话列表（谁、何时、什么版本、多少问题） | 会话详情：按标签逐行列出结论；`查看报告` 单独按钮跳报告，点行只展开规则明细 |
| 换版台账 `/ledger` | SKU × 包装状态的过渡期清单 | — |

配套的三处底层改动：`check_session` 保存整次核对快照（后续重算不覆盖历史）；报告页只显示原图、不再叠坐标框，缩略图 86×112、点开看大图；切页回到顶部并强制解开 `body` 滚动锁，避免“识别完滚不动”。

---

## 十、v0.3 可用性修复（2026-12-13）

1. 标签列表去掉“报告/核对”两个按钮，整行可点进报告；重新核对统一走报告页的“重新核对”，仍会生成会话快照。
2. 规则实验室支持新增规则（v1 + 绑定）和修改规则（生成新版本、切换绑定、保留历史）；规则详情的规则信息、条款要点、期望值说明、条件树均可打开编辑。
3. 抽屉定位修复：页面入场动画曾保留 `transform`，使 `position:fixed` 的抽屉以整页为包含块，滚动后抽屉跑到屏幕外、只露一部分。现在页面只做透明度动画，抽屉 `append-to-body`、宽度 96vw，滚动锁交给 `el-drawer` 的 `lock-scroll`，关闭后 `body` 恢复 `overflow:auto`。
4. 整改清单“落库”入口：换版差异抽屉、整改清单空态、报告与导出里的清单下载都有显式按钮；未落库时点下载会先生成再导出，落库后卡片与 `13 条` 统计同步更新。

---

## 十一、服务器部署（产物模式，2026-12-13 已部署）

服务器：`101.201.208.223`；目录：`/opt/apps/biaojing`。

服务器只负责运行，不在服务器上跑 Maven / Node：

```text
本机：
  mvn package            -> backend/target/biaojing.jar
  npm run build          -> frontend/dist

上传：
  jar + dist + Dockerfile.artifact + Dockerfile.dist + compose + redeploy.sh

服务器：
  docker compose build backend frontend   只 COPY，不编译源码
  docker compose up -d backend frontend
```

### 1. 本机一键部署

```powershell
cd S:\food
.\deploy.cmd
```

默认参数：

```text
Server      = 101.201.208.223
RemoteUser  = root
RemoteDir   = /opt/apps/biaojing
前端         = 0.0.0.0:8083
后端         = 127.0.0.1:8084
```

常用参数：

```powershell
.\deploy.cmd -SkipBuild      # 复用已有 jar 和 dist，只上传并重建
.\deploy.cmd -RunTests       # 部署前跑后端全量测试
.\deploy.cmd -SkipUpload     # 不上传，用服务器已有产物重建
.\deploy.cmd -Server 1.2.3.4 -RemoteDir /opt/apps/biaojing
```

### 2. 服务器 `.env` 与共享 MySQL

服务器 `.env` 独立维护，不能把本机 `.env.local` 直接上传。当前约定：

```dotenv
DB_URL=jdbc:mysql://infra-mysql:3306/biaojing?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false
DB_USERNAME=biaojing
DB_PASSWORD=<服务器随机密码>
AUTH_DEFAULT_PASSWORD=<服务器随机初始密码>
REDIS_DATABASE=3
STORAGE_TYPE=local
CLOUD_OCR_PROVIDER=aliyun
RECOGNITION_CLOUD=true
ALIYUN_OCR_ACCESS_KEY_ID=<AK>
ALIYUN_OCR_ACCESS_KEY_SECRET=<SK>
```

`infra-mysql` 是 `/opt/apps/infra` 下的共享 MySQL 8.4，`videonest` 和标镜共用实例，但标镜使用独立库 `biaojing` 和独立账号 `biaojing@%`。标镜后端加入外部网络 `infra-shared`，直接用容器名连接，不能写 `localhost` 或 `host.docker.internal`。

管理员初始密码不写进仓库，可在服务器查看：

```bash
ssh root@101.201.208.223 "grep '^AUTH_DEFAULT_PASSWORD=' /opt/apps/biaojing/.env"
```

### 3. 访问与安全组

```text
http://101.201.208.223:8083/
```

必须在阿里云 ECS 安全组入方向放行：

```text
协议：TCP
端口：8083/8083
授权对象：0.0.0.0/0（或固定演示 IP/32）
```

服务器本机 `curl http://127.0.0.1:8083/` 返回 200、外网 502，优先检查安全组和云防火墙，不要先怀疑应用。当前这轮公网 502 已定位为安全组未放行 8083，应用和容器本身正常。

### 4. 资源边界

服务器是 2 核 1.87 GB，当前各服务实测大约：

```text
bj-backend     270–280 MB / 768 MB
bj-frontend      2–3 MB / 64 MB
bj-redis         4–5 MB / 64 MB

vn-backend     330 MB / 640 MB
vn-rabbitmq     90 MB / 192 MB
vn-frontend      6 MB / 64 MB

infra-mysql    246 MB / 288 MB   ← 已接近上限
infra-minio    130 MB / 192 MB
infra-postgres  19 MB / 128 MB
infra-redis      9 MB / 96 MB
```

标镜 + videonest 同时运行时，系统可用内存只剩约 300 MB，Swap 已使用约 245 MB。当前可以低并发演示，但不适合同时压测、批量 OCR 或大批量图片核对；要长期稳定双项目，建议升到 2 核 4 GB，或给标镜独立 MySQL。

### 5. 回滚

每次服务器重建前会把当前镜像打成：

```text
biaojing-backend:previous
biaojing-frontend:previous
```

后端健康检查失败时，服务器脚本会打印回滚命令。手动回滚：

```bash
cd /opt/apps/biaojing
docker tag biaojing-backend:previous biaojing-backend:latest
docker compose -f docker-compose.server.yml --env-file .env up -d --no-deps backend
```

更完整的首次准备、参数和安全组说明见 `docs/一键部署.md`。

---

## 十二、技术栈清单

**后端**
Java 17（源码级别，本机运行 JDK 21）· Spring Boot 3.3.5（Web MVC / Validation / Test）· MyBatis-Plus 3.5.7 · Jackson（条件树 JSON）· Lombok · Apache POI 5.3.0（xlsx）· spring-security-crypto（BCrypt）· Maven 3.9.14

**数据与中间件**
MySQL 9.6（本地）/ MySQL 8.4（服务器共享实例 `infra-mysql`）· utf8mb4，库 `biaojing` · Redis 7.4（db3，只存登录 token 与会话缓存，不持久化）· HikariCP 连接池 · 可选 MinIO（对象存储实现，当前用本地磁盘）

**图像与识别**
OpenCV 4.9（四点透视矫正）· metadata-extractor 2.19（EXIF 方向）· 阿里云 OCR SDK 3.1.3（RecognizeGeneral，可选）· 自研 OCR 抽象（云 / 本地 HTTP / 预置 / 手动四级降级）· 可选 Python FastAPI + PaddleOCR 微服务（`ocr-service/`）

**前端**
Vue 3.4（`<script setup>` + TypeScript 5.5）· Vite 5.4 · Element Plus 2.8 + `@element-plus/icons-vue` · Vue Router 4（路由守卫、登录态）· Axios 1.7（统一解包、token 注入、401 处理）· ECharts 5.5（已装依赖）· 自研 CSS 设计变量与卡片/抽屉布局（无额外 UI 框架）

**工程与部署**
Docker / Docker Compose（本地源码构建 + 服务器产物模式）· 服务器只上传 `biaojing.jar` 与 `dist`，由 `Dockerfile.artifact` / `Dockerfile.dist` 直接 COPY · Nginx（静态资源与反向代理）· PowerShell 冒烟与部署脚本 · JUnit 5 + Mockito（24 个测试类）· 本地开发：后端 8084 / 前端 5173 / Redis 6379 / MySQL 3306
