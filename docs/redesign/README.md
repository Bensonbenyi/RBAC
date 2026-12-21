# 文档构建

主题源文件和图稿入口见[文档目录](../README.md)。修改正文时编辑 `docs/` 下对应的 AsciiDoc 文件。修改黑盒用例映射时编辑 `tools/blackbox_cases.py`，第三轮验收映射位于 `tools/round3_trace.py`。

在仓库根目录执行：

```sh
npm ci --prefix docs/redesign/tooling
./tooling/build-design.sh
```

导出需要 Python 3、pypdf、Node.js 和 Chrome。UML 与数据库图采用手工坐标，SVG 与 StarUML 源图由同一组图元生成。构建校验所有图稿的边界、PDF 目录及 164 个黑盒用例编号。需要按课程组号命名提交时，在构建后运行 `python3 docs/redesign/tools/bundle.py --group 实际组号`。
