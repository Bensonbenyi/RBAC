# 统一权限管理系统设计 v4.0.0

本版沿用 v3.2.2 的 A4 纵向、正文和表格样式。系统与权限目录只读，详细时序图仍放在对应功能下。

| 交付文件 | 内容 |
| --- | --- |
| [概要设计说明书](统一权限管理系统概要设计说明书-v4.0.0.pdf) | 九章总体设计、八个架构故事、ATAM、四模型比较、设计模型、接口、数据、部署与追溯 |
| [需求与详细设计说明书](统一权限管理系统需求与详细设计说明书-v4.0.0.pdf) | 八章需求与详细设计，含 RBAC2 约束、加密签名、审计、缓存、满血模型与四模型比较 |
| 两份同名 `.adoc` | 可编辑正文 |
| [UML 模型](assets/v33/rbac-spec.mdj) | 架构、包、类、活动、状态和时序图 |
| [陈氏 ER 图](assets/v33/chen.mdj) | 业务实体与关系 |
| [数据库表关系图](assets/v33/schema.mdj) | 八张业务表及技术会话表、主外键关系 |
| [设计源文件包](统一权限管理系统设计-v4.0.0.zip) | PDF、AsciiDoc、模型、SVG、PNG、SQL 与生成工具 |

本次迁移把直属 `docs/` 两份旧 Markdown 的有效内容并入本目录：需求规格内容与 R3-01 至 R3-20 验收表进入《需求与详细设计说明书》附录 A，测试设计、等价类边界值、并发与故障注入矩阵进入附录 B，分析与设计方法十章进入《概要设计说明书》的「分析与设计方法指南」附录。直属 `docs/` 旧需求规格说明书、分析与设计指南、M1/M2 设计说明、PRD 草案与会议摘要已标记归档，目录说明见 [docs/README.md](../README.md)。

用户和角色均归属单个部门，授权采用用户角色、角色权限两组多对多关系，并用角色继承表表达同部门无环层次。平台自身和老师课程系统作为两个业务系统接入。登录请求沿用老师的 username、password、systems 约定，password 承载手机号；成功后使用 Bearer JWT 和持久化技术会话。

在 StarUML 使用浅色主题查看黑白模型。遇到颜色转换提示时选择 Keep Colors。

结构化与 DDD 共用输入层、Service Port 和 Infrastructure，通过 `BACKEND_STRATEGY` 启动切换。持久化适配器统一通过 Spring Data JPA 仓储执行数据库访问。源码与验证记录位于仓库根目录和 `docs/implementation/`。

重建需要 Python 3、Node.js、Chrome 及 pypdf；有 rsvg-convert 时同时生成 PNG，缺失时保留已有 PNG 或由浏览器截图生成。在仓库根目录运行：

```sh
npm ci --prefix docs/redesign/tooling
./tooling/build-design.sh
```

`tools/v33_catalog.py` 维护 37 个平台 HTTP 操作；`draw_v33.py` 与 `draw_data_v33.py` 使用人工坐标生成黑白图稿和 StarUML 模型；`write_v33.py` 写入两份文档；`tooling/export.mjs` 导出 A4 纵向 PDF 并校验目录页码。当前入口是 `build-design.sh`。v4.0.0 在原有黑白 UML 图稿基础上增加八张第三轮图稿：三模块架构、约束类图、约束活动图、加密数据流、审计时序、缓存时序、响应式登录时序与七服务部署图。Markdown 文档使用 `docs/assets/round3-*.svg` 彩色版，与本说明书 `assets/v33/round3-*.svg` 黑白版内容口径一致；表结构、接口或部署资源调整时需同步更新两套图稿，`tooling/check-documents.py` 核对关键事实。历史 PDF、设计包及旧流程图可从对应 Git 提交查阅。

如需课程提交文件名，执行 `python3 docs/redesign/tools/bundle.py --group 实际组号`。

v3.3.0 的实测基线随图源保存在 `assets/v33/performance-baseline.json`，用于重建性能结果表；完整原始结果与部署证据见 `docs/implementation/实施报告.md`。

本次修订逐项对照 v3.2.2，恢复完整用例表、三列调用说明、字段字典、两套完整包图及持久化交互。详见 [对照修订记录](与v3.2.2对照修订.md)。

课程入口使用老师原版前端。教师与学生从各自入口登录，工作台按课程归属展示数据。跨域查询、师生登录和学生课程查询的时序图放在接入章节。 [v4.0.0 整改报告](../implementation/整改报告-v4.0.0.md)、[v3.9.0 课程联调记录](../implementation/整改报告-v3.9.0.md)、[网页验收步骤](../implementation/第二轮演示脚本.md)
