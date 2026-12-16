# 第九阶段：Swarm 部署与发布准备

本阶段完成 4.0.0 发布前的版本、配置、脚本、文档和本地构建准备。按本轮要求，**未执行远程 Swarm 部署、未更新线上 Apifox 文档**；检查后已实跑本地全量测试并提交 Git，等待部署发布。

## 1. 版本与镜像

- 版本 4.0.0 已同步到 `docs/redesign/VERSION`、根 `pom.xml`、`rbac-core/pom.xml`、`backend/pom.xml`、`backend-full/pom.xml`、`frontend/package.json` 与 `frontend/package-lock.json`。
- 本地已生成 `backend/target/rbac-backend-4.0.0.jar` 与 `backend-full/target/rbac-backend-full-4.0.0.jar`（`-Dmaven.test.skip=true package`）。
- `tooling/build-images.sh` 覆盖 `backend`、`backend-full`、`course`、`frontend` 四个构建，镜像名为 `rbac/backend:4.0.0`、`rbac/backend-full:4.0.0`、`rbac/course:4.0.0`、`rbac/web:4.0.0`，逐一检查 `Architecture=amd64`；MySQL 固定 `rbac/mysql:8.4.13-amd64`。
- MongoDB 使用 `docker.m.daocloud.io/library/mongo:8.0`，Redis 使用 `docker.m.daocloud.io/library/redis:7.4-alpine`。

## 2. Secret 与 Stack

Stack 已声明七个服务：`db`、`mongo`、`redis`、`rbac`、`full`、`course`、`web`，并使用以下外部 Secret：

`rbac_v33_mysql_root_password`、`rbac_v33_rbac_db_password`、`rbac_v33_course_db_password`、`rbac_v33_private_key`、`rbac_v33_public_key`、`rbac_v33_aes_key`、`rbac_v33_hmac_key`、`rbac_v33_mongo_root_password`、`rbac_v33_mongo_rbac_password`、`rbac_v33_redis_password`。

`tooling/generate-keys.sh` 生成本地 `.runtime/private.pem`、`public.pem`、`aes.key`、`hmac.key`；Mongo 与 Redis 密码建议使用十六进制随机值。密钥文件权限 600、目录权限 700，`.runtime/` 不进入 Git 和镜像。

Nginx 已配置 `/platform/`、`/course/`、`/design/`、`/api-docs/`、`/coverage/`、`/full-api/`、`/course-api/auth/` 与 `/course-api/` 路由。`/full-api/` 去前缀转发到 `full:8080`。

## 3. 迁移与回填准备

Flyway 迁移 V10（`rbac_constraint` 与权限）、V11（密码哈希、密文列与关系签名列）、V12（审计查询/导出权限）已随 `rbac` 镜像发布。应用启动后 `CryptoBackfill` 回填历史数据。

新增 `deploy/mysql/verify-backfill-v4.sql`，用于核对密码哈希、AES 密文、用户 HMAC、两类关系 HMAC，以及约束类型、作用域与参数结构，六项计数均应为 0。该文件已在 MySQL 8.4 上用 3 条合法约束与 9 条非法约束验证，非法行可被准确识别。`deploy/mysql/round3-demo.sql` 可幂等导入三条演示约束。

`deploy/README.md` 已补充 4.0.0 发布前命令、数据库迁移顺序、健康检查、故障演练范围与回滚步骤。回滚必须先恢复 MySQL 备份再切回 3.10.0 镜像。

## 4. 已完成检查

| 检查 | 结果 |
| --- | --- |
| `./tooling/test.sh` | 通过；`backend` 268 项、`rbac-core` 27 项、`backend-full` 58 项测试，三模块行/分支遗漏均为 0；Checkstyle、架构边界、拷贝产物检查通过；前端格式检查、8 项单测与生产构建通过 |
| `./tooling/test-full.sh` | 通过；BlockHound 阻塞告警 0，`rbac-core` 与 `backend-full` 行/分支遗漏均为 0，写入 `docs/implementation/blockhound.txt` |
| `python3 tooling/write-test-summary.py` | 由 `./tooling/test.sh` 在 4.0.0 实跑后重新生成 `test-summary-4.0.0.json` |
| `frontend` format:check / test / build | 通过，8 项单测通过 |
| `python3 tooling/check-architecture.py` | 通过 |
| `./mvnw -Dmaven.test.skip=true package` | 通过，生成两份 4.0.0 JAR |
| `python3 tooling/check-copy-artifact.py` | 通过 |
| `python3 tooling/build-api.py` | 通过，37 项操作、版本 4.0.0 |
| `python3 tooling/check-documents.py` | 通过，写入 `document-check-v4.0.0.json` |
| 回填验证 SQL | 在 MySQL 8.4 上用 3 条合法约束与 9 条非法约束验证，`invalid_constraint_rows` 准确识别 9 条非法行 |

## 5. 部署前仍需执行（未执行）

1. 如需要前端端到端证据，运行 `./tooling/e2e.sh`（本轮按要求暂不执行）。
2. 运行 `./tooling/prepare-course.sh`、构建课程后端 JAR，并执行 `RBAC_PUBLIC_URL=http://113.44.144.119 ./tooling/build-images.sh` 构建并核对 amd64 镜像。
3. 在 Manager 检查可用内存（limits 合计 1984 MiB，高于 1800 MiB 节点内存），按 `Round3-Plan/09-Swarm部署与发布.md` 第 4 节准备预案；创建或核对 10 个 Secret，备份 MySQL。
4. 按 `deploy/README.md` 迁移顺序部署并等待健康，执行三策略验收、压测与故障演练，写入 `acceptance-v4.0.0-*.json`、`benchmark-*.json`、`fault-*-v4.0.0.json`、`deployment-v4.0.0.json`。
5. 发布后同步 Swagger 与 Apifox 公开文档，核对 4.0.0 方法、路径和错误码。
