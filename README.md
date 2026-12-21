# 统一权限管理系统

当前实现版本见 [VERSION](docs/redesign/VERSION)（4.0.1）。结构化和 DDD 业务实现共用 HTTP 接口、存储端口、认证、Spring Data JPA 仓储及 MySQL 数据库，通过 `BACKEND_STRATEGY=structured` 或 `ddd` 选择；满血模型位于 `backend-full`，使用 Spring WebFlux + R2DBC + 响应式 Redis/Mongo。第三轮实现 RBAC2 基数/互斥/共现约束与开闭扩展、BCrypt 密码、AES-GCM 姓名电话、HMAC 用户与关系签名、MongoDB 审计日志、Redis 版本化授权缓存和满血响应式 API；角色为全局实体，部门经 `department_role` 定义可分配角色；约束与加密原语位于 `rbac-core`，函数式内核由三套实现共用。

## 课程验收

| 入口 | 检查内容 |
| --- | --- |
| [统一权限管理后台](http://113.44.144.119/platform/) | 登录与改密、部门树内串联成员/可分配角色/角色权限分支的授权操作、角色权限与继承、业务系统、约束与审计 |
| [课程项目管理系统](http://113.44.144.119/course/) | 教师和学生登录、我的课程、教师目录与菜单权限 |
| [JaCoCo 测试覆盖率报告](http://113.44.144.119/coverage/) | 平台后端网页报告；三个模块的行与分支覆盖率见 [测试汇总](docs/implementation/test-summary-4.0.1.json) |
| [Apifox 公开文档](https://3wq8lbigke.apifox.cn/) / [线上 Swagger](http://113.44.144.119/api-docs/) / [OpenAPI JSON](http://113.44.144.119/api-docs/openapi.json) | 38 项接口，含约束、改密、审计与批量身份权限接口；线上 Swagger 与 Apifox 公开文档已同步 |
| [概要设计说明书](docs/redesign/统一权限管理系统概要设计说明书-v4.0.1.pdf)（[AsciiDoc](docs/redesign/统一权限管理系统概要设计说明书.adoc)） / [需求与详细设计说明书](docs/redesign/统一权限管理系统需求与详细设计说明书-v4.0.1.pdf)（[AsciiDoc](docs/redesign/统一权限管理系统需求与详细设计说明书.adoc)） | 系统体系结构、领域模型、数据库表设计、功能、接口、UML、四模型比较与设计原则分析 |
| [满血模型健康检查](http://113.44.144.119/full-api/actuator/health) | 独立部署的 WebFlux + R2DBC 满血模型，返回 `UP` |
| [端到端演示录屏](docs/recordings/) | 权限后台与课程系统手工点击录屏（H.264，无音频） |
| [结构化完整包图](http://113.44.144.119/design/packages-full-structured.svg) / [DDD 完整包图](http://113.44.144.119/design/packages-full-ddd.svg) | 原尺寸四列 SVG，箭头旁标出调用、实现或数据读取 |
| [文档目录说明](docs/README.md) / [设计交付目录](docs/redesign/README.md) / [评分办法 V7](docs/OOAD_Grading_2026_V7.pdf) / [最终验收标准](docs/最终验收标准/1264.PNG) | 当前有效文档索引、PDF 与 StarUML 图稿、课程验收要求与最终检查表 |

### 第三轮检查点指引

| 检查要点 | 操作与入口 | 预期 |
| --- | --- | --- |
| 1. Docker Swarm 服务部署 | 在 Manager 执行「[怎么证明 Docker Swarm 已部署](#怎么证明-docker-swarm-已部署)」中的三条命令；部署证据见 [deployment-v4.0.1.json](docs/implementation/deployment-v4.0.1.json) | 三节点 `Ready / Active`，七项服务均 `1/1`，当前任务 `Running` |
| 2. 两套前端与运行数据 | 按「[两个系统怎么测](#两个系统怎么测)」操作；后端日志、Redis 与 MongoDB 查法见下文三节；证据见[第三轮验收演示](docs/implementation/第三轮验收演示.md)、[menu-layer-log-v4.0.0.txt](docs/implementation/menu-layer-log-v4.0.0.txt)、[redis-cache-v4.0.0.txt](docs/implementation/redis-cache-v4.0.0.txt)、[mongo-audit-v4.0.0.json](docs/implementation/mongo-audit-v4.0.0.json) | 页面和菜单可用；日志出现对应层调用；Redis 有版本与授权缓存键；MongoDB 有登录和拒绝审计记录 |
| 3. 需求规格与测试代码 | 查看[需求与详细设计说明书](docs/redesign/统一权限管理系统需求与详细设计说明书-v4.0.1.pdf)附录 A（需求规格与 R3-01 至 R3-20）、附录 B（[按功能编号查黑盒用例](docs/redesign/统一权限管理系统需求与详细设计说明书.adoc#blackbox-tests)、边界值、并发与故障矩阵）；测试代码位于 `rbac-core/src/test`、`backend/src/test`、`backend-full/src/test`、`frontend/src/*.test.ts`、`frontend/e2e/`；追溯与汇总见[测试追溯矩阵](docs/implementation/测试追溯矩阵.md)、[第六阶段-测试与用例矩阵](docs/implementation/第六阶段-测试与用例矩阵.md)、[test-summary-4.0.1.json](docs/implementation/test-summary-4.0.1.json) | 需求描述覆盖第三轮七项要求；backend 277 项、rbac-core 31 项、backend-full 60 项通过且覆盖率遗漏为 0；Playwright 56 项通过 |
| 4. 设计文档 | 查看[概要设计说明书](docs/redesign/统一权限管理系统概要设计说明书-v4.0.1.pdf)与[需求与详细设计说明书](docs/redesign/统一权限管理系统需求与详细设计说明书-v4.0.1.pdf)「总体架构设计与评估」「领域模型」「四模型比较」「GRASP 职责分配与双实现」「七大设计原则」章节；核对记录见 [document-check-v4.0.1.json](docs/implementation/document-check-v4.0.1.json) | 描述系统体系结构、领域模型、结构化/DDD/满血三种设计与函数式内核对比，以及开闭原则等七大设计原则与 GRASP 职责分配分析 |
| 5. 代码体系结构 | 运行 `python3 tooling/check-architecture.py`，沿 API、用例端口、业务层、仓储追踪三个实现 | API 依赖端口，DDD 领域类与共享约束不依赖基础设施 |
| 6. 结构化、DDD 与满血模型 | 查看[同一授权用例及 FullPower 职责对照](docs/redesign/统一权限管理系统概要设计说明书.adoc#_四模型比较)及[可编辑 UML](docs/redesign/assets/v33/rbac-spec.mdj) | 能说明规则由谁触发、授权状态由谁保存、事务在哪里 |
| 7. 约定 Spring 技术栈 | 在仓库根目录执行 `python3 tooling/check-architecture.py`，查看四个模块的 `pom.xml`；逐项核对见[第三轮检查审核清单](docs/implementation/第三轮检查审核清单.md) | 仅使用 Spring MVC、WebFlux、Spring Data JPA、MongoDB、R2DBC、Spring Cache、Spring Security，分层依赖检查通过 |

### 两个系统怎么测

下表使用课程环境的合成演示账号。权限后台填写「用户名」和「密码」（演示账号初始密码为手机号，登录后可在个人资料页修改），课程系统按角色入口填写工号或学号及密码。切换账号前先退出。课程页右上角选择「2026 秋季课程演示」。

| 系统与登录入口 | 用户名、工号或学号 | 密码 | 操作和预期结果 |
| --- | --- | --- | --- |
| 权限后台 | `admin` | `13800000000` | 点「业务系统」，看到统一权限管理后台和课程管理系统。点「权限目录」，在「所属系统」选课程管理系统，查看课程权限码。再点「用户」「角色」「部门」查看对应列表。点「约束」看到三条演示约束；给 `reviewer` 分配 `admin` 会提示违反互斥约束；在「角色」撤销 `reviewer` 的 `CV` 会提示违反共现约束。点「审计」查看登录与拒绝记录；个人资料页可测试改密校验。 |
| 课程系统 教师登录 | `ooad-load-2026-00001` | `19900000001` | 点「我的课程」和「统一身份联调演示课」，看到「身份联调演示班」。 |
| 课程系统 学生登录 | `ooad-load-2026-00191` | `19900000191` | 在「我的课程」打开同一门课，里程碑页显示「还没有里程碑」。 |
| 课程系统 教师登录 | `reviewer` | `13800000000` | 点「教师」和「添加教师」，展开「规模演示组织」和「总公司」，选「公司领导」。看到成员列表后点「取消」。 |
| 课程系统 教师登录 | `viewer` | `13800000000` | 「课程」「学期」禁用；点「教师」提示「没有权限调用该接口。」，添加教师按钮禁用。打开[教师管理页](http://113.44.144.119/course/admin/teachers)可复查。 |

两个系统均登记在权限平台。课程管理菜单向权限平台查询界面许可，两个教师账号用相同入口登录时，菜单状态随各自的 RBAC 授权变化。约束页三条演示数据来自 [round3-demo.sql](deploy/mysql/round3-demo.sql)。[第三轮验收演示](docs/implementation/第三轮验收演示.md) [权限后台端到端录屏](docs/recordings/01-权限后台端到端演示.mp4) / [课程系统端到端录屏](docs/recordings/02-课程系统端到端演示.mp4)

### 怎么证明 Docker Swarm 已部署

在 Swarm Manager `113.44.144.119` 上执行以下命令。

```sh
docker node ls
docker stack services rbac_v33
docker stack ps rbac_v33 --filter desired-state=running
```

`docker node ls` 显示三个节点都是 `Ready / Active`，其中 `course-manager` 为 `Leader`。当前服务列表为七项：`db`、`mongo`、`redis`、`rbac`、`full`、`course`、`web`，均为 `1/1`，任务列表显示当前任务为 `Running`。

| 服务 | 部署节点 | 内容 |
| --- | --- | --- |
| `rbac_v33_web` | `course-manager` | Nginx 发布 `/platform/`、`/course/`、`/api-docs/`、`/coverage/` |
| `rbac_v33_rbac` | `course-manager` | 统一权限后端（结构化/DDD） |
| `rbac_v33_full` | `course-manager` | 满血模型（WebFlux + R2DBC，`/full-api/`） |
| `rbac_v33_course` | `course-manager` | 课程管理后端 |
| `rbac_v33_redis` | `course-manager` | Redis 授权读缓存 |
| `rbac_v33_db` | `course-node1` | 两套应用使用的 MySQL |
| `rbac_v33_mongo` | `course-node1` | MongoDB 审计日志 |

两套网页的登录和页面操作可用来验证服务对外可用。当前部署版本为 4.0.1，迁移、回填与回滚步骤见[部署说明](deploy/README.md)，部署记录见 [deployment-v4.0.1.json](docs/implementation/deployment-v4.0.1.json)。

用户和角色两个用例各有结构化和 DDD 实现。Controller 通过下表的用例接口调用服务，配置 `BACKEND_STRATEGY` 在启动时选择实现。

| 用例接口 | 结构化 | DDD |
| --- | --- | --- |
| [UserUseCase](rbac-core/src/main/java/cn/edu/xmu/rbac/service/port/UserUseCase.java) | [StructuredUserService](backend/src/main/java/cn/edu/xmu/rbac/service/structured/StructuredUserService.java) | [DddUserService](backend/src/main/java/cn/edu/xmu/rbac/service/ddd/DddUserService.java) |
| [RoleUseCase](rbac-core/src/main/java/cn/edu/xmu/rbac/service/port/RoleUseCase.java) | [StructuredRoleService](backend/src/main/java/cn/edu/xmu/rbac/service/structured/StructuredRoleService.java) | [DddRoleService](backend/src/main/java/cn/edu/xmu/rbac/service/ddd/DddRoleService.java) |

### 切换菜单时怎么看 Logback

用 `admin` 登录权限后台。在 Swarm Manager 的另一个终端执行以下命令，保留终端窗口并依次点击网页菜单。每次点击后，在终端看同一时间段及同一请求线程上的日志。

```sh
rbac="$(docker ps -q --filter label=com.docker.swarm.service.name=rbac_v33_rbac)"
docker exec "$rbac" tail -n 0 -F /logs/rbac.log
```

| 页面操作 | 对应的后端请求 |
| --- | --- |
| 点「用户」 | `GET /api/users` |
| 点「角色」 | `GET /api/roles` |
| 点「部门」 | `GET /api/departments` |
| 点「业务系统」 | `GET /api/systems` |
| 点「权限目录」并选择一个系统 | `GET /api/systems/{systemId}/permissions` |
| 点「约束」 | `GET /api/constraints` |
| 点「审计」 | `GET /api/audit-logs` |
| 点「刷新权限」 | `GET /auth/me` |

点「用户」后，可在同一请求线程中找到下面四条日志。各层在调用返回时写日志，所以仓储先出现，Controller 最后出现。用 `Ctrl+C` 结束日志跟踪。

```text
[http-nio-8080-exec-4] layer operation=UserJpaRepository.findByDepartmentId(..) outcome=ok elapsedMicros=3932
[http-nio-8080-exec-4] layer operation=JpaManagementStore.users(..)                 outcome=ok elapsedMicros=6207
[http-nio-8080-exec-4] layer operation=StructuredUserService.list(..)             outcome=ok elapsedMicros=9972
[http-nio-8080-exec-4] layer operation=UserController.list(..)                    outcome=ok elapsedMicros=18096
```

满血模型的请求日志用同样方式查看：

```sh
docker service logs --tail 0 --follow rbac_v33_full
```

### 怎么看 Redis 与 MongoDB 数据

Redis 服务在 Manager 上。先在权限后台点「用户」或「刷新权限」产生授权缓存，再执行：

```sh
redis="$(docker ps -q --filter label=com.docker.swarm.service.name=rbac_v33_redis)"
docker exec "$redis" sh -c 'redis-cli -a "$(cat /run/secrets/redis_password)" --no-auth-warning DBSIZE; redis-cli -a "$(cat /run/secrets/redis_password)" --no-auth-warning --scan --count 20 | head -20'
```

结果包含版本键 `rbac:authz:cv`、`rbac:authz:uv:{userId}` 和带 TTL 的缓存键 `rbac:cache:v1:perm:*`、`rbac:cache:v1:roles:*`。

MongoDB 服务在 `course-node1`。在权限后台点「审计」可查看登录、授权变更、约束拒绝和完整性失败记录；也可在 `course-node1` 执行：

```sh
mongo="$(docker ps -q --filter label=com.docker.swarm.service.name=rbac_v33_mongo)"
docker exec "$mongo" sh -c 'mongosh -u rbac -p "$(cat /run/secrets/mongo_rbac_password)" --authenticationDatabase rbac_audit --quiet rbac_audit --eval "db.audit_log.countDocuments()"'
```

审计库为 `rbac_audit`，集合为 `audit_log`，`rbac` 与 `full` 服务写入同一集合。

## 本地检查

需要 Java 21、Maven 3.9、Node.js 24.15 以上及 Docker。

```sh
./tooling/generate-keys.sh
./tooling/test.sh
./tooling/test-full.sh
./tooling/e2e.sh
python3 tooling/check-architecture.py
python3 tooling/check-documents.py
./mvnw package -DskipTests
```

测试使用 Testcontainers 启动独立 MySQL、MongoDB 与 Redis，验证结构化、DDD 与满血模型的相同契约。`./tooling/test.sh` 覆盖三类约束、BCrypt/AES/HMAC、审计失败语义、缓存失效与故障注入、三策略契约、架构边界检查和前端检查；`./tooling/test-full.sh` 运行 `rbac-core` 与 `backend-full` 并检查 BlockHound 阻塞告警。`./tooling/e2e.sh` 另起一次性 MySQL/Mongo/Redis、平台后端、课程后端、平台 Vite 与课程 Vite，用 Playwright 从浏览器表单一路验证到数据库落库；用例分类和运行参数见 [前端端到端测试](frontend/e2e/README.md)。执行 `./mvnw clean verify` 可重跑测试，打开 `backend/target/site/jacoco/index.html` 看覆盖率。构建要求三模块行与分支均无遗漏，CloneFactory 生成代码沿用原先的统计排除规则。

后端契约按功能放在 [auth](backend/src/test/java/cn/edu/xmu/rbac/auth)、[user](backend/src/test/java/cn/edu/xmu/rbac/user)、[role](backend/src/test/java/cn/edu/xmu/rbac/role)、[catalog](backend/src/test/java/cn/edu/xmu/rbac/catalog)、[constraint](backend/src/test/java/cn/edu/xmu/rbac/constraint) 和 [audit](backend/src/test/java/cn/edu/xmu/rbac/audit)。同一包内的 `Structured*ContractTest` 和 `Ddd*ContractTest` 执行公共契约，`@DisplayName` 标注 `BB-功能编号-序号`。例如，部门分页的 `BB-DEPT-01-02` 位于 [CatalogContract.java](backend/src/test/java/cn/edu/xmu/rbac/catalog/CatalogContract.java)。所有用例均可从[说明书附录 B](docs/redesign/统一权限管理系统需求与详细设计说明书.adoc#blackbox-tests)跳到测试代码。

v4.0.1 测试结果（2026-12-21 复跑）：`backend` 277 项、`rbac-core` 31 项、`backend-full` 60 项全部通过，三模块行/分支遗漏均为 0，BlockHound 告警 0；结构化和 DDD 配置各通过 56 项 Playwright 测试，覆盖两套网页联调和课程 HTTP 契约。[线上 JaCoCo 报告](http://113.44.144.119/coverage/) [测试汇总](docs/implementation/test-summary-4.0.1.json) [测试与用例矩阵](docs/implementation/第六阶段-测试与用例矩阵.md) [测试追溯矩阵](docs/implementation/测试追溯矩阵.md) [第三轮检查审核清单](docs/implementation/第三轮检查审核清单.md)

## 运行

设置 `DB_URL`、`DB_USER`、`DB_PASSWORD`、`JWT_PRIVATE_KEY`、`JWT_PUBLIC_KEY` 后启动：

```sh
java -jar "backend/target/rbac-backend-$(cat docs/redesign/VERSION).jar"
```

第三轮另需 `APP_AES_KEY`、`APP_HMAC_KEY`（Base64 编码的 32 字节密钥，可用 `./tooling/generate-keys.sh` 生成）、`SPRING_DATA_REDIS_HOST`、`SPRING_DATA_REDIS_PORT` 与 MongoDB 连接配置。密钥参数使用 Spring Resource 路径，例如 `file:/绝对路径/private.pem`。默认令牌有效期为 30 分钟。Flyway 执行 V1 至 V13 迁移后，在空演示库手动导入 [演示 SQL](deploy/mysql/demo.sql) 和 [第三轮演示约束](deploy/mysql/round3-demo.sql)。启动后 `CryptoBackfill` 为历史用户生成 BCrypt 哈希、AES-GCM 密文与 HMAC 签名；执行 [verify-backfill-v4.sql](deploy/mysql/verify-backfill-v4.sql) 可核对六项计数均为 0。用户、部门、系统和权限定义由 SQL 维护，后台提供目录查询和完整角色授权、约束管理与审计查询。满血模型由 `backend-full` 独立启动，共用同一数据库、密钥、MongoDB 与 Redis，不执行迁移。

## 老师系统

```sh
./tooling/prepare-course.sh
./mvnw install -DskipTests
mvn -f .integrations/course-project-mgt/backend/pom.xml -s .mvn/settings.xml package -DskipTests
npm ci --prefix .integrations/course-project-mgt/web
VITE_API_BASE_URL=/course-api VITE_IDENTITY_BASE_URL=http://113.44.144.119 VITE_MOCK_ENABLED=false npm run build --prefix .integrations/course-project-mgt/web -- --base=/course/
```

老师仓库版本和补丁位于 `integrations/course-project-mgt/`。`rbac-integration` profile 接入教师和学生登录、各自的课程、教师目录、学期维护和课程审核。课程后端按本地工号或学号调用平台的 `POST /auth/login`。课程前端按 `VITE_IDENTITY_BASE_URL` 直连平台查询菜单许可与部门目录。

## 第三轮线上验收证据

[部署与现场复核](docs/implementation/deployment-v4.0.1.json)记录三节点七服务、权限后台菜单点击、课程师生登录、Logback 分层记录、Redis 授权缓存和 MongoDB 审计。每日演示按[第三轮验收演示](docs/implementation/第三轮验收演示.md)操作。v4.0.0 的日志、缓存及审计原始摘录仍可在[验收索引](docs/README.md#实施与验收证据)查阅。

## 部署与设计交付

`deploy/stack.yaml` 使用 Overlay 网络、Docker Secret 和持久卷。部署、演示数据导入、回填验证及回滚命令见[部署说明](deploy/README.md)。执行 `./tooling/build-design.sh` 可重建两份 PDF、AsciiDoc、黑白图稿及可编辑 StarUML 模型。 [设计交付目录](docs/redesign/README.md) [v4.0.0 实施记录](docs/implementation/实施记录-v4.0.0.md) [v4.0.0 整改报告](docs/implementation/整改报告-v4.0.0.md) [文档目录说明](docs/README.md)
