# 创全志愿服务（chuangquan）

[![ci](https://github.com/Reuben-Hyacine/chuangquan/actions/workflows/ci.yml/badge.svg)](https://github.com/Reuben-Hyacine/chuangquan/actions/workflows/ci.yml)
[![license](https://img.shields.io/badge/license-MIT-17634e.svg)](LICENSE)

面向街道 / 社区的志愿服务小程序：**居民上报 → 街道审核 → 志愿者活动报名 → 围栏打卡 → 志愿时长与积分 → 积分兑换核销**，一条闭环全部打通，附带一个可以直接用的管理后台。

- 小程序端：微信原生小程序 + TypeScript（9 个页面）
- 服务端：Spring Boot 3.5 / Java 17（21 个类，零 Lombok）
- 数据库：开发用 H2，线上用 MySQL（`schema.sql` 一套兼容）
- 图片：本地磁盘，线上走腾讯云 COS 私有桶 + 短时票据
- 后台：`admin/dist` 预构建产物，由后端内嵌托管（`-Pembedded-admin`）

> 这个仓库是"能跑、能演示、能继续加功能"的工程骨架，不是只有截图的 PPT 项目。clone 下来双击一个 `.cmd` 就能看到全部闭环。

---

## 功能清单

### 志愿者 / 居民（小程序）

| 模块 | 已实现 |
| --- | --- |
| 志愿者登记 | 实名登记（姓名 / 身份证 / 关系 / 社区）、一个账号可登记**最多 5 名家庭成员**并一键切换、审核状态与编号 `CQ-年份-000123` |
| 实名核身 | 身份证 18 位校验 + 校验位 + 出生日期 + 性别解析；明文不落库（AES-GCM 密文 + HMAC 指纹）；本地/体验版支持演示实名，正式环境预留人脸核身接口 |
| 个人卡片 | 头像上传、姓名 / 关系 / 社区 / 编号 / 身份证脱敏 / 生日、服务分钟 / 参与活动 / 累计积分三格统计 |
| 活动 | 活动列表、详情、定位、报名、签到 / 签退 |
| 打卡 | 地理围栏校验（半径内）+ 强制现场拍照 + 同类型只能打一次；签退自动写入时长与积分 |
| 上报 | 居民随手拍上报（最多 9 张照片 + 定位 + 描述），查看处理进度与结果 |
| 积分商城 | 积分余额、流水、礼品列表、兑换、6 位核销码、我的兑换记录 |
| 通知 / 风采 | 街道公告、志愿风采文章 |

### 街道后台（Web）

数据看板、上报审核、志愿者审核（通过后自动发编号并升级角色）、活动 CRUD、打卡记录、积分流水、通知与风采管理、礼品管理、核销码核销、Excel 导出（上报 / 志愿者 / 兑换三张表）。

角色分 `ADMIN` 与 `REVIEWER`：审核员只能审核，不能发布活动、不能导出。

---

## 架构

```
┌─────────────────────┐        HTTPS / callContainer        ┌──────────────────────────┐
│  微信小程序 (TS)     │ ──────────────────────────────────▶ │  Spring Boot (Java 17)   │
│  pages/* + shared/*  │                                     │  /api/app/v1  小程序接口  │
└─────────────────────┘                                     │  /api/admin/v1 后台接口   │
                                                            │  /  内嵌 admin/dist      │
┌─────────────────────┐                                     │                          │
│  街道后台 (dist)     │ ──────────────────────────────────▶ │  H2(dev) / MySQL(prod)   │
└─────────────────────┘                                     │  COS(prod) / 本地磁盘(dev)│
                                                            └──────────────────────────┘
```

登录与身份：

- **本地/开发**：请求头 `X-Dev-User: resident|volunteer`，服务端直接映射演示账号（绝不可暴露到公网）
- **云端**：`wx.cloud.callContainer` 注入 `X-WX-OPENID`，服务端据此建号
- **家庭成员**：请求头 `X-Member: <volunteerId>` 指定当前成员，报名 / 打卡 / 积分按成员隔离
- **后台**：`POST /api/admin/v1/auth/login` 换 JWT（HS256，8 小时）

---

## 目录结构

```
.
├─ miniprogram/                 # 微信小程序（原生 + TypeScript）
│  ├─ pages/                    # home report reports activities activity rewards profile volunteer content
│  ├─ shared/                   # api.ts 请求封装 / types.ts / presentation.ts 展示层
│  ├─ assets/tabbar/            # tabBar 图标
│  └─ config.ts                 # 三环境地址切换（develop → 本地；trial/release → 云托管）
├─ backend/                     # Spring Boot 服务端
│  ├─ src/main/java/cn/chuangquan/
│  │  ├─ AppController / AdminController / MediaController
│  │  ├─ CommunityService / RewardsService / StreetService / AuthService
│  │  ├─ RealName（身份证校验与脱敏）/ Input（入参校验）/ Db（JDBC 封装）
│  │  └─ media/（上传、票据、图片重编码）
│  ├─ src/main/resources/schema.sql   # 建表脚本（H2 / MySQL 通用）
│  └─ .env.example                    # 云端部署所需环境变量
├─ admin/dist/                  # 管理后台前端产物（源码暂未包含，见"已知限制"）
├─ docs/                        # 部署、启动、需求对照、外部费用、分工
├─ 启动后端.cmd / 停止后端.cmd    # Windows 一键启动 / 停止
└─ 创全小程序-团队实施规划.md      # 需求与排期
```

---

## 快速开始

### 1. 后端（Windows，最快）

前置：JDK 17、Maven 3.9（脚本会在 `.tools/` 下找，也可自行安装到 PATH）。第一次运行前把 JDK 放到 `.tools/jdk/jdk-17.0.2`、Maven 放到 `.tools/apache-maven-3.9.9`（见 [docs/本地开发启动.md](docs/本地开发启动.md)）。

```bat
启动后端.cmd
```

看到 `Started ChuangquanApplication in ~6s` 就好了：

| 用途 | 地址 | 账号 |
| --- | --- | --- |
| 后台 | http://127.0.0.1:8080/ | `admin` / `demo-admin-2026` |
| 只读审核账号 | 同上 | `reviewer` / `demo-review-2026` |
| 小程序接口 | http://127.0.0.1:8080/api/app/v1 | 开发者工具自动用本地身份 |

手动方式（macOS / Linux / 任意 IDE）：

```bash
cd backend
DB_URL='jdbc:h2:mem:chuangquan;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1' \
  mvn -B spring-boot:run -Pembedded-admin
```

停止：双击 `停止后端.cmd`，或关掉窗口。

### 2. 小程序

1. 微信开发者工具 → 导入项目 → 选 `miniprogram/` 目录，AppID 换成你自己的（不要用仓库里的演示 AppID）。
2. `config.ts` 会自动判断环境：开发者工具里连 `http://127.0.0.1:8080`，体验版 / 正式版走云托管。
3. 详情 → 本地设置 → 勾选「不校验合法域名」（`project.config.json` 里 `urlCheck` 已置 false）。
4. Ctrl+B 编译，首页右下角可切换「居民 / 志愿者」身份，方便演示两条链路。

真机调试时 `127.0.0.1` 指向手机自己，需要在 Console 里指定电脑局域网 IP：

```js
wx.setStorageSync('chuangquan.devBaseUrl', 'http://192.168.x.x:8080')
```

---

## 配置

全部通过环境变量覆盖（见 [backend/.env.example](backend/.env.example)）：

| 变量 | 默认 | 说明 |
| --- | --- | --- |
| `PORT` | `8080` | 服务端口 |
| `DB_URL` | H2 内存库 | 云端必须 `jdbc:mysql://...` |
| `APP_AUTH_MODE` | `local` | `local` / `cloud`；云端必须 `cloud` |
| `APP_API_SCOPE` | `all` | `app` / `admin` / `all`；云端拆服务时不能为 `all` |
| `APP_SESSION_SECRET` / `APP_PHONE_SECRET` | 演示值 | 云端必须 ≥32 位、互不相同、不以 `local-demo-` 开头 |
| `APP_TRIAL_DEMO_PHONE` | `false` | `true` 时手机号只接受 19900000001–19900000099，可免微信手机号服务与人脸核身，适合内部试用 |
| `WECHAT_APP_ID` / `WECHAT_APP_SECRET` | 空 | `cloud` 模式换取手机号用 |
| `CQ_COS_BUCKET` / `CQ_COS_REGION` / `CQ_COS_SECRET_ID` / `CQ_COS_SECRET_KEY` | 空 | 云端图片存储，缺一个就启动失败 |
| `APP_ADMIN_USERNAME` / `APP_ADMIN_PASSWORD` | `admin` / 空 | 首次启动种子管理员 |

安全边界：`local` 模式信任 `X-Dev-User`，**只能本机用**；`cloud` 模式启动时会拒绝演示密钥、拒绝 `all` scope，避免误配上线。

---

## 接口概览

```
小程序  /api/app/v1
  auth/login  me  me/phone
  volunteers  volunteers/{id}  volunteers/{id}/verify  volunteer/me  volunteer/apply
  activities  activities/{id}/enroll  checkins  checkins/me
  reports  points  rewards  rewards/{id}  rewards/{id}/redeem  redeem-orders/me
  notices  articles  media/upload  media/url  media/avatar

后台    /api/admin/v1
  auth/login  dashboard
  reports  reports/{id}/review
  volunteers  volunteers/{id}/approve  volunteers/{id}/reject
  activities(CRUD)  checkins  points  notices  articles  rewards(CRUD)
  redeem-orders/{id}/verify  redeem-orders/{id}/cancel
  export/{reports|volunteers|redeem-orders}
```

统一响应 `{ code, msg, data, traceId }`，校验失败返回 400，权限 403，冲突 409。

---

## 数据与隐私

- 身份证：`AES-GCM` 密文 + `HmacSHA256` 指纹（用于查重），列表只返回掩码 `3101**********0019`
- 手机号：密文 + 掩码，导出时正则脱敏
- 图片：上传即重编码为 JPEG（≤2 MB、≤2000 万像素、长边 1600），顺带清掉 EXIF/GPS；读取走短时票据，不暴露真实路径
- 数据库字段、发票式导出都做了最小化：后台看不到明文证件号

---

## 已知限制

1. **管理后台只有产物**（`admin/dist`），没有源码，改后台界面需要重新拿到前端工程。
2. 本地默认 H2 内存库：**重启后新增的成员 / 报名 / 积分会清零**（演示数据每次重建），适合演示，不适合长期试用。
3. 人脸核身接口预留但未接入（返回 501 并提示开通腾讯云慧眼）；当前用「演示实名」跑通流程。
4. 积分口径目前是"每次签退 +10 分"，与需求文档里的"10 分/小时"不一致；每日上限、首次登记奖励、积分有效期尚未实现。
5. 导出目前只有三张表，缺"志愿时长"与"积分明细"两张。
6. 没有单元测试，CI 只做编译与类型检查。

## Roadmap

- [ ] 找回或重写管理后台前端源码
- [ ] 积分规则可配置：按小时折算、每日上限、有效期
- [ ] 导出补「志愿时长」「积分明细」两张表
- [ ] 一键部署到微信云托管（Dockerfile 已就绪，见 [docs/云托管部署.md](docs/云托管部署.md)）
- [ ] 人脸核身接入 + 实名审核留痕
- [ ] 单元测试与接口冒烟测试

---

## 参与贡献

欢迎 issue / PR，请先读 [CONTRIBUTING.md](CONTRIBUTING.md)；加协作者、保护 main、国内网络克隆、发版流程见 [docs/开源协作.md](docs/开源协作.md)。安全问题请按 [SECURITY.md](SECURITY.md) 私下反馈，不要在 issue 里贴身份证、手机号或密钥。

## License

[MIT](LICENSE) © 2026 创全志愿服务项目贡献者
