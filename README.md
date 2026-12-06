# 家庭守护 FamilyGuard

> 自托管的青少年手机管控系统：Go 服务端（安装向导 + 网页控制台）+ Android 家长端 + Android 孩子端。
> 策略本地缓存，断网仍可执行管控；支持 SQLite / MySQL，支持 Docker 一键部署。

FamilyGuard is a self-hosted parental control system: a Go server with a web console, plus Android apps for parent and child devices. Policies are cached on the child device, so restrictions keep working offline.

## 功能

- **应用管控**：孩子端上报已安装应用清单，家长在网页或家长端逐个设置「禁用 / 限时 / 封禁 / 不限」。
- **时间规则**：每日总时长、单个应用时长、宵禁时段、按星期的多时段白名单（如学习时段只允许词典）。
- **密码拦截**：受限应用打开时出现全屏拦截页，输入管控密码可临时放行；输错 5 次冻结 1 分钟，之后逐次翻倍（10、20、40 分钟…），输对即清零。
- **答题续玩**：今日时长用完后，可通过答题获得奖励时间，题目按孩子年级从题库随机抽取。
- **远程指令**：家长端一键锁屏 / 解锁，WebSocket 秒级下发，断线时自动回退到轮询。
- **防卸载与防关闭**：DeviceOwner / Root 模式可限制卸载孩子端；无障碍模式下会拦截卸载确认页并上报，系统设置与应用安装器可纳入管控，权限被关闭时向家长告警。
- **隐藏图标 + 暗码入口**：可选隐藏孩子端桌面图标，家长在拨号盘输入 `##管控密码##` 即可进入。
- **应用内升级**：服务端上传新版本 APK，孩子端 / 家长端启动时检查并提示更新，支持强制升级。
- **操作审计**：登录、安装、策略修改、远程指令、设备配对均有记录。
- **离线管控**：策略与用量保存在本地，判定全部在设备上完成，联网后补报用量与事件。

## 界面预览

### 网页控制台

设备列表实时显示每台设备的在线状态、今日用量和电量，无需刷新页面：

![网页控制台 · 设备](docs/screenshots/web-devices.png)

题库按年级、学科维护，支持单题录入和 JSON / CSV 批量导入；覆盖矩阵一眼看出各年级各学科的题量缺口：

![网页控制台 · 题库](docs/screenshots/web-questions.png)

![网页控制台 · 覆盖矩阵](docs/screenshots/web-coverage.png)

上传 APK 或填写下载地址即可发布新版本，客户端启动时自动检查更新；登录、策略修改、远程指令等操作都有记录：

![网页控制台 · App 版本](docs/screenshots/web-app-versions.png)

![网页控制台 · 操作日志](docs/screenshots/web-audit.png)

登录前的官网落地页：

![网页控制台 · 官网](docs/screenshots/web-landing.png)

### 家长端（Android）

| 我的设备 | 设备详情 |
| --- | --- |
| <img src="docs/screenshots/parent-devices.jpg" width="300" alt="家长端 · 我的设备"> | <img src="docs/screenshots/parent-detail.jpg" width="300" alt="家长端 · 设备详情"> |

### 孩子端（Android）

时间用完后的拦截页，可以输入管控密码临时放行，或答题换取奖励时间：

<img src="docs/screenshots/child-lock-quiz.jpg" width="300" alt="孩子端 · 拦截页">

答题页一屏一题，不用来回滑动：

<img src="docs/screenshots/child-quiz.jpg" width="300" alt="孩子端 · 答题页">

系统设置与应用安装器受家长保护，只能用密码打开：

<img src="docs/screenshots/child-lock-system.jpg" width="300" alt="孩子端 · 系统保护">

## 界面预览

### 网页控制台

设备列表实时显示每台设备的在线状态、今日用量和电量，无需刷新页面：

![网页控制台 · 设备](docs/screenshots/web-devices.png)

题库按年级、学科维护，支持单题录入和 JSON / CSV 批量导入；覆盖矩阵一眼看出各年级各学科的题量缺口：

![网页控制台 · 题库](docs/screenshots/web-questions.png)

![网页控制台 · 覆盖矩阵](docs/screenshots/web-coverage.png)

上传 APK 或填写下载地址即可发布新版本，客户端启动时自动检查更新；登录、策略修改、远程指令等操作都有记录：

![网页控制台 · App 版本](docs/screenshots/web-app-versions.png)

![网页控制台 · 操作日志](docs/screenshots/web-audit.png)

登录前的官网落地页：

![网页控制台 · 官网](docs/screenshots/web-landing.png)

### 家长端（Android）

| 我的设备 | 设备详情 |
| --- | --- |
| <img src="docs/screenshots/parent-devices.jpg" width="300" alt="家长端 · 我的设备"> | <img src="docs/screenshots/parent-detail.jpg" width="300" alt="家长端 · 设备详情"> |

### 孩子端（Android）

时间用完后的拦截页，可以输入管控密码临时放行，或答题换取奖励时间：

<img src="docs/screenshots/child-lock-quiz.jpg" width="300" alt="孩子端 · 拦截页">

答题页一屏一题，不用来回滑动：

<img src="docs/screenshots/child-quiz.jpg" width="300" alt="孩子端 · 答题页">

系统设置与应用安装器受家长保护，只能用密码打开：

<img src="docs/screenshots/child-lock-system.jpg" width="300" alt="孩子端 · 系统保护">

## 架构

```
FamilyGuard/
├── server/                       Go 服务端
│   ├── main.go                   启动：读配置 → 未安装则进入安装向导
│   ├── internal/config/          config.json 读写、MySQL 连接
│   ├── internal/model/           策略、设备、题库模型
│   ├── internal/store/           SQLite / MySQL 双驱动、建表、审计、题库
│   ├── internal/api/             REST API、WebSocket、安装向导、网页页面
│   ├── web/                      网页模板与样式
│   └── Dockerfile
├── android/                       Android 工程（单模块，两个 productFlavor）
│   ├── app/src/main/              两端共用的数据层、网络、主题、通用组件
│   ├── app/src/child/             孩子端：无障碍服务、拦截页、配对、用量统计
│   └── app/src/parent/            家长端：登录、设备、策略、应用管理
├── docker-compose.yml
└── docker/build.sh               多架构镜像构建脚本
```

## 快速开始（Docker）

服务端以镜像方式运行，服务器上不需要源码和 Go 环境。

```bash
docker run -d --name familyguard \
  -p 8080:8080 \
  -v /opt/familyguard/data:/app/data \
  -e TZ=Asia/Shanghai \
  --restart unless-stopped \
  vipiu/familyguard:latest
```

打开 `http://服务器IP:8080/setup` 完成安装：选择数据库 → 设置站点名称与管理员账号 → 进入控制台。

也可以用 `docker compose`：

```yaml
services:
  familyguard:
    image: vipiu/familyguard:latest
    container_name: familyguard
    restart: unless-stopped
    ports:
      - "8080:8080"
    environment:
      TZ: Asia/Shanghai
      FG_ADDR: ":8080"
      FG_DATA_DIR: /app/data
    volumes:
      - ./data:/app/data
```

### 数据目录

所有数据都在挂载的 `/app/data` 目录里，备份该目录即可迁移：

```
data/
├── config.json        站点配置、安装时间、密钥
├── config.json.lock   安装锁
├── guard.db           SQLite 数据库（使用 MySQL 时不生成）
└── uploads/           上传的 APK
```

### 环境变量

| 变量 | 默认 | 说明 |
| --- | --- | --- |
| `FG_ADDR` | `:8080` | 监听地址 |
| `FG_DATA_DIR` | `.`（镜像内 `/app/data`） | 数据目录 |
| `FG_CONFIG` | `$FG_DATA_DIR/config.json` | 配置文件路径 |
| `FG_TEMPLATES` | `web/templates` | 模板目录 |
| `FG_STATIC` | `web/static` | 静态资源目录 |

### 安装与重装

- 首次访问会自动跳转到 `/setup`。安装完成后写入 `config.json` 与 `config.json.lock`，`/setup` 入口随即锁定，无法重复安装。
- 重装：停止服务 → 删除 `config.json` 和 `config.json.lock`（需要清空数据时再删除 `guard.db`）→ 重新打开 `/setup`。
- 同一数据库已有管理员账号时，向导会拒绝重复初始化。

### 数据库

| 驱动 | 说明 | 适用 |
| --- | --- | --- |
| SQLite（默认） | 纯 Go 实现，无需 CGO，数据落在 `guard.db` | 家庭单机、NAS、树莓派 |
| MySQL 5.7 / 8.0 | 在安装向导里填写连接信息，库不存在会自动创建 | 已有数据库、云主机 |

## 从源码构建

### 环境要求

| 组件 | 版本 |
| --- | --- |
| Go | 1.22+ |
| JDK | 17 或 21 |
| Android SDK | Platform 35 + Build-Tools 35 |
| Gradle | 8.11.1（仓库自带 wrapper） |

### 服务端

```bash
cd server
go run .
# 按提示打开 http://localhost:8080/setup
```

### Android

```bash
cd android
./gradlew assembleChildDebug assembleParentDebug
```

产物：

```
app/build/outputs/apk/child/debug/app-child-debug.apk    # 安装到孩子手机
app/build/outputs/apk/parent/debug/app-parent-debug.apk  # 安装到家长手机
```

两个 APK 的包名分别为 `com.family.guard.child` 与 `com.family.guard.parent`，可以装在同一台手机上。

**正式签名包**：复制 `android/keystore.properties.example` 为 `android/keystore.properties` 并填写密钥信息（该文件不入库），然后执行：

```bash
./gradlew assembleChildRelease -PversionCode=2 -PversionName=1.1.0
```

`versionCode` / `versionName` 用于应用内升级，只有 `versionCode` 大于设备上已安装的版本时才会提示更新。

### 多架构镜像

```bash
docker buildx create --name fg --use --bootstrap   # 首次需要
IMAGE=<你的镜像名> TAG=1.0.0 ./docker/build.sh
```

脚本默认构建 `linux/amd64` 与 `linux/arm64` 并推送；只构建本机架构用 `PUSH=0 ./docker/build.sh`。

## 配对与使用

1. 安装并打开家长端，填写服务端地址（如 `http://192.168.1.10:8080`）并登录。
2. 在网页控制台或家长端获取 6 位配对码。
3. 打开孩子端，按设置向导完成三步：
   - **管控方式**：显示设备可用的最强模式，并引导开启使用情况、无障碍、悬浮窗等权限。
   - **孩子信息**：昵称、年龄、年级。年级决定答题时抽取的题目范围。
   - **绑定家长**：填写服务端地址与配对码，完成后自动拉取策略。
4. 之后在网页或家长端调整规则，改动会秒级下发到孩子端。

无障碍模式下，建议在手机的应用权限设置里允许孩子端「自启动」、把电池策略设为「不限制」，并允许「后台弹出界面」，否则拦截页可能延迟出现，或应用被划掉后台后无法自动恢复。小米和红米手机上，受控端的权限页会直接提供「自启动」的跳转入口。

## 三种管控模式

孩子端会自动选择设备可用的最强模式，也可以在设置向导里手动选择。

| 能力 | DeviceOwner | Root | 无障碍（无需 Root） |
| --- | --- | --- | --- |
| 拦截受限应用 | 系统级暂停 | `pm disable-user` | 全屏拦截页 |
| 禁止卸载孩子端 | 支持 | 拦截卸载页并上报 | 拦截卸载页并上报 |
| 限制安装新应用 | 支持 | 支持 | 拦截安装器界面 |
| 远程锁屏 | 支持 | 支持 | 支持（Android 9+） |

开启 DeviceOwner（需要新设备或恢复出厂设置、且设备上没有登录任何账号）：

```bash
adb shell dpm set-device-owner com.family.guard.child/com.family.guard.child.admin.GuardAdminReceiver
```

## 题库

- 内置约 700 道题，覆盖一年级到高三，按年级与学科整理，支持按教材版本标记。
- 网页 `/questions` 页面可以增删题目，或用 JSON / CSV 批量导入，模板可在页面下载。
- `/coverage` 页面显示各年级、各学科的题量分布，便于补充缺口。
- 答题正确率达到设定比例后，奖励相应的使用时长。

## 服务端 API

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/login` | 家长登录 |
| GET | `/api/devices` | 设备列表 |
| GET | `/api/devices/{id}` | 设备详情与策略 |
| PUT | `/api/devices/{id}/policy` | 保存并下发策略 |
| POST | `/api/devices/{id}/command` | 下发指令：`lock` / `unlock` / `sync` |
| GET | `/api/devices/{id}/usage` | 指定日期的用量 |
| GET | `/api/paircode` | 获取配对码 |
| POST | `/api/child/pair` | 孩子端配对 |
| GET | `/api/child/policy` | 拉取策略与待执行指令 |
| POST | `/api/child/usage` | 上报用量 |
| POST | `/api/child/events` | 上报事件 |
| POST | `/api/child/profile` | 上报孩子昵称、年龄、年级 |
| POST | `/api/child/apps` | 上报已安装应用清单 |
| GET | `/api/child/commands` | 轮询指令 |
| POST | `/api/child/commands/{id}/ack` | 指令回执 |
| GET | `/api/child/ws` | WebSocket 长连接 |
| GET | `/api/app/latest` | 检查最新版本（`channel=child` 或 `parent`） |
| GET | `/healthz` | 健康检查 |

## 安全说明

- 管理员密码使用 bcrypt 加盐存储。
- 管控密码在服务端只保存加盐哈希，孩子端在本地校验，服务端不接触明文。
- 策略与用量数据只保存在你自己部署的服务器上。
- 默认使用 HTTP，适合局域网；公网部署请在前面加 Nginx / Caddy 并启用 HTTPS。

## 已知限制

1. 部分厂商系统会清理后台应用，需要允许孩子端自启动并把电池策略设为「不限制」。
2. 无障碍模式下无法真正阻止应用安装和卸载，只能拦截相关界面并上报；要完全限制需要 DeviceOwner 或 Root。
3. 无障碍服务被关闭后管控失效，系统会在一分钟内向家长上报告警。
4. Android 12 及以上版本对开机自启前台服务有限制，极少数情况下需要手动打开一次孩子端。
5. 题库目前未覆盖全部年级和学科的完整题量，可在网页上补充导入。

## 参考项目

- [OpenParental](https://github.com/abuzar310/openparental)：无障碍拦截与篡改告警的思路。
- [OwnDroid](https://github.com/BinTianqi/OwnDroid)：通过 Root 激活 DeviceOwner 的做法。
- [Hail](https://github.com/aistra0528/Hail)：应用暂停与隐藏的实现。
- [Headwind MDM](https://github.com/h-mdm/hmdm-server)：设备注册与指令模型。

## 使用声明

本项目仅供家长在自己监护的未成年人设备上使用，请遵守当地法律法规，并尊重孩子的知情权。请勿用于未经他人同意的设备监控。
