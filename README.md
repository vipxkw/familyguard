# 家庭守护 FamilyGuard

可自托管的青少年手机管控系统：**Go 服务端（安装向导 + 官网落地页 + 网页控制台）+ Android 家长端 + Android 孩子端**。
支持 **SQLite / MySQL 二选一**、DeviceOwner / Root / 无障碍三种管控模式，策略本地缓存，**断网仍可执行**。

---

## 1. 数据库：用的是什么

| 驱动 | 说明 | 适用 |
| --- | --- | --- |
| **SQLite（默认）** | `modernc.org/sqlite`，**纯 Go 实现、不需要 CGO**，编译出的单文件即可运行；数据落在 `server/guard.db`（WAL 模式） | 家庭单机、NAS、树莓派 |
| **MySQL 5.7+ / 8.0** | `github.com/go-sql-driver/mysql`，安装向导里填主机/端口/账号/库名，**库不存在会自动 `CREATE DATABASE`** | 已有数据库、多实例、云主机 |

- 两套驱动共用一份表结构与同一套业务代码，差异只在建表自增语法与 `ON CONFLICT` / `ON DUPLICATE KEY` 的写法（`internal/store/store.go` 按 `s.driver` 分支）。
- 安装信息写入 `server/config.json`（权限 0600）：`driver`、`sqlitePath`、`mysql{host,port,user,password,database}`、`secret`、`adminUser`、`siteName`、`installed`。
- 安装后重启会自动读取该文件；删除 `config.json` 不会回到安装流程（见下方安装锁），只会提示恢复配置。

数据表：`users`（bcrypt 密码）、`devices`（含孩子昵称/年龄/年级）、`policies`（整份 JSON 策略）、`usage_logs`、`events`、`commands`、`audit_logs`、`device_apps`（已安装应用清单）、`questions`（题库）。
安装成功后会在同目录写入 `config.json.lock`：**即使 config.json 丢失，安装向导也会被锁死**，只能手动删除该文件才能重装。

---

## 2. 功能对照

| 需求 | 实现位置 |
| --- | --- |
| 安装向导（选库 + 建管理员） | `GET/POST /setup`，`internal/api/setup.go`，模板 `setup.html`；首次访问自动跳转，安装后写 `config.json.lock` 锁定入口 |
| 孩子端设置向导 | `OnboardingScreen` 三步：管控方式 → 昵称/年龄/年级 → 联网配对，资料上报服务端 |
| 已安装应用可见 | 孩子端 `InstalledApps` 每 30 分钟上报，网页「已安装应用」一键禁用/限时/封禁，家长端「应用管理」逐项开关 |
| 题库（一年级~高三） | `questions` 表 + `/questions` 页面，内置 144 题，可增删/批量导入，按年级随机抽 3 题实时下发 |
| 官网落地页 | `GET /`，模板 `landing.html`（未安装时 CTA 指向 `/setup`） |
| 应用安装 / 卸载管控 | `setUninstallBlocked` + 暂停新装包 + `PackageReceiver` 监控上报 |
| 应用使用时间 | `UsageTracker`（UsageEvents 时间线）+ `GuardService` 5 秒轮询 |
| 密码才能打开应用 | `LockScreen` + `LockViewModel`，服务端只存 `sha256(salt\|pin)` |
| 时间到禁止 / 答题续玩 | `PolicyEvaluator` 判定，答题 ≥50% 奖励 N 分钟 |
| 按星期 + 多时段白名单 | `Policy.schedules`，命中时段只放行 `allowedPackages` |
| 秒级远程指令 | 服务端 WebSocket `/api/child/ws` + 孩子端 `CommandSocket`，保留 60s 轮询兜底 |
| 操作审计 | `audit_logs` + `/audit` 页面（登录、安装、策略修改、远程指令） |
| 三种管理模式 | DeviceOwner → Root → 无障碍 自动降级 |
| 离线管控 | 策略 DataStore、用量 Room，判定全本地，联网后补报 |

---

## 3. 目录结构

```
手机管控APP/
├── server/
│   ├── main.go                    启动：读配置 → 未安装则进入向导模式
│   ├── internal/config/           config.json 读写、MySQL DSN
│   ├── internal/model/            Policy（含 schedules / 密码哈希）、Device 资料、题库模型
│   ├── internal/store/            SQLite/MySQL 双驱动、建表、审计、应用清单、题库、seed_questions.go
│   ├── internal/api/
│   │   ├── api.go                 REST API、鉴权、指令下发、孩子资料/应用清单上报
│   │   ├── hub.go                 WebSocket Hub（秒级推送 + 题库变更广播）
│   │   ├── setup.go               安装向导（含安装锁）
│   │   ├── bank.go                题库页面与增删/导入、应用一键规则
│   │   └── web.go                 登录 / 控制台 / 设备详情 / 审计页
│   ├── web/templates/             landing / setup / login / index / device / audit
│   ├── web/src/input.css          Tailwind 源文件
│   └── web/static/app.css         已编译样式
└── android/
    ├── gradle/libs.versions.toml
    ├── app/src/main/kotlin/com/family/guard/{data,domain,ui,di}
    ├── app/src/child/             孩子端（服务、无障碍、DeviceAdmin、WebSocket）
    └── app/src/parent/            家长端（登录/设备/策略/规则）
```

---

## 4. 环境要求

| 组件 | 版本 |
| --- | --- |
| JDK | 17 或 21（Gradle 8.11 不支持 JDK 25） |
| Android SDK | Platform 35 + Build-Tools 35 |
| Gradle | 8.11.1（仓库自带 wrapper） |
| Go | 1.22+ |
| MySQL | 可选，5.7 / 8.0 |
| Tailwind | 3.4 CLI（`E:\tool\tailwindcss\tailwindcss.exe`） |

`android/local.properties`：`sdk.dir=D\:\\Program Files\\Android\\SDK`。
本机 `.tools/` 已放 JDK 21 与 Gradle 8.11.1（已 gitignore），构建前 `export JAVA_HOME=...\.tools\jdk-21.0.2`。

---

## 5. 首次安装（向导）

```bash
cd server
go run .          # 首次运行会提示：尚未安装，请打开 http://localhost:8080/setup
```

1. 打开 `http://localhost:8080/setup`（未安装时 `/` 是落地页，点「开始安装」同样进入）。
2. **选择数据库**：
   - SQLite：填文件路径（默认 `guard.db`），零配置；
   - MySQL：填主机 / 端口 / 账号 / 密码 / 库名，库不存在会自动创建。
3. **站点与管理员**：站点名称、管理员账号（≥3 位）、密码（≥6 位，bcrypt 加盐存储）。
4. 提交后：建表 → 创建管理员 → 写配置文件（默认 `server/config.json`；Docker/设置了 `FG_DATA_DIR` 时写到 `$FG_DATA_DIR/config.json`）→ 自动登录进入 `/console`。
   之后再次访问 `/setup` 会 **302 回官网首页 `/`**，不会跳到登录页，也无法重复安装。

控制台标题下方显示**服务端**的安装时间（`安装于 MM-DD HH:mm`，来自 `config.json.installedAt`，旧版本用 lock 文件时间兜底）；
**孩子端 APK 的安装时间**由手机上报 `firstInstallTime`，显示在设备详情页。

重装：停服务 → 同时删除 `server/config.json`、`server/config.json.lock`（想清空数据再加 `guard.db`）→ 重新打开 `/setup`。
同一数据库已有账号时向导会拒绝重复初始化，避免覆盖。

---

## 5.1 Docker 部署（amd64 / arm64 通用）

已发布多架构镜像 **`vipiu/familyguard`**（Docker Hub），`linux/amd64` 与 `linux/arm64` 共用同一个 tag，
树莓派、国产 ARM 云主机直接拉取即可，不需要改任何参数。

**方式 A：拉取镜像直接运行（推荐，服务器上不需要源码和 Go）**

```bash
docker pull vipiu/familyguard:latest

docker run -d --name familyguard \
  -p 8080:8080 \
  -v /opt/familyguard/data:/app/data \
  -e TZ=Asia/Shanghai \
  --restart unless-stopped \
  vipiu/familyguard:latest

# 打开 http://服务器IP:8080/setup 完成安装
docker logs -f familyguard
```

**方式 B：docker compose 用镜像（不构建）**

把仓库里的 `docker-compose.yml` 换成下面这份，`build:` 段改为 `image:`：

```yaml
services:
  familyguard:
    image: vipiu/familyguard:latest
    container_name: familyguard
    restart: unless-stopped
    ports:
      - "${PORT:-8080}:8080"
    environment:
      TZ: ${TZ:-Asia/Shanghai}
      FG_ADDR: ":8080"
      FG_DATA_DIR: /app/data
    volumes:
      - ./data:/app/data
```

```bash
docker compose pull
docker compose up -d
docker compose logs -f
```

安装完成后，数据卷 `data/` 的结构：

```
data/
├── config.json        # 站点配置 + 安装时间 + secret
├── config.json.lock   # 安装锁
├── guard.db           # SQLite（WAL 模式）
└── uploads/           # 上传的 APK
```

数据全部落在宿主机挂载的目录（`config.json`、`config.json.lock`、`guard.db`、`uploads/`）。**只需要挂载 `/app/data` 这一个目录**，配置、数据库、上传的 APK 都在里面，备份它即可迁移。

**方式 C：从源码本地构建**

```bash
# 用仓库自带的 compose（context: ./server）
docker compose up -d --build

# 或者只构建镜像，打个本地 tag
docker build -t familyguard:local ./server
```

**方式 D：自己构建多架构镜像并推送**

```bash
docker buildx create --name fg --use --bootstrap   # 首次需要
IMAGE=vipiu/familyguard TAG=1.0.0 ./docker/build.sh
```

脚本默认 `--platform linux/amd64,linux/arm64 --push`，推完服务器 `docker pull` 即可；
只构建本机架构用 `PUSH=0 ./docker/build.sh`。

**升级到新版本**

```bash
docker pull vipiu/familyguard:latest
docker rm -f familyguard && docker run -d --name familyguard \
  -p 8080:8080 -v /opt/familyguard/data:/app/data \
  -e TZ=Asia/Shanghai --restart unless-stopped vipiu/familyguard:latest

# compose 方式更简单
docker compose pull && docker compose up -d
```

数据都在 `/app/data` 卷里，重建容器不会丢；页面上的「发布新版本」操作也不受影响。

**环境变量**

| 变量 | 默认 | 说明 |
| --- | --- | --- |
| `FG_ADDR` | `:8080` | 监听地址 |
| `FG_DATA_DIR` | `.`（镜像内 `/app/data`） | 数据目录：config.json / guard.db / uploads |
| `FG_CONFIG` | `$FG_DATA_DIR/config.json` | 配置文件路径 |
| `FG_TEMPLATES` | `web/templates` | 模板目录（镜像自带） |
| `FG_STATIC` | `web/static` | 静态资源目录（镜像自带） |
| `GOPROXY` | `https://goproxy.cn,direct` | 仅方式 C/D 构建时需要，拉取预构建镜像不涉及 |

**说明**

- 健康检查：`GET /healthz` 返回 `{"status":"ok","installed":...}`，Dockerfile 已配置 HEALTHCHECK。
- 上传的 APK 现在存放于 `$FG_DATA_DIR/uploads`，通过 `/uploads/xxx.apk` 访问，随数据卷一起持久化。
- 首次启动/空数据目录会进入安装向导；安装锁 `config.json.lock` 也在数据卷里，容器重建不会丢。
- 拉取慢可配镜像加速（`/etc/docker/daemon.json` 的 `registry-mirrors`），或换私有仓库地址前缀。
- 镜像标签建议生产环境固定版本号（`vipiu/familyguard:1.0.0`），`latest` 留给测试；确认无误后再升。
- 公网部署建议前面加 Nginx/Caddy 做 HTTPS，只暴露 443。

---

## 6. Android 构建与配对

```bash
cd android
./gradlew assembleDebug
```

产物：

```
app/build/outputs/apk/child/debug/app-child-debug.apk     # 孩子手机
app/build/outputs/apk/parent/debug/app-parent-debug.apk   # 家长手机
```

配对：家长端登录（地址填局域网 IP，如 `http://192.168.1.10:8080`）→ 控制台顶部 6 位配对码 →
孩子端按设置向导填写地址与配对码 → 自动拉取策略。之后网页/家长端改策略，经 WebSocket 秒级下发（断线回退 60s 轮询）。

### 6.1 孩子端设置向导（首次必须完成）

首次打开孩子端（未配对或未完成引导）会直接进入三步向导，不能跳过：

1. **管控方式**：显示系统检测到的最强模式（DeviceOwner / Root / 无障碍），逐项提示使用情况、无障碍、设备管理员、悬浮窗、电池白名单，可直接跳系统设置。
2. **孩子信息**：昵称、年龄、年级（一年级~高三）。**此步必须联网**，提交后写入 `devices.child_name/age/grade`，家长端与网页都能看到。
3. **绑定家长**：填服务端地址 + 6 位配对码，完成配对并首次上报应用清单；已完成配对的设备（升级场景）只需补报资料，不会重复创建设备。

年级决定题库：服务端按 `grade` 从题库随机抽 3 题下发；家长可在网页修改年级后重新走一次向导，或直接改库。

### 6.2 应用清单与精准控制

- 孩子端每 30 分钟（以及每次 WorkManager 同步、首次配对时）上报已安装应用：**包名 / 名称 / 版本 / 是否系统应用 / 安装时间（firstInstallTime）**，不采集任何其他信息。
- 第二次及以后的上报会与上一版清单比对，**新装应用自动记一条 `app_install` 事件**（含应用名与安装时间），在设备页事件里可见；首次全量上报不会刷事件。
- 新装/卸载应用时 `PackageReceiver` 会立即触发一次同步（`SyncWorker.runNow`），不用等 15 分钟周期任务。
- 网页设备详情新增「已安装应用」：每行可直接 **禁用 / 限 30 分 / 封禁 / 清除**，服务端即时改写策略并 WS 推送。
- 家长端设备详情新增「应用管理」：按列表逐项开关禁用、点限额在 `不限 → 30 → 60 → 120` 分钟间切换，保存即下发。

### 6.3 题库（多学科 · 教材版本 · 覆盖矩阵）

内置题量（首次安装自动写入，按「年级+题干」去重，升级会补新题）：

| 学科 | 题量 | 教材版本 | 学科 | 题量 | 教材版本 |
| --- | --- | --- | --- | --- | --- |
| 英语 | 258 | 人教版2024 | 数学 | 240 | 人教版2024 |
| 语文 | 48 | 统编版2024 | 历史 / 政治 | 各 30 | 统编版2024 |
| 地理 / 物理 / 化学 / 生物 | 各 30 | 人教版2024 | | | |

- **教材版本**：`questions.edition` 字段记录每道题的教材版本，新增/导入时未填会按学科自动补默认值（语文/历史/政治 → 统编版2024，其余 → 人教版2024）；题库页可按学科筛选。
- **覆盖矩阵** `/coverage`：12 个年级 × 9 个学科的题量矩阵，目标「每年级每学科 200 题」，绿色达标 / 橙色待补 / 红色未开始，一眼看到缺口。
- **批量导入**：`/questions` 支持 JSON 与 CSV（表头 `grade,subject,edition,title,option1..4,answerIndex`），`/questions/template.csv` 可直接下载模板，Excel 整理后粘贴即可。
- 现状说明：12 年级 × 9 学科 × 200 题 ≈ **21600 道**，无法在项目里凭空生成且保证正确；目前内置 726 道（数学/英语已过 200，人文与理科为精选题）。要补齐到 200，推荐按教材配套题库整理成 CSV 批量导入；我可以按你指定的教材版本和年级继续分批补内容。
- 题目变更立即 `Hub.Broadcast({"type":"sync"})`，在线孩子端秒级刷新；离线设备下次同步生效。每次下发随机 3 题，答题 ≥50% 奖励 `quizPassMinutes` 分钟。

### 6.4 无 Root / 无 DeviceOwner 也能做到的更多事

参考 [OpenParental](https://github.com/abuzar310/openparental) 的「无障碍 + 篡改可见」思路，无障碍模式补齐了：

| 能力 | 实现 |
| --- | --- |
| 真正锁屏 | `GLOBAL_ACTION_LOCK_SCREEN`（Android 9+），不再只是弹一个页面 |
| 拦截时弹回桌面 | 先 `GLOBAL_ACTION_HOME` 再拉起拦截页，避免孩子停留在被拦应用里 |
| 管控「系统设置 / 安装器」 | 策略开关 `guardSystem`，受限时段打开设置或装 APK 会被拦截，防止关闭无障碍；家长可用管控密码临时进设置 |
| 篡改告警 | 每分钟检查使用情况权限/无障碍是否被关闭，状态变化时上报 `tamper` 事件，家长在设备页事件列表可见 |

Root 模式（参考 [OwnDroid](https://github.com/BinTianqi/OwnDroid)）新增：

- **自动升级为设备所有者**：启动时用 `su` 执行 `dpm set-device-owner`，成功即切换 DeviceOwner，能力直接拉满；失败（有账号/多用户）只上报事件，不影响 Root 冻结能力。
- **真正熄屏**：`input keyevent 223`（KEYCODE_SLEEP），失败回退电源键，不再只是「模拟一下」。
- **禁止安装**：`settings put global install_non_market_apps 0` + `pm set-user-restriction no_install_apps 1`，配合 guardSystem 在受限时段生效。
- **卸载尝试拦截**：无障碍识别到卸载确认页就返回并上报 `uninstall_blocked` 事件（无 DO 时无法 100% 阻止，但会留下记录）。
- 冻结应用仍走 `pm disable-user` + `am force-stop`，比无障碍更难绕过。

### 6.5 App 版本与升级

- 服务端 `/app-versions`：上传孩子端 / 家长端 APK，填写 `versionCode`、版本名、更新说明，可勾选**强制升级**；已发布版本可下载或删除。
- 客户端启动时请求 `GET /api/app/latest?channel=child|parent`，只有 `versionCode` 大于本机才提示；强制版本的弹窗不可关闭。
- 点「立即更新」→ 下载到应用缓存 → 通过 FileProvider 调起系统安装页（需允许「安装未知应用」）。
- **手机端 App 安装时间**：孩子端上报 `PackageManager.firstInstallTime`，设备页显示「孩子端 APK 安装于 MM-DD HH:mm」；服务端自身的安装时间仍显示在控制台（两者含义不同）。

### 6.6 用 Android Studio 打包（child / parent 共用 main）

项目是**单模块 + 两个 productFlavor**：`app/src/main` 是两端共用的数据层、网络、主题和通用组件；`app/src/child`、`app/src/parent` 只放各自页面。Gradle 自动生成 `childDebug/parentDebug` 等变体，两个 APK 的 `applicationId` 分别为 `com.family.guard.child` 与 `com.family.guard.parent`，可同机共存。

1. **打开项目**：Android Studio 选 `Open`，目录选 `android/`（不是仓库根目录），等待 Gradle Sync。
2. **切换变体**：左下角 `Build Variants`（或 `View > Tool Windows > Build Variants`）→ `app` → 选 `childDebug` 或 `parentDebug`。想跑哪端就选哪个，再点 Run。
3. **打 Debug APK**：菜单 `Build > Build Bundle(s) / APK(s) > Build APK(s)`；产物在
   `app/build/outputs/apk/child/debug/app-child-debug.apk`、`.../parent/debug/app-parent-debug.apk`。
4. **命令行等价写法**：

   ```bash
   cd android
   ./gradlew assembleChildDebug assembleParentDebug
   ```

5. **打正式签名包**：
   - 先生成 keystore（Android Studio：`Build > Generate Signed Bundle / APK` 里可新建，或命令行 `keytool -genkeypair -v -keystore familyguard-release.jks -alias familyguard -keyalg RSA -validity 10000`）。
   - 复制 `android/keystore.properties.example` 为 `android/keystore.properties`，填 `storeFile / storePassword / keyAlias / keyPassword`（该文件已 gitignore）。
   - 菜单 `Build > Generate Signed Bundle / APK > APK`，选 `child` 或 `parent` 变体；命令行 `./gradlew assembleChildRelease`。
   - 产物：`app/build/outputs/apk/child/release/app-child-release.apk`。
6. **升版本号**（配合服务端 `/app-versions` 升级）：

   ```bash
   ./gradlew assembleChildRelease -PversionCode=2 -PversionName=1.1.0
   ```

   也可以直接改 `app/build.gradle.kts` 的 `versionCode/versionName`。上传后客户端启动即可检查到更新。

### 6.7 常见问题：Android Studio 提示 No connected devices

先分清是「设备没连上」还是「IDE 没选对」——在终端执行：

```bash
adb devices -l
```

- **列表为空**：手机/驱动/线的问题（不是项目问题），按下面 1-4 排查。
- **显示 `unauthorized`**：手机上没点「允许 USB 调试」，解锁手机重新插拔，点允许。
- **显示 `offline`**：`adb kill-server && adb start-server`，或重启手机。
- **显示设备但 IDE 里没有**：Android Studio 右下角 Device Manager → 三点菜单 → `Troubleshoot Device Connections`；确认 Run Configuration 的模块是 `app`、变体是 `childDebug` 或 `parentDebug`。

1. **手机端**：设置 → 关于手机 → 连点「版本号」7 次开启开发者选项 → 打开 **USB 调试**；连接电脑时选「传输文件 / MTP」，不要选「仅充电」。
2. **授权弹窗**：插上后手机会弹「是否允许 USB 调试」，必须点允许；没弹就开发者选项里「撤销 USB 调试授权」再重插。
3. **厂商限制**：小米/Redmi 需登录小米账号并开启「USB 调试（安全设置）」；OPPO/vivo/荣耀部分机型需开启「USB 安装」；华为需开「仅充电时允许 ADB 调试」。
4. **驱动与线**：Windows 设备管理器里出现未知设备/ADB Interface 黄叹号时，装 Google USB Driver（SDK Manager → SDK Tools）或厂商驱动；换一根**能传数据**的线、换机箱后置 USB 口。
5. **无线调试**（Android 11+）：开发者选项 → 无线调试 → 使用配对码配对，然后
   `adb pair 手机IP:配对端口 配对码`、`adb connect 手机IP:调试端口`。
6. **用模拟器**：Device Manager → Create Virtual Device（API 30+，Google APIs），启动后 `adb devices` 会出现 `emulator-5554`。
   本项目孩子端要试 DeviceOwner 时，用**全新、未登录任何账号**的 AVD，执行：
   `adb shell dpm set-device-owner com.family.guard.child/com.family.guard.child.admin.GuardAdminReceiver`。
7. **只是想出 APK**：不需要设备，`Build > Build APK(s)`，或命令行 `./gradlew assembleChildDebug assembleParentDebug`。

---

## 7. 三种模式

| 能力 | DeviceOwner | Root | 无障碍（无 Root） |
| --- | --- | --- | --- |
| 拦截时间到 / 时段外应用 | 系统级暂停 | `pm disable-user` | 全屏拦截页 + 弹回桌面 |
| 禁止卸载孩子端 | ✅ `setUninstallBlocked` | ⚠️ 拦截卸载页 + 上报（可自动升级为 DO） | ⚠️ 拦截卸载页 + 上报 |
| 静默安装管控 | ✅ 未知来源限制 + 新装包默认暂停 | ✅ `install_non_market_apps=0` | ⚠️ guardSystem 拦截安装器界面 |
| 远程锁屏 | ✅ `lockNow()` | ✅ `KEYCODE_SLEEP` | ✅ `GLOBAL_ACTION_LOCK_SCREEN`（9+） |
| 自动升级为设备所有者 | — | ✅ 启动时尝试 `dpm set-device-owner` | ❌ |
| 防关闭无障碍 | ✅ | ✅ | ✅ 设置/安装器管控 + 篡改告警 |

> `guardSystem` 打开时，系统设置与安装器在**任何时候**都会被拦（可用管控密码临时放行），从而避免孩子在非限制时段关闭无障碍或偷装应用。

开启 DeviceOwner（新机或恢复出厂、无账号）：

```bash
adb shell dpm set-device-owner com.family.guard.child/.admin.GuardAdminReceiver
```

---

## 8. 离线与秒级指令

- 策略整份 JSON 缓存在 DataStore；用量由 `UsageStatsManager` 本地统计并存 Room（最近 14 天）。
- 所有判定在 `PolicyEvaluator`（纯函数）：强制禁用 → 家长封禁 → 时段白名单 → 奖励时间 → 宵禁 → 全局限额 → 单应用限额。
- 断网时同步失败不覆盖已有策略，界面标注「离线管控中」，`SyncWorker` 联网补报。
- WebSocket 只是加速通道：`Hub.Publish` 推 `{"type":"sync"}`，孩子端立即拉指令；连接不可用时仍靠 `commands` 表轮询，指令不会丢。

---

## 9. 服务端 API

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/login` | 家长登录（30 天 token） |
| GET | `/api/devices` | 设备列表 |
| GET | `/api/devices/{id}` | 设备详情 + 策略 |
| PUT | `/api/devices/{id}/policy` | 保存并下发策略 |
| POST | `/api/devices/{id}/command` | `lock` / `unlock` / `sync` |
| GET | `/api/devices/{id}/usage` | 指定日期用量 |
| GET | `/api/paircode` | 获取 6 位配对码 |
| POST | `/api/child/pair` | 孩子端配对 |
| GET | `/api/child/policy` | 拉策略 + 待执行指令 |
| POST | `/api/child/usage` | 上报用量 |
| POST | `/api/child/events` | 上报事件 |
| POST | `/api/child/profile` | 上报孩子昵称/年龄/年级 |
| POST | `/api/child/apps` | 上报已安装应用清单 |
| GET | `/api/devices/{id}/apps` | 家长端读取应用清单 |
| GET | `/api/child/commands` | 轮询指令 |
| POST | `/api/child/commands/{id}/ack` | 指令回执 |
| GET | `/api/child/ws` | WebSocket 长连接（token 放 Header 或 query） |
| GET | `/api/app/latest` | 检查最新版本（`channel=child\|parent`，公开） |

网页：`/` 落地页、`/setup` 安装（装完即锁）、`/login`、`/console` 设备列表、`/questions` 题库、`/devices/{id}` 策略与应用、`/audit` 审计。

---

## 10. 安全说明

- 管理员密码：bcrypt 加盐；旧版迭代 SHA256 会在登录成功后自动升级。
- 管控密码：服务端只存 `sha256(salt|pin)`，下发哈希，孩子端本地校验，服务端拿不到明文。
- 审计：登录成功/失败、安装、策略修改、远程指令、设备配对均写 `audit_logs`。
- 传输默认 HTTP（局域网），公网部署请加 Nginx + HTTPS，并把 `FG_ADDR` 绑定内网地址。

---

## 11. 已知限制

1. 厂商 ROM 会清理后台，需允许自启动并把电池设为「不限制」（权限页已提供入口）。
2. 无障碍被系统关闭后拦截失效，会在 1 分钟内上报 `tamper` 事件；开启 guardSystem 可拦截「设置/安装器」降低被关闭概率，但不能 100% 阻止。
3. 非 DeviceOwner / 非 Root 无法真正阻止安装，只能拦截安装器界面并在安装后拦截打开。
4. Android 12+ 从 `BOOT_COMPLETED` 启动前台服务受限，极端情况需手动打开一次孩子端。
5. Root 自动激活设备所有者要求「设备无账号、无多用户」，否则会失败并上报原因（不影响 Root 冻结能力）。
6. MySQL 分支按方言实现（自动建库、`ON DUPLICATE KEY`、`CAST` 求和），但开发机未启动 MySQL 实例，**首次部署请以向导页的连通性校验为准**。
7. targetSdk 35：Android 17（API 37）可安装运行，未适配 37 的新行为。

---

## 12. 二次开发参考

- [OpenParental](https://github.com/abuzar310/openparental)：无障碍拦截 + 篡改告警 + 新装应用告警，本项目 6.4 节的思路来源。
- [OwnDroid](https://github.com/BinTianqi/OwnDroid)：Root / Shizuku / Dhizuku 激活 DeviceOwner，本项目「Root 自动 dpm set-device-owner」参考其做法。
- [Hail（防沉迷版）](https://github.com/aistra0528/Hail)：suspend / hide 的防沉迷实现。
- [Headwind MDM](https://github.com/h-mdm/hmdm-server)：设备注册与指令模型。
- [childscreentime/cst](https://github.com/childscreentime/cst)：全屏拦截与前台服务保活。

---

## 13. 验收自测清单

- [ ] `go run .` 后访问 `/` 自动 302 到 `/setup`；完成向导后写入 `config.json` 与 `config.json.lock`，再次访问 `/setup` **302 回官网首页 `/`**。
- [ ] 控制台显示「安装于 MM-DD HH:mm」，与 `config.json` 的 `installedAt` 一致。
- [ ] 删除 `config.json` 重启后，`/setup` 显示「安装入口已锁定」，提交安装请求只会回首页、不会建号。
- [ ] 向导选择 MySQL（或 SQLite）均能建表成功，账号密码错误时给出明确错误而不是 500。
- [ ] `./gradlew assembleDebug` 一次成功，产出 child / parent 两个 APK。
- [ ] 孩子端首次安装直接进三步向导，不填年级无法进入首页；完成后网页设备页显示昵称/年龄/年级。
- [ ] 孩子端联网后网页「已安装应用」出现清单，点「限 30 分」后孩子端策略含该包 30 分钟规则。
- [ ] `/questions` 显示 726 道题（英语 258 / 数学 240 / 语文 48 / 其余每科 30），可按年级 + 学科筛选；导入后数量增加。
- [ ] `/coverage` 显示 12×9 覆盖矩阵，目标 200/格，缺口一眼可见；下载 `questions/template.csv` 后按列整理可批量导入。
- [ ] 设备页显示「孩子端 APK 安装于 …」，与手机上该 APK 的首次安装时间一致。
- [ ] 在 `/app-versions` 上传一个 versionCode 更大的 APK，重开 App 能收到更新弹窗并下载安装；勾选强制升级时弹窗无法关闭。
- [ ] Android Studio 里 Build Variants 能切换 childDebug / parentDebug，两个 APK 的 applicationId 分别带 `.child` / `.parent`，可同机安装。
- [ ] 填好 `keystore.properties` 后 `./gradlew assembleChildRelease` 能产出已签名正式包。
- [ ] 无障碍模式点「立即锁屏」，手机会真正熄屏；关闭无障碍后 1 分钟内设备事件出现 `tamper` 记录。
- [ ] 开启 guardSystem 后，受限时段打开「设置」或安装 APK 会被拦截，输入管控密码可临时放行。
- [ ] 四态复现：未配对=Empty、首次进入=Loading、配对码错误=Error、断网仍显示缓存用量=Content。
- [ ] 设「每日 1 分钟」→ 打开游戏到点弹拦截；错密码提示，正确密码再玩 5 分钟。
- [ ] 配置 19:00–20:30 的学习时段（只允许词典），此时打开游戏立刻被拦截，且答题不能绕过。
- [ ] 关掉 Go 进程后拦截/计时/答题仍生效；重启后 15 分钟内用量补报，`/audit` 能看到策略与指令记录。
