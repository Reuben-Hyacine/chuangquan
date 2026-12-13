# 参与贡献

感谢你来加功能。这个项目同时包含小程序、Java 服务端和预构建后台，改动前先花 5 分钟读完这份说明，能省掉一轮来回。

## 环境

| 组件 | 版本 | 备注 |
| --- | --- | --- |
| JDK | 17 | 服务端编译目标就是 17 |
| Maven | 3.9+ | 也可以直接在 IntelliJ IDEA 里跑 |
| Node.js | 18+ | 只用于小程序 TypeScript 类型检查 |
| 微信开发者工具 | 最新稳定版 | 导入 `miniprogram/` 目录 |

Windows 用户直接双击 `启动后端.cmd` 即可，原理见 [docs/本地开发启动.md](docs/本地开发启动.md)。

## 分支与提交

- `main` 永远可运行，不直接 push（新仓库请在 Settings → Branches 里给 `main` 加保护）
- 分支命名：`feat/积分按小时`、`fix/打卡围栏偏移`、`docs/部署说明`
- 提交信息用 `类型: 简述`，类型取 `feat` / `fix` / `refactor` / `docs` / `chore` / `test`

```
feat: 签退按小时折算积分
fix: 围栏半径单位换算错误
docs: 补云托管环境变量说明
```

## 提 PR 前

1. `cd backend && mvn -B -DskipTests package` 能过
2. `npx tsc -p miniprogram/tsconfig.json` 无报错
3. 本地跑一遍你改到的链路（上报 / 报名 / 打卡 / 兑换 / 审核），截图放 PR 里
4. 改了接口就同步更新 `README.md` 的接口概览
5. 不要提交 `.env`、任何真实身份证 / 手机号、`.build/`、`.tools/`、`backend/target/`

CI 会自动跑编译和类型检查，红了先本地复现。

## 代码约定

**Java**

- 4 空格缩进，不用 Lombok，不用 `var` 满天飞
- 所有出参统一 `{code,msg,data,traceId}`，抛 `ApiException(status, msg)` 而不是自己拼 JSON
- 数据库操作沿用 `Db.java` 的 JDBC 封装，别引 JPA / MyBatis 进来增加部署体积
- 数值、文本入参一律走 `Input.java` 校验，避免手写 if-else

**小程序 TypeScript**

- `strict` 已开，禁止 `any` 逃逸（`wechat.d.ts` 里补类型）
- 网络请求只走 `shared/api.ts`，页面里不直接 `wx.request`
- 展示层文案、日期格式化、状态映射放 `shared/presentation.ts`
- 样式复用 `app.wxss` 里的 `.card` / `.button` / `.input`，页面 wxss 只写差异

**数据库**

- 表结构只改 `backend/src/main/resources/schema.sql`，同时保持 H2 与 MySQL 8 都能执行
- 加字段要兼容老库：参考 `Migration.java` 里的 `ADD COLUMN` 判断写法
- 唯一约束先想清楚业务含义（例如"同一活动同一成员只能报一次"）

## 目录职责

| 路径 | 放什么 |
| --- | --- |
| `backend/src/main/java/cn/chuangquan/*Controller` | 只做参数解析、权限、调用 service |
| `.../CommunityService` | 志愿者、活动、打卡、上报等核心业务与事务 |
| `.../RewardsService` | 积分、礼品、兑换、核销 |
| `.../StreetService` | 后台看板、内容管理、Excel 导出 |
| `.../media` | 上传、票据、图片重编码 |
| `miniprogram/pages/*` | 一个页面一个目录，ts + wxml + wxss 同名 |
| `admin/dist` | 预构建产物，不要手改，改源代码后重新构建覆盖 |

## 沟通

- 功能想法先开 issue，写清"谁在什么场景下用、现在卡在哪"
- 涉及数据结构变更（尤其是身份证、手机号、积分）先讨论再动手
- 隐私相关改动请在 PR 描述里明确说明数据流向
