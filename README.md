# WB 签到（Wear OS）

WorkBuddy 多账号助手的手表端：OAuth 扫码登录、备份导入、积分查询、一键签到、派猫猫旅行。
Wear Material 3 + Jetpack Compose，包名 `foxelf.workbuddy.checkin`。

- GitHub：<https://github.com/Foxelf-Studio/WBCheckin>
- Gitee：<https://gitee.com/Foxelf-Studio/WBCheckin>

![界面](docs/screens.png)

## 功能

| 模块 | 说明 |
|---|---|
| **进入即同步** | 打开应用自动同步所有账号的积分 + 今日签到状态 + 旅行状态；聚合数字等全部账号取完才显示，中途只显示「正在同步 x/y 个账号」 |
| **多账号管理** | OAuth 扫码登录（手表出码、手机扫码）、备份导入、删除、备注；同 `uid` 自动去重 |
| **积分查询** | 国内版走 summary / paid / free 三接口，国际版走旧资源接口，企业账号走企业配额接口；显示可用积分、按套餐聚合的构成与到期时间（7 天内到期高亮） |
| **签到** | 单账号签到 + 首页「一键签到」；先查状态再提交，已签到自动识别；仅国内版有签到接口 |
| **旅行** | 派猫猫状态机：已到达→领奖、空闲→派发、旅行中→剩余时间倒计时；单账号与「一键旅行」 |
| **导入 / 导出** | 手表起一个局域网小网页，手机浏览器上传 / 下载 JSON；导出格式与原项目完全一致，可再导回桌面端 |
| **自动检查更新** | 启动时（每 12 小时最多一次）检查 GitHub / Gitee Release，发现新版本在首页提示，详情页给出下载二维码 |
| **记录** | 最近 100 条签到 / 旅行结果，首页「今日已签到」在重启后仍能还原 |

## 安装

从 Release 下载 `WBCheckin-<版本>.apk`：

- GitHub：<https://github.com/Foxelf-Studio/WBCheckin/releases>
- Gitee（国内较快）：<https://gitee.com/Foxelf-Studio/WBCheckin/releases>

```bash
adb install -r WBCheckin-1.0.5.apk
```

也可以把 APK 传到手表上用文件管理器安装。要求 Wear OS 3.0+（minSdk 26），手表可联网。

安装包约 **1.6 MB**（release 开启 R8 + 资源裁剪，图标用 WebP；未压缩时约 15 MB）。

> Gitee 仓库是**镜像**：Gitee 只支持 SHA-1 对象格式，而 GitHub 仓库是 SHA-256，两边无法直接互推，
> 由 `tools/push-gitee.sh` 用同一份工作树同步，代码内容一致、提交历史各自独立。

## 使用

1. **添加账号**：账号 → 添加账号 → 选版本（国内版 / 国际版）→ 生成登录二维码 → 手机扫码，
   手表自动收号。
2. **导入备份**：导入 / 导出 → 开启手机传输 → 手机浏览器打开二维码里的地址 → 上传桌面端导出的
   `wb-switch-accounts-*.json`。同 `uid` 覆盖、缺 token 的记录自动跳过。
3. **一键签到 / 一键旅行**：首页直接点；结束后会汇总结果并刷新积分。
4. **返回**：从屏幕左缘右滑，或按表冠 / 系统返回键。界面不放顶部返回按钮（小表盘会被圆形遮罩裁掉）。

## 备份格式兼容

导入解析与导出序列化都在 `data/BackupCodec.kt`，字段与原项目 `accounts.json` 一一对应，
未知字段原样透传，因此导出文件可以再导回桌面端而不丢信息：

```json
[
  {
    "id": "...", "uid": "...", "nickname": "...", "email": "...",
    "access_token": "...", "refresh_token": "...", "token_type": "Bearer",
    "domain": "www.codebuddy.cn", "variant": "cn",
    "expiresAt": 0, "refreshExpiresAt": 0,
    "enterpriseId": null, "enterpriseName": null, "note": "",
    "auth_raw": { }, "profile_raw": { }, "createdAt": 0
  }
]
```

也接受 `{ "accounts": [ ... ] }` 包装形态。

> 加密信封凭据（`access_token` 为 `{"$wbEncrypted": ...}` 对象）手表无法解密，导入时计入「跳过」。

## 接口口径

| 动作 | 请求 |
|---|---|
| 申请登录 | `POST {endpoint}/v2/plugin/auth/state?platform=workbuddy` |
| 轮询换 token | `GET {endpoint}/v2/plugin/auth/token?state=...` |
| 拉账号资料 | `GET {endpoint}/v2/plugin/login/account?state=...` |
| 刷新 token | `POST {endpoint}/v2/plugin/auth/token/refresh`（`X-Refresh-Token`、`X-Auth-Refresh-Source: plugin`） |
| 积分（国内版） | `POST {endpoint}/billing/meter/get-user-resource-summary` / `-paid-packages` / `-free-packages` |
| 积分（国际版 / 回退） | `POST {endpoint}/billing/meter/get-user-resource`（404 时回落 `/v2/...`） |
| 企业配额 | `POST {endpoint}/v2/billing/meter/get-enterprise-user-usage` |
| 签到状态 / 签到 | `POST {endpoint}/v2/billing/meter/checkin-activity-status` / `daily-checkin` |
| 旅行 | `GET|POST {endpoint}/activity/growth/buddy/travel/{config,status,depart,claim}` |

鉴权头：`Authorization: Bearer`、`X-User-Id`、`X-Domain`，企业账号额外 `X-Enterprise-Id` / `X-Tenant-Id`。
账号 `domain` 为 `www.workbuddy.cn` 时请求改打该 origin，避免令牌域与 `X-Domain` 不一致。

> 请求统一使用桌面 Chrome 的 User-Agent：官方网关会按客户端指纹拦截非浏览器 UA。

## 更新机制

`net/UpdateChecker.kt` 依次请求 GitHub 与 Gitee 的 latest release（公开 API，无需 token），
比较 `tag_name` 与 `BuildConfig.VERSION_NAME`；有新版则首页出现「发现新版本」入口，
详情页把下载直链渲染成二维码，手机扫码即可下载。检查结果 12 小时内不重复请求。

## 代码结构

```
wear-checkin/app/src/main/java/foxelf/workbuddy/checkin/
├── MainActivity.kt            AppScaffold + 主题 + 导航
├── WbApp.kt                   Application / AppContainer
├── data/
│   ├── Models.kt              Account（保留原始 JSON）、积分 / 旅行 / 日志模型
│   ├── BackupCodec.kt         备份解析 / 合并 / 导出（纯 JSON，可单测）
│   └── Store.kt               账号库、日志、设置（SharedPreferences）
├── net/
│   ├── WbApi.kt               OkHttp 接口封装 + 积分响应解析
│   ├── ImportServer.kt        手表上的局域网导入 / 导出 HTTP 服务
│   └── UpdateChecker.kt       GitHub / Gitee Release 版本检查
├── repo/WorkBuddyRepo.kt      token 保活、签到、旅行编排与日志
└── ui/
    ├── theme/Theme.kt         绿色强调色深色方案
    ├── components/WearUi.kt   Wear M3 列表 / 按钮 / 卡片
    ├── screens/               首页、账号、详情、添加、导入导出、旅行、记录、设置、更新、关于
    └── AppNavigation.kt       SwipeDismissableNavHost 路由
```

## 构建

需要 JDK 17+、Android SDK（compileSdk 37）与 Gradle 9.4.1（wrapper 已带）。

```bash
cd wear-checkin
export JAVA_HOME=/path/to/jbr ANDROID_HOME=/path/to/AndroidSdk
./gradlew :app:assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease    # 需 keystore/keystore.properties
./gradlew :app:testDebugUnitTest  # 备份兼容性 + 版本比较单测
```

两个工程注意点：

- 工程路径含非 ASCII 字符时 AGP 会拒绝构建，`gradle.properties` 已加 `android.overridePathCheck=true`；
  但**单元测试的 Test Worker 在中文路径下会 `ClassNotFoundException`**，跑测试请放到纯 ASCII 路径。
- AGP 9 的内置 Kotlin 把单测 class 放在 `intermediates/built_in_kotlinc/...`，需要在 `build.gradle.kts`
  里把它补进 `Test` 任务的 classpath（已加）。

## 图标

`app/src/main/res/mipmap-*` 由 `tools/extract_icon.py` 从 `WorkBuddyAI.exe` 的 `RT_GROUP_ICON`
资源导出 256px PNG，再由 `tools/make_wear_icons.py` 生成各密度图标与自适应图标前景。

自适应图标 = 渐变绿底 + **72dp 安全区内的白色线稿**：把整张图铺满前景层会被 launcher
二次放大裁切，桌面上只剩半截白色斜条；收进安全区后圆形、方圆、方形三种遮罩都能完整显示。

## 排错

**导入备份后提示「登录已失效」，但同一账号在电脑上正常？**

v1.0.1 修掉了两个会造成该现象的问题：

1. `"enterpriseId": null` 这类 JSON 空值，被 Android 的 `optString` 读成**字符串 `"null"`**，
   账号因此被判成企业版，带着 `X-Enterprise-Id: null` 去请求企业配额接口，被网关拒绝。
   现在所有字符串字段统一把 JSON null 归一成空串（`JSONObject.str()`）。
2. 签到接口把完整路径又拼了一次 `/v2/billing/meter` 前缀，实际请求成
   `/v2/billing/meter/v2/billing/meter/daily-checkin` → 404，于是统一显示「签到失败」。

如果仍然失败：进账号详情 →「诊断接口」，它会原样显示 `HTTP 状态｜响应体片段`：

| 看到的内容 | 含义 | 处理 |
|---|---|---|
| `HTTP 401 … 12153` | refresh token 已被桌面端轮换掉 | 桌面端重新导出备份，再导入一次 |
| `HTTP 401 …` 无业务码 | token 已过期 | 重新扫码登录 |
| `HTTP 200` 但积分不对 | 解析问题 | 提 issue 并附上这段内容 |

**旅行时间/状态不对？**

服务端只给秒级时间戳和 `server_now`。v1.0.2 起改为换算成**单调时钟**上的剩余时长，
界面只显示「约 1 小时 36 分后到达」，不受系统时间与时区影响。

**派发猫猫旅行报「invalid request」？**

`/travel/depart` 对 `location_id` 做严格类型校验：配置里 `locations[].id` 是数字，
发成字符串 `"1"` 会直接返回 400 invalid request。v1.0.4 起按数字发送。

## 已知限制

- 签到、旅行仅国内版账号可用；国际版只支持积分查询。
- 手表无法解密桌面端的加密信封凭据，这类账号导入后会被跳过，需要重新扫码登录。
- 旅行地点固定选服务端返回的第一个可用地点。
- 应用不常驻后台，签到需手动触发（进入应用会同步状态）。

## 致谢

- 接口口径参考 [workbuddy-switch](https://github.com/changexbc/workbuddy-switch)（MIT）
- 界面风格参考 [Wraive](https://github.com/youshen2/Wraive)
- 图标取自 WorkBuddy 客户端

## License

[MIT](LICENSE)
