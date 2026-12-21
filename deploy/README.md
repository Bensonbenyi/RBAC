# 部署与验收

当前采用已有三节点 Docker Swarm，辅助节点保存备份并执行压测。实际服务入口、资源、检查结果见 [部署记录](../docs/implementation/deployment-v4.0.1.json) 与 [v4.0.0 整改报告](../docs/implementation/整改报告-v4.0.0.md)。

## 构建

构建主机需要 Java 21、Docker、Node.js 24.15 和 Maven 3.9。教师仓库由固定提交及补丁准备。

```sh
./tooling/prepare-course.sh
./tooling/test.sh
./mvnw install -DskipTests
mvn -f .integrations/course-project-mgt/backend/pom.xml -s .mvn/settings.xml package -DskipTests
RBAC_PUBLIC_URL=http://113.44.144.119 ./tooling/build-images.sh
```

构建工具将课程前端的业务地址设为 `/course-api`，身份地址通过 `RBAC_PUBLIC_URL` 传给 `VITE_IDENTITY_BASE_URL`。它按 `docs/redesign/VERSION` 标记 amd64 镜像 `rbac/backend`、`rbac/backend-full`、`rbac/course` 和 `rbac/web`。MySQL 使用 `rbac/mysql:8.4.13-amd64`。将前四个镜像载入 Manager，将 MySQL 镜像载入数据库 Worker。当前 Stack 使用节点本地镜像。

## 初始化与部署

在 Manager 创建以下外部 Secret。`SECRET_DIR` 指向权限为 700 的凭据目录，其文件权限为 600；文件保存各自的值。

```sh
for name in mysql_root_password rbac_db_password course_db_password private_key public_key aes_key hmac_key mongo_root_password mongo_rbac_password redis_password; do
  docker secret create "rbac_v33_$name" "$SECRET_DIR/$name"
done
```

`private_key`、`public_key` 是同一组 RSA PEM；`aes_key`、`hmac_key` 是 Base64 编码的 32 字节密钥，四者均可由 `tooling/generate-keys.sh` 生成到 `.runtime/`，该目录已被 `.gitignore` 排除。两个 Mongo 密码使用 `openssl rand -hex 24` 一类只含十六进制字符的随机值，避免连接串转义问题。`redis_password` 同样建议使用十六进制随机值，Redis 只保存可重建的授权缓存，不持久化。密钥只从 Docker Secret 挂载到 `/run/secrets/`，不写入镜像、仓库和日志。`demo_phone` 是合成演示账号手机号。MySQL 首次启动脚本分别创建 `rbac`、`course_project` 数据库及专用账号，数据库迁移由应用启动执行，随后 Hibernate 校验 Spring Data JPA 的实体映射。`mongo` 首次启动时从 Secret 读取 root 密码，创建 `rbac_audit` 库及只含 `readWrite` 的应用账号；`rbac` 与 `full` 服务入口从同一 Secret 拼接连接串。`redis` 从 Secret 读取密码，不持久化，重启后缓存自然回源 MySQL。已有卷沿用原数据库和密码；Secret 变更需要同步数据库账号。

给数据库节点标记 `rbac.db=true`，然后在 Manager 的仓库根目录部署。

```sh
docker node update --label-add rbac.db=true course-node1
RBAC_VERSION="$(cat docs/redesign/VERSION)" RBAC_ALLOWED_ORIGINS=http://113.44.144.119 \
  docker stack deploy --resolve-image never -c deploy/stack.yaml rbac_v33
docker stack services rbac_v33
```

先部署 `mongo`、`redis` 并等待健康，再部署 `rbac`，避免启动回填期间审计和缓存依赖抖动。首次发布可暂不启动 `full`，待 `rbac` 完成 Flyway V10–V13 迁移和 `CryptoBackfill` 回填后再启动。默认 `BACKEND_STRATEGY=structured`。设置为 `ddd` 后重部署，可同时选择平台与教师应用各自的 DDD 实现。两种实现使用相同接口和数据库。满血模型独立为 `full` 服务，使用 `rbac/backend-full` 镜像、R2DBC 连接权限库，与 `rbac` 共用 Flyway 迁移后的表、JWT/AES/HMAC Secret、Mongo 审计集合和 Redis 版本键；它不执行迁移，启动时验证关键表和列存在后对外提供 `/full-api/` 入口。Stack 更新为 stop-first；等待新任务的环境与 health 都符合目标配置，再执行验收。入口 `/platform/`、`/course/`，反向代理将 `/course-api/auth/*` 转到平台认证接口，其余 `/course-api/*` 去掉前缀后交给教师后端；`/full-api/*` 去掉前缀后转发给满血模型。

集群节点不能直连 Docker Hub，`mongo:8.0` 与 `redis:7.4-alpine` 从 `docker.m.daocloud.io` 镜像源拉取。

`redis` 服务与 `rbac` 应用同节点，使用 `redis:7.4-alpine`，密码来自 Secret，`maxmemory 96mb`、`volatile-lru`，不持久化。授权缓存与版本键都在 Redis 中；Redis 重启后缓存自然回源 MySQL。`rbac` 与 `full` 容器入口从 `/run/secrets/redis_password` 导出 `SPRING_DATA_REDIS_PASSWORD`，Stack 只声明主机、端口和 TTL。Redis 读失败时鉴权自动回源数据库，写请求探活失败返回 503，恢复后递增目录版本并丢弃旧键。

Manager 上权限后端容器的内存上限为 768 MiB，课程后端为 512 MiB。权限后端的 Java 堆上限为 192 MiB，类元数据和代码缓存上限分别为 192 MiB 和 64 MiB；容器上限为堆、类元数据、JIT 和线程栈预留空间，并覆盖首次启动为 1 万演示用户生成 BCrypt 哈希的开销。Manager 上 `redis`、`rbac`、`full`、`course`、`web` 的 limits 合计 1984 MiB，高于 1800 MiB 节点内存；reservations 合计 1104 MiB，可以调度。部署前检查 Manager 可用内存，若不足按 `Round3-Plan/09-Swarm部署与发布.md` 第 4 节预案，首次回填或验收期间暂不启动 `course`，或把 `full` 调度到第三节点。

`RBAC_ALLOWED_ORIGINS` 是逗号分隔的课程网页来源，填写协议、主机和端口。身份接口支持带 `Authorization` 的跨域 GET、POST 和对应的 OPTIONS 预检。正式请求按令牌和 RBAC 授权执行。老师仓库的前端和后端可分别使用同一个公布的权限平台基址配置 `VITE_IDENTITY_BASE_URL` 和 `IDENTITY_BASE_URL`。

应用完成 Flyway 迁移后，在数据库 Worker 借助 MySQL 容器导入演示数据。空平台库先执行 `deploy/mysql/demo.sql`。课程库执行 `integrations/course-project-mgt/demo-data.sql`，再跨库执行 `integrations/course-project-mgt/link-demo-teachers.sql`。已有演示库升级时从课程数据和教师关联两步开始。关联脚本将演示工号与平台用户名对齐，确保课程的 `POST /login` 能找到本地教师。`demo.sql` 仍写入明文姓名、电话和空密码哈希；`rbac` 服务启动时由 `CryptoBackfill` 加密并生成 BCrypt 哈希，因此导入后需要重启 `rbac` 服务再验收。回填不可逆：回滚到旧镜像前必须先恢复备份，旧代码不能读取 `v1:` 密文。

```sh
db="$(docker ps -q --filter label=com.docker.swarm.service.name=rbac_v33_db)"
docker exec -i "$db" sh -c 'MYSQL_PWD="$(cat /run/secrets/mysql_root_password)" exec mysql -uroot --default-character-set=utf8mb4 rbac' < deploy/mysql/demo.sql
docker exec -i "$db" sh -c 'MYSQL_PWD="$(cat /run/secrets/mysql_root_password)" exec mysql -uroot --default-character-set=utf8mb4 course_project' < integrations/course-project-mgt/demo-data.sql
docker exec -i "$db" sh -c 'MYSQL_PWD="$(cat /run/secrets/mysql_root_password)" exec mysql -uroot --default-character-set=utf8mb4' < integrations/course-project-mgt/link-demo-teachers.sql
```

需要演示基数、互斥和共现约束时，再向平台库导入 `deploy/mysql/round3-demo.sql`。该文件只插入三条可删除的演示定义，重复执行保持幂等。

```sh
docker exec -i "$db" sh -c 'MYSQL_PWD="$(cat /run/secrets/mysql_root_password)" exec mysql -uroot --default-character-set=utf8mb4 rbac' < deploy/mysql/round3-demo.sql
```

Flyway V5 移除旧管理码和会话的目标系统列，V6 清理两类只读目录的五个旧按钮权限，V7 把已有权限的显示名改为中文，V8 补齐课程系统其余 20 项权限的显示名，V9 补齐课程系统 34 项权限目录（18 个 API 码与 16 个 UI 码，只补目录、不授予角色），V13 新建 `department_role` 并迁移 `role.department_id`。请求从已验签的 JWT 读取目标系统，沿用旧会话的 jti、账号、到期时间及撤销状态。

## API 文档同步

Swarm 发布并在线上确认 OpenAPI 版本与 `docs/redesign/VERSION` 一致后，在 Apifox 的「统一权限管理系统」项目中，将 [线上 OpenAPI](http://113.44.144.119/api-docs/openapi.json) 导入当前 RBAC 模块。按请求方法和路径覆盖已有接口，沿用原模块和分享链接。将本版已下线的接口及专用模型移入回收站。

更新模块名称、OpenAPI Info 版本和公开站点标题。匿名打开公开文档，逐项与 `docs/api/openapi.json` 核对方法和路径，并抽查本版变更的请求或响应。 [Apifox 公开 API 文档](https://3wq8lbigke.apifox.cn/)

## 规模演示数据

完成前述三个种子 SQL 后，在构建机运行 `APP_AES_KEY=file:.runtime/aes.key BCRYPT_COST=8 python3 tooling/build-demo-directory.py .runtime/demo-directory.sql`（预计算路径需要 Python 的 `bcrypt` 与 `cryptography` 包）。生成的 SQL 从两份课程表格保留组织关系与员工归属，并生成 10,000 组合成账号和凭据。总公司 190 人分配本部门的 `teacher` 角色，其余 9,810 人分配 `student`。工号或学号沿用用户名，课程库 `user_id` 按实际平台主键绑定。脚本在同一事务写入两库，重复执行时保留已有匹配记录。设置 `APP_AES_KEY` 时，脚本直接生成 AES 密文和 BCrypt 哈希，启动回填只补 HMAC，避免 10,000 次 BCrypt；未设置时退回明文，由启动回填完成加密和哈希，耗时更长。合成账号的初始密码等于各自手机号；导入后仍需重启 `rbac` 服务完成 HMAC 补签。

```sh
docker exec -i "$db" sh -c 'MYSQL_PWD="$(cat /run/secrets/mysql_root_password)" exec mysql -uroot --default-character-set=utf8mb4 rbac' < .runtime/demo-directory.sql
```

## 手动备份与恢复

在数据库 Worker 执行 `bash deploy/backup.sh` 导出两个数据库。需要恢复时，在选定的 MySQL 实例导入备份，再核对账号、授权关系和两套系统的登录。要继续验证原有会话和读取已有密文，应用需使用备份前的 JWT 签名密钥及 AES/HMAC 密钥；换密钥会使旧会话失效，AES 密钥不一致会导致密文无法解密。

```sh
gzip -dc /绝对路径/所选备份.sql.gz | docker exec -i "$db" sh -c 'MYSQL_PWD="$(cat /run/secrets/mysql_root_password)" exec mysql -uroot --default-character-set=utf8mb4'
```

## 测量

从辅助节点发送固定负载：

```sh
python3 tooling/benchmark.py --base http://入口地址 --strategy structured --concurrency 8 --output structured.json
```

脚本从环境变量 `RBAC_DEMO_PHONE` 读取合成手机号，报告保存指标和状态分布，令牌留在进程内。更换业务策略后等待新任务健康，再在相同数据、资源及日志配置下重复。当前测量使用公网 HTTP、每请求一个客户端连接，单轮 100 次预热及 1,000 次计时请求。


## 发布前检查与回滚

发布前在构建机执行以下检查，所有结果归档到 `docs/implementation/`：

```sh
./tooling/prepare-course.sh
./tooling/test.sh
./tooling/test-full.sh
./tooling/generate-keys.sh
RBAC_PUBLIC_URL=http://113.44.144.119 ./tooling/build-images.sh
python3 tooling/build-api.py
python3 docs/redesign/tools/bundle.py
```

将 `docs/redesign/VERSION` 的版本号用于 `rbac/backend`、`rbac/backend-full`、`rbac/course` 和 `rbac/web` 镜像，均核对 `Architecture=amd64`；MySQL 使用 `rbac/mysql:8.4.13-amd64`，MongoDB `docker.m.daocloud.io/library/mongo:8.0`，Redis `docker.m.daocloud.io/library/redis:7.4-alpine`。前四个镜像载入 Manager，MySQL 镜像载入数据库 Worker。

数据库迁移顺序：

1. 执行 `bash deploy/backup.sh` 备份 MySQL 两库。
2. 部署 `mongo`、`redis` 并等待健康。
3. 部署 `rbac`（首次发布可暂不启动 `full`），等待 Flyway V10、V11、V12、V13 执行，应用启动后 `CryptoBackfill` 完成 BCrypt、AES 与 HMAC 回填。
4. 在数据库 Worker 执行 `deploy/mysql/verify-backfill-v4.sql`，六项计数均为 0：五个回填项分别核对密码哈希、AES 密文（`v1:` 前缀）、用户 HMAC、用户角色 HMAC 与角色权限 HMAC；`invalid_constraint_rows` 按约束类型、作用域和参数结构检查 `rbac_constraint`。

5. 按需导入 `deploy/mysql/round3-demo.sql` 演示约束；已有用户不重复导入 `demo.sql`。
6. 启动 `full`，确认 `/full-api/actuator/health`。
7. 部署 `web`，确认 `/platform/`、`/course/`、`/api-docs/`、`/full-api/` 入口。
8. 执行 `smoke.py`、三策略 `acceptance.py`、压测与故障演练，登记证据文件。

健康检查：

```sh
curl -fsS http://113.44.144.119/full-api/actuator/health
docker ps --filter label=com.docker.swarm.service.name=rbac_v33_rbac --format '{{.Status}}'
docker ps --filter label=com.docker.swarm.service.name=rbac_v33_full --format '{{.Status}}'
docker exec "$(docker ps -q --filter label=com.docker.swarm.service.name=rbac_v33_mongo)" \
  mongosh --quiet --eval 'db.adminCommand({ping:1})'
docker exec "$(docker ps -q --filter label=com.docker.swarm.service.name=rbac_v33_redis)" \
  sh -c 'redis-cli -a "$(cat /run/secrets/redis_password)" ping'
```

`rbac` 后端的 `/actuator/health` 只在容器内监听，由容器健康检查访问，Nginx 不对外代理该路径；外部查看 `rbac` 状态使用容器状态或业务接口（如 `POST /auth/login`）。

故障演练覆盖停止 Mongo、停止 Redis（读与写路径）、Redis 失效递增失败、SQL 篡改关系、停止 MySQL、停止 full。回滚步骤如下：

1. 恢复备份到 MySQL：`gzip -dc /绝对路径/备份.sql.gz | docker exec -i "$db" sh -c 'MYSQL_PWD="$(cat /run/secrets/mysql_root_password)" exec mysql -uroot --default-character-set=utf8mb4'`。
2. 将 `RBAC_VERSION` 改回 `3.10.0` 并部署旧镜像。
3. 移除 `mongo`、`redis`、`full` 服务或保留不挂载；旧代码不读取这些服务。
4. 旧代码无法读取 `v1:` 密文，必须先恢复备份再切回旧镜像；只回退镜像会导致登录失败。
5. 回滚后重跑 v3.10 冒烟，确认两个系统可用。
