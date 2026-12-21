"""生成测试追溯表和详细设计合订本入口。"""
from pathlib import Path

from blackbox_cases import trace_table as blackbox_table
from round3_trace import trace_table as round3_table

DOCS = Path(__file__).resolve().parents[2]
TITLE = '统一权限管理系统需求与详细设计说明书'
CHAPTERS = (
    ('requirements', '需求规格'),
    ('backend-design', '后端详细设计'),
    ('database-design', '数据库设计'),
    ('api-map', '页面与接口'),
    ('backend-test-cases', '测试用例设计'),
)


def table(headers, rows, cols, style=''):
    """按表格定义输出可在 Git 仓库和 PDF 中阅读的 AsciiDoc。"""
    attributes = ','.join(filter(None, (style, f'cols="{cols}"', 'options="header"')))
    entries = [headers, *rows]
    lines = [' '.join('|' + str(cell).replace('|', r'\|') for cell in row) for row in entries]
    return f'\n[{attributes}]\n|===\n' + '\n'.join(lines) + '\n|===\n'


def write():
    """生成合同编号和代码行均可核对的追溯表。"""
    generated = DOCS / 'generated'
    generated.mkdir(exist_ok=True)
    (generated / 'test-trace.adoc').write_text((round3_table(table) + blackbox_table(table)).strip() + '\n')

    version = (DOCS / 'redesign/VERSION').read_text().strip()
    header = f'''= {TITLE}
OOAD 课程项目组
v{version}, 2026-12-21
:doctype: book
:lang: zh-CN
:toc:
:toc-title: 目录
:toclevels: 3
:sectnums:
:sectnumlevels: 3
:xrefstyle: short
:imagesdir: .
:figure-caption: 图
:table-caption: 表
:stylesheet: spec.css
:stylesdir: redesign/tooling
'''
    chapters = '\n'.join(
        f'\n== {title}\n\ninclude::{name}.adoc[tag=body,leveloffset=+1]\n' for name, title in CHAPTERS
    )
    (DOCS / f'{TITLE}.adoc').write_text(header + chapters)


if __name__ == '__main__':
    write()
