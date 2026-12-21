# 统一权限管理系统文档

按主题维护五份源文档。课程提交使用同一组源文档导出的详细设计合订本。

| 文档 | 内容 |
| --- | --- |
| [需求规格](requirements.adoc) | 系统范围、参与者、功能编号、业务规则、第三轮验收条件 |
| [后端详细设计](backend-design.adoc) | 总体架构、后端包图、领域模型、关键模块与时序、三种实现与函数式内核比较、七大设计原则 |
| [数据库设计](database-design.adoc) | 陈氏 ER 图、表关系图、数据字典、约束及系统用例图 |
| [页面与接口](api-map.adoc) | 页面与功能编号、HTTP 契约、独立界面权限、课程接入接口 |
| [测试用例设计](backend-test-cases.adoc) | 第三轮验收用例、164 条黑盒用例、等价类、边界值、异常及测试代码 |
| [需求与详细设计 PDF](统一权限管理系统需求与详细设计说明书-v4.0.1.pdf) | 合订版，含目录和代码链接 |

图稿与源文件位于 [design](design/)、[database](database/) 和 [domain](domain/)。可在 StarUML 打开 [后端模型](design/rbac-spec.mdj)、[陈氏 ER 图](database/chen.mdj)及[表关系图](database/schema.mdj)。[设计源文件包](统一权限管理系统设计-v4.0.1.zip)包含五份主题文档和图源。

## 验收与运行

- 网页操作、运行配置和证据见[验收演示](implementation/第三轮验收演示.md)、[部署说明](../deploy/README.md)、[Swarm 记录](implementation/deployment-v4.0.1.json)、[测试结果](implementation/test-summary-4.0.1.json)和[演示录屏](recordings/)。
- 在线接口与同步方法见[OpenAPI](api/openapi.json)及[部署说明的 Apifox 同步章节](../deploy/README.md#api-文档同步)。
- 课程资料见[评分办法](OOAD_Grading_2026_V7.pdf)、[第三轮要求](第三轮要求.md)与[最终验收标准](最终验收标准/1264.PNG)。

文档组织参考老师仓库的需求、后端设计、数据库、接口和测试文档。维护和导出步骤见[文档构建说明](redesign/README.md)。[课程项目参考仓库](https://gitee.com/mingqcn/course-project-mgt/tree/64ef8e8176729e7110f42c532095c1172f90e4ff/docs)
