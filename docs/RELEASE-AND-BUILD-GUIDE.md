# 打包、推送与发版

[文档索引](INDEX.md) · 开始开发 · 规范

准备发版时核对两处版本号、干净工作树、构建产物与线上附件。文中命令只在明确要求发版时执行。

相关文档　[自动化测试与调试](AI-TESTING.md)

本文档记录本仓库的**本地打包**、**干净环境验收**、**Git 推送**与 **GitHub Release 自动发版**标准流程。所有参与开发的 AI 在执行发版或推送前请严格按本流程操作。

## 1　发布流程

- **自动发版工作流**：[`.github/workflows/release.yml`](../.github/workflows/release.yml)
- **校验与打包脚本**：[`.github/release.py`](../.github/release.py)
- **触发条件**：推送匹配 `v[0-9]*` 的 Git Tag（例如 `v0.5.11`）时，GitHub Actions 自动执行 `build` → `publish` 两个 Job。
- **最终产物**（3 个文件，缺一不可）：
  1. `gdynworld-<version>.jar`（核心模组）
  2. `lordera-creation-<version>.jar`（创造附属，依赖同版本核心 JAR）
  3. `SHA256SUMS.txt`（两个 JAR 的 SHA-256 校验和）
- **硬性约束**：
  - `gradle.properties` 的 `mod_version`、`creation-expansion/build.gradle` 的 `version`、以及 Git Tag（去掉前缀 `v`）**三者必须完全一致**，且格式必须满足 `\d+\.\d+\.\d+(?:\.\d+)?`（例如 `0.5.11` 或 `0.5.7.3`）。
  - **严禁关闭或跳过任何现有测试**。
  - **已发布的正式 Release 不可覆盖**：工作流会检查 `isDraft == true`，若该 Tag 已正式发布则会直接失败；修复后必须递增版本号并发布新 Tag。

## 2　本地打包

### 1　日常开发快速编译打包（不跑全套校验）

Windows PowerShell：
```powershell
# 1) 打包核心模组 -> build/libs/gdynworld-<version>.jar
.\gradlew.bat --no-daemon --console=plain jar

# 2) 打包创造附属 -> creation-expansion/build/libs/lordera-creation-<version>.jar
#    注意：creation-expansion 编译时依赖 ../build/libs/gdynworld-<version>.jar，必须先打核心 jar
.\gradlew.bat --no-daemon --console=plain -p creation-expansion jar
```

### 2　完整编译 + 全套单元测试 + 产物校验（与 CI 完全一致）

```powershell
# 1) 校验版本号一致性
python .github/release.py --check

# 2) 构建核心模组并运行全部核心测试（ApiCheck / ClientSync / Coroutine / Inherit / Model / Pack / Pinyin / Reload / ShaderInclude / UiKit）
.\gradlew.bat --no-daemon --console=plain build

# 3) 构建创造附属并运行全部附属测试（compileBuiltinRules / ideCheck / mcpCheck / syncTransactionCheck）
.\gradlew.bat --no-daemon --console=plain -p creation-expansion build

# 4) 清理旧的 build/release（若存在，release.py 的 mkdir 不带 exist_ok=True）并执行产物检验与归档
if (Test-Path build\release) { Remove-Item -Recurse -Force build\release }
python .github/release.py

# 5) 查看最终产物
Get-ChildItem build\release
```

Linux / macOS（或 CI 环境）将 `.\gradlew.bat` 换为 `./gradlew`，`python` 换为 `python3` 即可。

## 3　推送与自动发版

### Step 1：同步更新版本号
同时修改以下两处为同一新版本号（假设为 `X.Y.Z`）：
1. `gradle.properties`：`mod_version=X.Y.Z`
2. `creation-expansion/build.gradle`：`version = 'X.Y.Z'`

### Step 2：审查待提交文件并本地提交
```powershell
git status -uall -s
```
检查要点：
- **禁止提交**运行存档、日志、密钥、临时输出文件（如 `o1.txt`、`o2.txt`）、`build/`、`.gradle/`、`run/` 目录。
- **确认 CI 必需的测试源码与 fixture 已被 Git 跟踪**（根目录 `.gitignore` 对 `/test/` 采用精确白名单，不要误把新增的必跑测试忽略掉）。

确认无误后提交：
```powershell
git add <明确列出要提交的文件或目录>
git commit -m "release: vX.Y.Z <简明变更说明>"
```

### Step 3：在干净 checkout（`git worktree`）中完整验证
**强烈建议发版前必做**，防止本地存在未跟踪文件或缓存掩盖 CI 缺失源码的问题（例如曾经因 `.gitignore` 忽略 `test/` 导致本地能过、CI 失败）：

```powershell
$wt = Join-Path (Split-Path (Get-Location) -Parent) 'GdynWorld-ci-check'
if (Test-Path $wt) { git worktree remove --force $wt; if (Test-Path $wt) { Remove-Item -Recurse -Force $wt } }
git worktree add --detach $wt HEAD

Push-Location $wt
python .github/release.py --check; if ($LASTEXITCODE -ne 0) { Pop-Location; exit $LASTEXITCODE }
.\gradlew.bat --no-daemon --console=plain build; if ($LASTEXITCODE -ne 0) { Pop-Location; exit $LASTEXITCODE }
.\gradlew.bat --no-daemon --console=plain -p creation-expansion build; if ($LASTEXITCODE -ne 0) { Pop-Location; exit $LASTEXITCODE }
python .github/release.py; if ($LASTEXITCODE -ne 0) { Pop-Location; exit $LASTEXITCODE }
Get-ChildItem build\release
Pop-Location

# 验证完成后务必删除临时 worktree
git worktree remove --force $wt
```
确认输出中：
- 无 `compileClientSyncTestJava NO-SOURCE` 等测试被跳过的情况；
- `build\release` 下存在 `gdynworld-X.Y.Z.jar`、`lordera-creation-X.Y.Z.jar`、`SHA256SUMS.txt`。

### Step 4：打 Tag 并推送到 GitHub
> **网络说明（本机 Windows 环境）**：直连 GitHub 容易超时，推送和访问 GitHub API 需设置本地代理 `http://127.0.0.1:10808`（若在其他机器上无代理或端口不同，请按实际环境调整）。

```powershell
$env:HTTP_PROXY="http://127.0.0.1:10808"
$env:HTTPS_PROXY="http://127.0.0.1:10808"

git tag vX.Y.Z
git push origin main vX.Y.Z
```
如果仅推送普通开发提交（不触发发版），只执行 `git push origin main` 即可，不要打 `v*` Tag。

### Step 5：检查 GitHub Actions 与 Release 附件
推送 `vX.Y.Z` Tag 后，CI 一般需要 **3～5 分钟** 完成构建并发布。

仓库为公开仓库，即使本机未登录 `gh` CLI，也可直接通过 GitHub 公共 REST API 查询状态与附件：

```powershell
$h = @{"User-Agent"="gdynworld-ci-check"}
$p = "http://127.0.0.1:10808"

# 1) 查看最近的 Release 工作流运行状态
$runs = Invoke-RestMethod -Uri "https://api.github.com/repos/gdyn3280301-ship-it/gdynworld/actions/runs?per_page=5" -Headers $h -Proxy $p
$runs.workflow_runs | Select-Object id, name, head_branch, status, conclusion, html_url | Format-Table -AutoSize

# 2) 查看具体某次 run 的步骤（把 <RUN_ID> 替换为上一步查到的 id）
$jobs = Invoke-RestMethod -Uri "https://api.github.com/repos/gdyn3280301-ship-it/gdynworld/actions/runs/<RUN_ID>/jobs" -Headers $h -Proxy $p
foreach ($j in $jobs.jobs) {
    Write-Output ("JOB: " + $j.name + " status=" + $j.status + " conclusion=" + $j.conclusion)
    $j.steps | Select-Object number, name, status, conclusion | Format-Table -AutoSize
}

# 3) 验收 GitHub Release 确实包含两个 JAR 和 SHA256SUMS.txt
$rel = Invoke-RestMethod -Uri "https://api.github.com/repos/gdyn3280301-ship-it/gdynworld/releases/tags/vX.Y.Z" -Headers $h -Proxy $p
Write-Output ("RELEASE: " + $rel.tag_name + " url=" + $rel.html_url)
$rel.assets | Select-Object name, size, browser_download_url | Format-Table -AutoSize
```

如果本机已登录 `gh`，也可以用：
```powershell
$env:HTTP_PROXY="http://127.0.0.1:10808"; $env:HTTPS_PROXY="http://127.0.0.1:10808"
gh run list --limit 5
gh release view vX.Y.Z
```

## 4　发布检查与排障

| 现象 | 原因 | 解决方法 |
| :--- | :--- | :--- |
| `release.py --check` 报 `Creation version differs` | `gradle.properties` 与 `creation-expansion/build.gradle` 版本号不一致 | 两处改为完全一致的版本号 |
| `release.py` 报 `FileExistsError: build/release` | 脚本内 `out.mkdir()` 未开 `exist_ok=True`，目录已存在 | 先删除 `build/release` 再重跑 |
| CI 报 `compileClientSyncTestJava NO-SOURCE` 或找不到 `ApiCheck` | 必需测试源码被 `.gitignore` 忽略未入库 | 检查 `.gitignore` 白名单并提交缺失测试文件，用干净 `git worktree` 复测 |
| `creation-expansion` 编译报错找不到核心类 | 未先编译同版本核心 JAR，或版本号不匹配 | 先跑根项目 `build`/`jar`，确认 `build/libs/gdynworld-<ver>.jar` 存在 |
| `git push` 或 API 请求连接超时 | 未走本地代理 | 设置 `$env:HTTP_PROXY` 和 `$env:HTTPS_PROXY` 为 `http://127.0.0.1:10808` |
| `publish` 报 `Already published, refusing to replace files` | 同名 Tag 的正式 Release 已存在 | 递增版本号（如 `0.5.11` → `0.5.12`）重新发版 |
