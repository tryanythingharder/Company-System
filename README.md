# Company-System

小公司（模具加工/零件加工）管理系统：项目与阶段进度、收支流水、往来单位、账号与审计。

## 技术栈

| 部分 | 技术 |
|---|---|
| 后端 `pig/` | Java 17 / Spring Boot / MyBatis-Plus / MySQL 8 / Redis，基于 [pig-mesh/pig](https://github.com/pig-mesh/pig) 二开 |
| 前端 `pig-ui/` | Vue 3.5 / Element Plus / Vite，基于 [pig-mesh/pig-ui](https://github.com/pig-mesh/pig-ui) 二开 |
| 数据库 | MySQL 8，初始化脚本在 `pig/db/` |

## 目录

```
pig/                  后端（单体 pig-boot，网关前缀 /admin）
  pig-boot/           业务服务：项目、阶段、流水、采购、更正、审计
  db/                 建库脚本与迁移
  docker/             容器与反代配置
pig-ui/               前端
  src/views/mold/     业务页面：项目、阶段、流水、采购、更正
docker-compose-spike.yml   本地依赖（MySQL / Redis）
maven-settings.xml         Maven 镜像配置
deploy/                    生产栈（MySQL / Redis / 后端 / nginx）与端到端测试脚本
docs/                      生产就绪评估、交接文档
```

## 生产部署与文档

`deploy/` 下是一套可直接跑的生产栈，四个容器，只暴露 nginx：

```bash
./deploy/gen-secrets.sh                                    # 生成 deploy/.env（随机密钥，600 权限，不入库）
docker compose -f deploy/docker-compose.prod.yml up -d --build
```

- 部署、发版、备份恢复、密钥轮换：`deploy/README.md`
- 生产就绪评估、已整改与未整改清单：`docs/PRODUCTION_READINESS.md`
- 接手先看（现状、代码约定、测试怎么跑、踩过的坑）：`docs/HANDOFF.md`
- 持续集成：`.github/workflows/ci.yml`，每次推送自动跑后端单测与前端构建，红叉不要合并

## 本地启动

```bash
# 依赖
docker compose -f docker-compose-spike.yml up -d

# 后端
cd pig && mvn -pl pig-boot -am package -DskipTests=false
java -jar pig-boot/target/pig-boot.jar --spring.profiles.active=m2

# 前端
cd pig-ui && npm install && npm run dev
```

默认后端监听 `9999`，context-path `/admin`；前端开发代理指向该地址。

## 权限模型

固定六角色：`OWNER`（老板）、`FINANCE`（财务）、`PM`（项目负责人）、`PROGRAMMER`（编程）、`MACHINIST`（操机）、`VIEWER`（只读）。

可见性规则（已与业主确认，属有意设计，不是漏洞）：

- **项目全员可见**：任务不指派到个人，所有登录员工都能看全部项目、阶段与异常。后端 `requireProjectRead` 不按成员过滤，安全审计里"可读他人项目"一项按此关闭。
- **金额与财务附件只限老板、财务**：持有 `mold:cash:viewAll` 的角色（老板、财务）看全公司收支、采购金额与财务附件；其余角色只看自己录入的（`created_by`）。报表与事件流的财务数据同口径判定。

## 说明

- 本仓库只含源码与配置，不含内部文档、验收脚本、构建产物与运行数据。
- 上游 pig / pig-ui 采用 Apache License 2.0，本仓库保留其许可证文件。
- 配置中的数据库口令为本地开发默认值，部署时请通过环境变量覆盖（`MOLD_AUTH_CLIENT_SECRET` 等）。

## 部署到服务器前必须改的三处

仓库里的口令都是占位/开发默认值，直接部署会登录失败或明文暴露：

1. **前端** `pig-ui/.env.production` 的 `VITE_OAUTH2_PASSWORD_CLIENT`：仓库里是 `change-me`，须改成 `客户端ID:密钥`（例如 `mold:<你的密钥>`），否则登录恒 401。
2. **后端** 生产用 `--spring.profiles.active=m2,prod`，必须注入环境变量 `MOLD_AUTH_CLIENT_SECRET`（同一密钥）。缺这个变量应用会直接启动失败，这是有意的 fail-fast。
3. **数据库/Redis** 口令：`application-m2.yml` 与 `docker-compose*.yml` 里是 `root`，上线前改掉；Redis 若对外开放必须设 `requirepass`。

密钥只用 `A-Za-z0-9_-`（base64url）。实测含 `+` 时 Spring Authorization Server 的客户端认证恒失败 `invalid_client`。轮换用 `pig/db/rotate-mold-client-secret.sh`，改完记得清 Redis 里的 `pig_oauth:client:details::<clientId>`，否则仍按旧密钥比对。

## 初始化数据库

业务库名为 `mold_dev`。`pig/db/init-mold-db.sh` 依次导入：Pig 基础表（`pig.sql`，库名自动改写为 `mold_dev`）、业务表（`mold_schema.sql`）、角色与菜单种子（`mold_pig_bridge.sql`）、OAuth 客户端与权限补丁。

```bash
cd pig/db
MYSQL_PWD='<数据库口令>' ./init-mold-db.sh
```

完成后默认管理员为 `admin / 123456`，首次登录后立即改密，并用它建一个自己的 `OWNER` 账号。脚本会重建表结构，**不要对已有数据的库执行**。

前端构建：`cd pig-ui && npm install && npm run build`；`dist/` 交给 Nginx，SPA fallback 到 `index.html`，`/api` 反代到后端并映射到 `/admin`（`/api/admin/auth/login` → `http://127.0.0.1:9999/admin/auth/login`）。
