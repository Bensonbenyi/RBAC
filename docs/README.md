# 文档目录说明

当前交付版本为 v4.0.1。验收证据保留执行时的版本与日期。

## 交付文档

| 用途 | 文件 |
| --- | --- |
| 需求规格与详细设计说明书 | [redesign/统一权限管理系统需求与详细设计说明书.adoc](redesign/统一权限管理系统需求与详细设计说明书.adoc) / [PDF](redesign/统一权限管理系统需求与详细设计说明书-v4.0.1.pdf) |
| 概要设计说明书 | [redesign/统一权限管理系统概要设计说明书.adoc](redesign/统一权限管理系统概要设计说明书.adoc) / [PDF](redesign/统一权限管理系统概要设计说明书-v4.0.1.pdf) |
| 设计交付说明与源文件包 | [redesign/README.md](redesign/README.md) / [统一权限管理系统设计-v4.0.1.zip](redesign/统一权限管理系统设计-v4.0.1.zip) |
| API 文档 | [api/openapi.json](api/openapi.json)（按 [deploy/README.md](../deploy/README.md) 同步 Swagger 与 Apifox） |
| 演示录屏 | [recordings/](recordings/) |
| 第三轮要求（任务输入） | [第三轮要求.md](第三轮要求.md) |
| 课程评分办法 | [OOAD_Grading_2026_V7.pdf](OOAD_Grading_2026_V7.pdf) |
| 最终验收标准 | [最终验收标准/1264.PNG](最终验收标准/1264.PNG) |

## 实施与验收证据

| 最终验收检查项 | 对应文件 |
| --- | --- |
| 1. Docker Swarm 上的服务部署 | [implementation/deployment-v4.0.1.json](implementation/deployment-v4.0.1.json)、[README 第三轮检查点](../README.md#第三轮检查点指引) |
| 2. 两套前端运行、后端日志、Redis 与 MongoDB 数据 | [implementation/第三轮验收演示.md](implementation/第三轮验收演示.md)、[implementation/menu-layer-log-v4.0.0.txt](implementation/menu-layer-log-v4.0.0.txt)、[implementation/redis-cache-v4.0.0.txt](implementation/redis-cache-v4.0.0.txt)、[implementation/mongo-audit-v4.0.0.json](implementation/mongo-audit-v4.0.0.json)、[recordings/](recordings/) |
| 3. 需求规格说明与前后端测试代码 | 需求与详细设计说明书第 1 至 8 章、附录 A（需求规格与 R3-01 至 R3-20）、附录 B（[功能黑盒用例](redesign/统一权限管理系统需求与详细设计说明书.adoc#blackbox-tests)、等价类、边界值与故障矩阵）；[implementation/测试追溯矩阵.md](implementation/测试追溯矩阵.md)、[implementation/第六阶段-测试与用例矩阵.md](implementation/第六阶段-测试与用例矩阵.md)、[implementation/test-summary-4.0.1.json](implementation/test-summary-4.0.1.json)、[implementation/blockhound.txt](implementation/blockhound.txt) |
| 4. 设计文档：体系结构、领域模型、三种设计与七大设计原则 | 概要设计说明书与需求与详细设计说明书「总体架构设计与评估」「领域模型」「四模型比较」「FullPower 与课程示例的职责分配」「七大设计原则」等章节；[implementation/document-check-v4.0.1.json](implementation/document-check-v4.0.1.json) |
| 5. 代码体系结构 | [implementation/第三轮检查审核清单.md](implementation/第三轮检查审核清单.md)、[implementation/实施记录-v4.0.0.md](implementation/实施记录-v4.0.0.md) |
| 6. 结构化设计、DDD 设计与满血模型设计 | [implementation/整改报告-v4.0.0.md](implementation/整改报告-v4.0.0.md)、[implementation/部门与角色职责说明.md](implementation/部门与角色职责说明.md) |
| 7. 约定的 Spring 技术栈 | [implementation/第三轮检查审核清单.md](implementation/第三轮检查审核清单.md)、仓库根目录 `tooling/check-architecture.py` 与各模块 `pom.xml` |

## 输入资料

- [市政公司员工信息表.xlsx](市政公司员工信息表.xlsx)
- [市政公司部门信息表.xlsx](市政公司部门信息表.xlsx)
- [市政公司应用软件功能权限清单.xlsx](市政公司应用软件功能权限清单.xlsx)
