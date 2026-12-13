# =====================================================================
# 标镜 本地冒烟脚本：按真实调用顺序走一遍主链路
# 用法：pwsh -File S:\food\scripts\smoke.ps1
#       前提：后端已在 8084 启动，数据库已建库（见 README 第三节）
# 说明：只做读取和"可回收"的写入；沙箱发布会新增一个规则版本，不影响历史版本。
# =====================================================================
param(
    [string]$Base = "http://127.0.0.1:8084/api",
    [string]$Version = "2025",
    [string]$Username = "admin",
    [string]$Password = "admin123"
)

$ErrorActionPreference = "Stop"
$script:failed = 0

# 除登录与图片下载外，接口都要 Bearer token（与前端同一套账号）
$loginJson = @{ username = $Username; password = $Password } | ConvertTo-Json -Compress
$login = Invoke-RestMethod -Uri "$Base/auth/login" -Method Post `
    -ContentType "application/json; charset=utf-8" -Body ([Text.Encoding]::UTF8.GetBytes($loginJson))
if ($login.code -ne 0) { throw "登录失败：$($login.message)（Redis 是否已启动？）" }
$Auth = @{ Authorization = "Bearer $($login.data.token)" }

function Show-Step([string]$title) {
    Write-Host ""
    Write-Host "=== $title ===" -ForegroundColor Cyan
}

function Invoke-Api {
    param([string]$Method, [string]$Path, $Body, [string]$ContentType = "application/json; charset=utf-8")
    $uri = "$Base$Path"
    $args = @{ Method = $Method; Uri = $uri; TimeoutSec = 60; Headers = $Auth }
    if ($null -ne $Body) {
        if ($Body -is [byte[]]) {
            $args.Body = $Body
            $args.ContentType = $ContentType
        } else {
            $json = if ($Body -is [string]) { $Body } else { $Body | ConvertTo-Json -Depth 12 -Compress }
            $args.Body = [Text.Encoding]::UTF8.GetBytes($json)
            $args.ContentType = $ContentType
        }
    }
    $resp = Invoke-RestMethod @args
    if ($resp.code -ne 0) {
        throw "接口返回失败 code=$($resp.code) message=$($resp.message) path=$Path"
    }
    return $resp.data
}

function Check([string]$name, [bool]$ok, [string]$detail) {
    if ($ok) {
        Write-Host ("  [OK]   {0}  {1}" -f $name, $detail) -ForegroundColor Green
    } else {
        Write-Host ("  [FAIL] {0}  {1}" -f $name, $detail) -ForegroundColor Red
        $script:failed++
    }
}

# ---------------------------------------------------------------- 0. 元信息
Show-Step "0. /meta"
$meta = Invoke-Api GET "/meta"
Check "版本列表" ($meta.versions -contains "2011" -and $meta.versions -contains "2025") ($meta.versions -join ",")
Check "四状态口径" ($meta.statusLabels.Count -eq 4) ($meta.statusLabels -join " / ")
Check "OCR 来源可见" ($meta.ocr -eq "stub") "provider=$($meta.ocr)（stub 时前端必须提示来源）"
Check "识别管线来源可见" (@($meta.recognition) -contains "preset") "recognition=$($meta.recognition -join ',')"

# ---------------------------------------------------------------- 1. 标签列表
Show-Step "1. 标签列表"
$labels = Invoke-Api GET "/labels"
Check "种子标签已导入" ($labels.Count -ge 3) ("共 " + $labels.Count + " 个")
$labels | Select-Object id, labelNo, productName, category, source |
    Format-Table -AutoSize | Out-String | Write-Host
$target = $labels | Where-Object { $_.labelNo -eq "L-001" } | Select-Object -First 1
if (-not $target) { throw "找不到 L-001，种子数据可能被清空" }

# ---------------------------------------------------------------- 2. 串味检查：创建文本标签
Show-Step "2. 粘贴文字建标签（TextFieldParser）"
$rawText = "冒烟桃酥 净含量：180g 配料：小麦粉、白砂糖、植物油、鸡蛋、零添加防腐剂 生产日期：2027-03-01 保质期：6个月 营养成分表：能量 2050kJ 蛋白质 6.0g 脂肪 23.0g 碳水化合物 61.0g 钠 300mg"
$created = Invoke-Api POST "/labels" @{
    labelNo      = "L-SMOKE-" + (Get-Date -Format "HHmmss")
    productName  = "冒烟桃酥"
    category     = "糕点"
    skuCode      = "SKU-SMOKE-001"
    netContent   = "180g"
    source       = "TEXT"
    rawText      = $rawText
}
$smokeFields = Invoke-Api GET "/labels/$($created.id)/fields"
Check "文本解析出字段" ($smokeFields.Count -ge 5) ("$($smokeFields.Count) 个字段：" + (($smokeFields | Select-Object -First 6 | ForEach-Object { $_.fieldKey }) -join ","))

# ---------------------------------------------------------------- 3. 核对
Show-Step "3. 核对（$Version 版）"
$report = Invoke-Api POST "/labels/$($target.id)/check?version=$Version"
Check "四项统计自洽" (($report.passed + $report.mismatch + $report.needVerify + $report.insufficient) -eq $report.total) `
    "总数=$($report.total) 通过=$($report.passed) 不一致=$($report.mismatch) 需核实=$($report.needVerify) 信息不足=$($report.insufficient)"
Check "不一致能被看见" ($report.mismatch -gt 0) "命中 $($report.mismatch) 条"
$report.issues | Select-Object -First 6 ruleCode, statusLabel, clauseNo, actualValue, expectedValue |
    Format-Table -AutoSize | Out-String | Write-Host

# ---------------------------------------------------------------- 4. 轨迹可解释
Show-Step "4. 单条规则轨迹"
$explain = Invoke-Api GET "/rules/BJ-NUT-001/explain?labelId=$($target.id)&version=$Version"
$rootState = $explain.trace.state
Check "轨迹根节点有真值" ($rootState -in @("TRUE", "FALSE", "UNKNOWN")) `
    "根节点=$rootState 结论=$($explain.status) 子节点=$(@($explain.trace.children).Count)"
Write-Host ("  说明：" + $explain.message)

# ---------------------------------------------------------------- 5. 整改模拟
Show-Step "5. 整改模拟（删掉零添加用语）"
$rect = Invoke-Api POST "/labels/$($target.id)/rectify?version=$Version" @{
    fieldKey = "ingredient_text"
    value    = "小麦粉、白砂糖、植物油、鸡蛋、食用盐、食品添加剂（碳酸氢钠）"
}
Check "已解决数 > 0" ($rect.solved.Count -gt 0) "solved=$($rect.solved.Count) remaining=$($rect.remaining.Count) added=$($rect.added.Count)"
Check "一致性结论有值" ($rect.consistent -is [bool]) "consistent=$($rect.consistent)"

# ---------------------------------------------------------------- 6. 换版 diff
Show-Step "6. 2011 → 2025 换版差异"
$diff = Invoke-Api GET "/migration/diff?labelId=$($target.id)&from=2011&to=2025"
Check "diff 有变化项" (($diff.added + $diff.removed + $diff.changed) -gt 0) `
    "added=$($diff.added) removed=$($diff.removed) changed=$($diff.changed)"
$diff.items | Select-Object -First 5 ruleCode, changeType, beforeStatus, afterStatus |
    Format-Table -AutoSize | Out-String | Write-Host

# ---------------------------------------------------------------- 7. 台账
Show-Step "7. 换版台账"
$ledger = Invoke-Api GET "/ledger"
Check "台账行数 >= 3" ($ledger.Count -ge 3) ("共 " + $ledger.Count + " 行")
$ledger | Select-Object -First 3 skuCode, packagingVersion, stockQty, transition |
    Format-Table -AutoSize | Out-String | Write-Host

$trans = Invoke-Api POST "/ledger/transition" @{
    productionDate   = "2027-03-01"
    shelfLifeDays    = 180
    forbiddenWording = $true
}
Check "过渡期判定有结论" (-not [string]::IsNullOrWhiteSpace($trans.conclusion)) `
    "$($trans.conclusion)｜停售日=$($trans.stopSaleDate)｜到期日=$($trans.expiryDate)"
Check "到期日不为空（禁售也要能算包材报废窗口）" (-not [string]::IsNullOrWhiteSpace($trans.expiryDate)) "到期日=$($trans.expiryDate)"

# ---------------------------------------------------------------- 8. 沙箱
Show-Step "8. 规则沙箱：先试跑，再发布"
$draft = @{
    ruleCode       = "BJ-NUT-001"
    ruleName       = "营养标签强制标示项齐全（冒烟：去掉糖的必标要求）"
    standardCode   = "GB 28050-2025"
    standardVersion = "2025"
    clauseNo       = "4.1"
    checkType      = "COMBINE"
    severity       = "ERROR"
    actionLevel    = "MUST_FIX"
    expectedDesc   = "能量、蛋白质、脂肪、碳水、钠、饱和脂肪共 6 项（故意不含糖）"
    humanText      = '沙箱试跑用，不污染正式规则；相对线上版本少了「糖」，应能看出影响'
    condition      = @{
        type     = "GROUP"
        op       = "AND"
        note     = "1+5"
        children = @(
            @{ type = "CONDITION"; op = "EXISTS"; field = "energy" },
            @{ type = "CONDITION"; op = "EXISTS"; field = "protein" },
            @{ type = "CONDITION"; op = "EXISTS"; field = "fat" },
            @{ type = "CONDITION"; op = "EXISTS"; field = "carbohydrate" },
            @{ type = "CONDITION"; op = "EXISTS"; field = "sodium" },
            @{ type = "CONDITION"; op = "EXISTS"; field = "saturated_fat" }
        )
    }
}
$run = Invoke-Api POST "/sandbox/run" @{ draftJson = ($draft | ConvertTo-Json -Depth 12); standardVersion = $Version }
Check "沙箱跑到受影响的标签" ($run.affectedLabels -gt 0) "runId=$($run.runId) 受影响=$($run.affectedLabels) 新增=$($run.added) 变化=$($run.changed)"
$run.items | Select-Object -First 5 labelNo, beforeStatus, afterStatus, changeType |
    Format-Table -AutoSize | Out-String | Write-Host

$published = Invoke-Api POST "/sandbox/$($run.runId)/publish"
Check "发布生成新版本" ($published.version -ge 1) "$($published.ruleCode) v$($published.version)"

$versions = Invoke-Api GET "/rules/BJ-NUT-001/versions"
Check "旧版本仍在（可回滚）" ($versions.Count -ge 2) ("共 " + $versions.Count + " 个版本")

# 回归点：发布后同一标准版本只能有一条生效绑定，否则一条规则出两个结论
$rulesNow = Invoke-Api GET "/rules?version=$Version"
$nut = @($rulesNow | Where-Object { $_.ruleCode -eq "BJ-NUT-001" })
$wantBinding = ("{0}:ENABLED" -f $Version)
$activeNut = @($nut | Where-Object { $_.bindings -contains $wantBinding })
Check "同版本只留一条生效规则" ($activeNut.Count -eq 1) `
    ("BJ-NUT-001 绑定情况：" + (($nut | ForEach-Object { "v$($_.version)=[" + ($_.bindings -join ",") + "]" }) -join "  "))

$reportAfter = Invoke-Api POST "/labels/$($target.id)/check?version=$Version"
Check "发布后规则总数不翻倍" ($reportAfter.total -eq $report.total) `
    "发布前=$($report.total) 发布后=$($reportAfter.total)"

# ---------------------------------------------------------------- 8.1 回滚
Show-Step "8.1 回滚到种子版本 v2"
$rb = Invoke-Api POST "/sandbox/rollback?ruleCode=BJ-NUT-001&version=2"
Check "回滚触碰了绑定" ($rb.affected -ge 1) "$($rb.ruleCode) 目标 v$($rb.version) 绑定 $($rb.affected) 条"
$reportRolled = Invoke-Api POST "/labels/$($target.id)/check?version=$Version"
Check "回滚后结论可复现" ($reportRolled.total -eq $report.total) "条数=$($reportRolled.total) 不一致=$($reportRolled.mismatch)"

# ---------------------------------------------------------------- 9. 导出
Show-Step "9. 导出 CSV"
$csvResp = Invoke-WebRequest -Uri "$Base/labels/$($target.id)/export?version=$Version" -Headers $Auth -TimeoutSec 60
$bytes = $csvResp.Content
if ($bytes -is [string]) { $bytes = [Text.Encoding]::UTF8.GetBytes($bytes) }
$hasBom = $bytes.Length -gt 2 -and $bytes[0] -eq 0xEF -and $bytes[1] -eq 0xBB -and $bytes[2] -eq 0xBF
Check "CSV 带 UTF-8 BOM（Excel 不乱码）" $hasBom ("字节数=" + $bytes.Length)
Invoke-WebRequest -Uri "$Base/labels/$($target.id)/export?version=$Version" -Headers $Auth -OutFile (Join-Path $env:TEMP "biaojing-report.csv") | Out-Null
Write-Host ("  已存到 " + (Join-Path $env:TEMP "biaojing-report.csv"))

# ---------------------------------------------------------------- 10. 条款库
Show-Step "10. 条款库"
$clauses = Invoke-Api GET "/clauses?version=$Version"
Check "条款已导入" ($clauses.Count -ge 8) ("共 " + $clauses.Count + " 条")
$one = Invoke-Api GET "/clauses/GB%207718-2025/$Version/4.4"
Check "按标准号+版本+条款号可取" ($one.clauseText -like "*零添加*") `
    "$($one.clauseNo) → $($one.clauseText)"

# 报告里的条款要点必须来自对应标准，不能串到别的标准同号条款
$reportClause = Invoke-Api GET "/labels/$($target.id)/report?version=$Version"
$alg = @($reportClause.issues | Where-Object { $_.ruleCode -eq "BJ-ALG-001" }) | Select-Object -First 1
if ($alg) {
    Check "条款要点与规则同标准" ($alg.clauseText -like "*零添加*") `
        "BJ-ALG-001 → $($alg.clauseText)"
}

# ---------------------------------------------------------------- 11. 低置信度接入判定
Show-Step "11. 低置信度字段转「需核实」"
$lowLabel = $labels | Where-Object { $_.labelNo -eq "L-005" } | Select-Object -First 1
if ($lowLabel) {
    $lowFields = Invoke-Api GET "/labels/$($lowLabel.id)/fields"
    $low = @($lowFields | Where-Object { $_.lowConfidence -eq $true })
    Check "存在低置信度字段" ($low.Count -ge 1) (($low | ForEach-Object { "$($_.fieldKey)=$($_.confidence)" }) -join ",")
    $lowReport = Invoke-Api POST "/labels/$($lowLabel.id)/check?version=$Version"
    Check "低置信度不进「不一致」" ($lowReport.needVerify -ge 1) `
        "需核实=$($lowReport.needVerify) 不一致=$($lowReport.mismatch)"
}

# ---------------------------------------------------------------- 12. Excel 导出
Show-Step "12. Excel 导出（三份）"
function Test-Xlsx([string]$path, [string]$name) {
    $resp = Invoke-WebRequest -Uri "$Base$path" -Headers $Auth -TimeoutSec 120
    $bytes = $resp.Content
    if ($bytes -is [string]) { $bytes = [Text.Encoding]::UTF8.GetBytes($bytes) }
    # xlsx 是 zip，头两字节必须是 PK
    $ok = $bytes.Length -gt 2000 -and $bytes[0] -eq 0x50 -and $bytes[1] -eq 0x4B
    Check $name $ok ("字节数=" + $bytes.Length)
}
Test-Xlsx "/labels/$($target.id)/export.xlsx?version=$Version" "报告 xlsx"
Test-Xlsx "/migration/export.xlsx?labelId=$($target.id)&from=2011&to=2025" "整改清单 xlsx"
Test-Xlsx "/matrix/export.xlsx?version=$Version" "矩阵 xlsx"

# ---------------------------------------------------------------- 13. 整改清单落库
Show-Step "13. 整改清单落库与勾选"
$plan = Invoke-Api POST "/migration/plan?labelId=$($target.id)&from=2011&to=2025"
Check "清单已落库" ($plan.persisted -ge 1) "persisted=$($plan.persisted) added=$($plan.added) removed=$($plan.removed) changed=$($plan.changed)"
$items = Invoke-Api GET "/migration/items?labelId=$($target.id)&from=2011&to=2025"
Check "清单可回读" ($items.Count -ge 1) ("共 " + $items.Count + " 条")
$firstItem = $items | Select-Object -First 1
Invoke-Api POST "/migration/items/$($firstItem.id)/done?done=true" | Out-Null
$items2 = Invoke-Api GET "/migration/items?labelId=$($target.id)&from=2011&to=2025"
$doneCount = @($items2 | Where-Object { $_.done -eq $true }).Count
Check "勾选状态持久化" ($doneCount -ge 1) "已完成 $doneCount / $($items2.Count)"

# ---------------------------------------------------------------- 14. 批量矩阵
Show-Step "14. 批量矩阵"
$matrix = Invoke-Api GET "/matrix?version=$Version"
$labelsNow = Invoke-Api GET "/labels"
Check "矩阵覆盖全部标签" ($matrix.rows.Count -eq $labelsNow.Count) `
    "行=$($matrix.rows.Count) 标签=$($labelsNow.Count) 列=$($matrix.ruleCodes.Count) 问题格=$($matrix.summary.issues)"
$row0 = $matrix.rows | Select-Object -First 1
Check "状态列与规则列等长" (@($row0.statuses).Count -eq $matrix.ruleCodes.Count) `
    "statuses=$(@($row0.statuses).Count) ruleCodes=$($matrix.ruleCodes.Count)"
Check "同类标签内部一致性问题可数" ($matrix.summary.internalIssues -ge 1) "内部不一致=$($matrix.summary.internalIssues)"

# ---------------------------------------------------------------- 15. 图片识别管线
Show-Step "15. 上传图片走识别管线（三层落库 + 坐标 + 修正）"
Add-Type -AssemblyName System.Drawing
$bmp = New-Object System.Drawing.Bitmap 600, 800
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.Clear([System.Drawing.Color]::FromArgb(118, 116, 112))
$g.FillRectangle([System.Drawing.Brushes]::White, 40, 50, 520, 700)
$g.DrawRectangle((New-Object System.Drawing.Pen([System.Drawing.Color]::Black, 2)), 40, 50, 520, 700)
$font = New-Object System.Drawing.Font("Microsoft YaHei", 11)
$smokeLines = @(
    "产品名称：冒烟桃酥", "净含量：200g",
    "配料：小麦粉、白砂糖、植物油、鸡蛋、食用盐、",
    "食品添加剂（碳酸氢钠）",
    "生产日期：2027-02-10  保质期：6个月",
    "致敏物质提示：含有小麦、蛋类",
    "贮存条件：阴凉干燥处",
    "营养成分表", "能量 2100kJ  蛋白质 6.5g",
    "脂肪 24.0g  碳水化合物 62.0g", "钠 320mg  饱和脂肪 9.0g"
)
for ($i = 0; $i -lt $smokeLines.Count; $i++) {
    $g.DrawString($smokeLines[$i], $font, [System.Drawing.Brushes]::Black, 60, (75 + $i * 55))
}
$g.Dispose()
$tmpImg = Join-Path $env:TEMP ("biaojing-smoke-" + (Get-Date -Format "HHmmss") + ".jpg")
$bmp.Save($tmpImg, [System.Drawing.Imaging.ImageFormat]::Jpeg)
$bmp.Dispose()

$form = @{ file = Get-Item $tmpImg }
$rec = Invoke-RestMethod -Uri "$Base/recognition?productName=SmokeCake&category=%E7%B3%95%E7%82%B9" -Method Post -Form $form -Headers $Auth -TimeoutSec 180
$d = $rec.data
Check "识别返回标签与字段" ($rec.code -eq 0 -and $null -ne $d.labelId -and @($d.fields).Count -ge 1) `
    ("labelId=" + $d.labelId + " 字段=" + @($d.fields).Count + " 来源=" + $d.dataSource)
Check "图片层含原图尺寸与变换对象" ($d.image.originalWidth -eq 600 -and $d.image.originalHeight -eq 800 -and $null -ne $d.transform.matrix) `
    ("原图=" + $d.image.originalWidth + "x" + $d.image.originalHeight + " 矫正=" + $d.image.rectified)
$firstBox = @($d.fields)[0]
Check "字段坐标已回到原图范围" ($firstBox.bboxX -ge 0 -and $firstBox.bboxY -ge 0 -and ($firstBox.bboxX + $firstBox.bboxW) -le 600) `
    ("bbox=" + $firstBox.bboxX + "," + $firstBox.bboxY + "," + $firstBox.bboxW + "x" + $firstBox.bboxH)

$layer = Invoke-RestMethod -Uri "$Base/labels/$($d.labelId)/image" -Headers $Auth -TimeoutSec 60
Check "图片层可按标签回读" ($layer.code -eq 0 -and $layer.data.fields.Count -ge 1) `
    ("回读字段=" + $layer.data.fields.Count + " 来源=" + $layer.data.dataSource)

$fixBody = @{ value = "250g"; version = "2025" } | ConvertTo-Json
$fix = Invoke-RestMethod -Uri "$Base/labels/$($d.labelId)/fields/net_content/correct" -Method Post -Headers $Auth `
    -ContentType "application/json; charset=utf-8" -Body ([Text.Encoding]::UTF8.GetBytes($fixBody)) -TimeoutSec 120
Check "人工修正只重算依赖规则" ($fix.code -eq 0 -and $fix.data.manual -eq $true) `
    ("受影响规则=" + $fix.data.affectedRules)

$metrics = Invoke-RestMethod -Uri "$Base/recognition/metrics" -Headers $Auth -TimeoutSec 60
Check "性能指标可读" ($metrics.code -eq 0 -and $metrics.data.samples -ge 1) `
    ("样本=" + $metrics.data.samples + " P50=" + $metrics.data.p50Ms + "ms")

# ---------------------------------------------------------------- 汇总
Write-Host ""
if ($script:failed -eq 0) {
    Write-Host "冒烟通过：主链路 15 组检查全部符合预期。" -ForegroundColor Green
    exit 0
} else {
    Write-Host ("冒烟有 " + $script:failed + " 项不符合预期，见上面 [FAIL]。") -ForegroundColor Red
    exit 1
}
