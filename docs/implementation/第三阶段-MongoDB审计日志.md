# 第三阶段：MongoDB 审计日志

基线为 v3.10.0。后端新增 Spring Data MongoDB，审计事件写入 `audit_log` 集合；结构化与 DDD 两种策略共用同一记录器、查询服务和 HTTP 契约。

![审计写入与查询流程](../assets/m3-audit-flow.svg)

## 1. 写入链路

`AuditRecorder` 由 `MongoAuditRecorder` 实现。业务用例在事务内调用，顺序是：业务校验、清洗并插入审计文档、写 MySQL、提交事务。Mongo 插入抛异常时记录器抛出 `AuditUnavailableException`，`ApiErrors` 映射为 503 `AUDIT_UNAVAILABLE`，Spring 回滚 MySQL 事务。

`AuditSanitizer` 统一执行字段白名单、手机号掩码、JWT 整值替换和 1,000 字符截断。`before`/`after` 只接受角色、权限、约束的主键与编码，不写姓名、手机号全文、密码哈希、密钥、令牌或请求体原文。

| 事件 | 写入位置 | 结果 |
| --- | --- | --- |
| `LOGIN_SUCCESS` | `AuthService.login`，保存会话后 | SUCCESS |
| `LOGIN_FAILURE` | 凭据错误或无登录许可 | DENY |
| `LOGOUT` | 撤销会话后 | SUCCESS |
| `PASSWORD_CHANGED` | 更新密码并撤销其他会话后 | SUCCESS |
| `USER_ROLE_ASSIGNED` / `_REVOKED` | 两种用户服务的写入前后 | SUCCESS 或约束拒绝 DENY |
| `ROLE_PERMISSION_GRANTED` / `_REVOKED` | 两种角色服务的写入前后 | SUCCESS 或约束拒绝 DENY |
| `ROLE_INHERITANCE_ADDED` / `_REMOVED` | 继承边增删后 | SUCCESS |
| `CONSTRAINT_CREATED` / `_UPDATED` / `_DELETED` | 约束管理服务 | SUCCESS |
| `AUTHORIZATION_DENIED` | `AccessPolicy` 的权限与部门检查、`BearerFilter` 的目标系统检查 | DENY |
| `INTEGRITY_VIOLATION` | `DataIntegrityGuard` 验签失败 | ERROR |

登录失败也要留痕。Mongo 不可用时返回 503，而不是先返回 401；这是需求 7.3 的取舍。审计存储故障本身无法写入 Mongo，`MongoAuditRecorder` 用 Logback 记录 `AUDIT_UNAVAILABLE`、事件类型和 `requestId`，不记录业务载荷。

## 2. 事务边界

MySQL 和 MongoDB 没有共享事务，本轮采用“先写 Mongo、后提交 MySQL”。

- 审计失败：MySQL 回滚，接口返回 503，登录不返回令牌。
- MySQL 提交失败：Mongo 会留下一条成功事件。用 `requestId` 可定位这类孤儿记录；本轮不做补偿或分布式事务。
- 反向顺序不采用，因为无法满足“审计不可用时管理变更不得提交”。

## 3. 查询与导出

权限码为 `audit.view` 和 `audit.view.all`，菜单码为 `ui.audit`，由 Flyway V12 登记。`audit.view` 只能查询 `scopeDepartmentId` 等于本人部门的记录；`audit.view.all` 可跨部门，并且是唯一能看到系统级事件的权限。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/audit-logs` | 时间、类型、结果、操作者、目标筛选，`page` 从 0 开始，`size` 1 至 100 |
| `GET` | `/api/audit-logs/export` | 同一筛选条件，`format=csv`，上限 10,000 行，空结果也返回表头 |

`from` 晚于 `to` 返回 400；操作者既按登录账号也按数字编号匹配；结果按 `occurredAt` 倒序。CSV 列固定为 `occurredAt,eventType,outcome,actorId,actorUsername,actorDepartmentId,targetSystem,action,targetType,targetId,reasonCode,requestId`，不导出 `before`/`after`。

前端新增 `/audit` 页面，默认最近 24 小时。结束时间按所选分钟的最后毫秒处理，避免默认筛选漏掉当分钟事件。导出使用 `fetch` 读取 Blob，不复用 JSON 请求层。

## 4. 部署

`deploy/stack.yaml` 增加 `mongo` 服务、`mongo_data` 卷和两个外部 Secret。

```sh
for name in mongo_root_password mongo_rbac_password; do
  docker secret create "rbac_v33_$name" "$SECRET_DIR/$name"
done
```

`deploy/mongo/mongo-entrypoint.sh` 从 Secret 读取 root 密码，交给官方入口初始化，并创建只拥有 `rbac_audit` 读写权限的 `rbac` 账号。`rbac` 容器入口再用同一 Secret 拼接 `SPRING_MONGODB_URI`，密码不写入 Stack 文件。先部署 `mongo`，健康后再部署 `rbac`。

本地运行需要 `docker run -p 27017:27017 mongo:8.0`，默认 URI 为 `mongodb://localhost:27017/rbac_audit`。测试和 `tooling/e2e.sh` 使用独立 Mongo 容器，结束后清理。

## 5. 验证

- 后端 `./mvnw -pl backend verify`：194 个测试通过，JaCoCo 行覆盖与分支覆盖遗漏数均为 0。
- 结构化与 DDD 各有审计契约测试，覆盖登录成功/失败、改密、退出、用户角色、角色权限、继承、约束拒绝、完整性失败、时间边界、分页、导出上限和部门隔离。
- `AuditFaultContractTest` 用故障记录器验证：审计不可用时角色分配返回 503 且 MySQL 无关联，登录返回 503 且不产生新会话。
- Playwright 47 个用例通过，覆盖审计页筛选与 CSV 下载；`tooling/e2e.sh` 同时启动 MySQL、Mongo、后端与 Vite。
- 修复了两条旧断言：权限目录从 20 项增至 23 项；超过 72 字节的密码现在按密码策略返回 400。

## 6. 审查修正

外部审查后补了四处：

- 顶层 `actorUsername`、`targetSystem`、`targetId`、`reasonCode` 也经过手机号和 JWT 脱敏；退出事件不再保存会话 ID 全文。
- CSV 字段若以 `= + - @` 或制表符开头，前置单引号，避免 Excel 公式注入。
- 查询和导出遇到 Mongo 数据访问异常统一转成 503 `AUDIT_UNAVAILABLE`；审计查询本身缺少权限时由 `AccessPolicy.requireAny` 写 `AUTHORIZATION_DENIED`。
- 增加 `{occurredAt: -1, _id: 1}` 索引，分页排序以 `_id` 作为唯一 tiebreaker。

## 7. 已知限制

- 不实现 MySQL 与 MongoDB 的分布式事务；MySQL 提交失败后可能留下一条成功审计记录。
- `AUDIT_UNAVAILABLE` 事件只能进入技术日志，无法写入当时不可用的 Mongo。
- 不设 TTL，课程演示数据量小；后续归档需要另建冷集合并实现迁移。
- 现用 `deploy/backup.sh` 只备份 MySQL；`mongo_data` 卷需要单独快照或 `mongodump`，本轮未改备份脚本。
- `tooling/build-api.py` 的接口目录尚未登记审计端点；该检查在本轮之前已缺少约束与改密接口，统一在发布阶段更新 Swagger 与 Apifox。
