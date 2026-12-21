"""将主题源文件、图稿与详细设计 PDF 打成课程交付包。"""
import argparse
from pathlib import Path
import shutil
from zipfile import ZIP_DEFLATED, ZipFile

from write_v33 import CHAPTERS, DOCS, TITLE

parser = argparse.ArgumentParser()
parser.add_argument('--group')
args = parser.parse_args()
if args.group and not args.group.isalnum():
    parser.error('组号使用字母和数字')

version = (DOCS / 'redesign/VERSION').read_text().strip()
pdf = DOCS / f'{TITLE}-v{version}.pdf'
files = [DOCS / 'README.md', DOCS / 'OOAD_Grading_2026_V7.pdf', pdf, DOCS / f'{TITLE}.adoc']
files.extend(DOCS / f'{name}.adoc' for name, _ in CHAPTERS)
files.extend(DOCS / name for name in (
    'redesign/README.md', 'redesign/VERSION', 'redesign/CHANGELOG.md',
    'redesign/tooling/export.mjs', 'redesign/tooling/audit-v33.mjs', 'redesign/tooling/spec.css',
    'redesign/tooling/package.json', 'redesign/tooling/package-lock.json', 'api/openapi.json',
    '第三轮要求.md', '最终验收标准/1264.PNG',
))
for folder, pattern in (
    ('design', '*'), ('database', '*'), ('domain', '*'), ('generated', '*'),
    ('redesign/tools', '*.py'), ('redesign/sql', '*'), ('implementation', '*'),
):
    files.extend(source for source in (DOCS / folder).glob(pattern) if source.is_file() and not source.name.startswith('document-check-'))

archive = DOCS / f'统一权限管理系统设计-v{version}.zip'
with ZipFile(archive, 'w', ZIP_DEFLATED) as bundle:
    root = Path(f'RBAC设计-v{version}')
    for source in sorted(set(files)):
        bundle.write(source, root / source.relative_to(DOCS))
if args.group:
    shutil.copyfile(pdf, DOCS / f'{args.group}_{TITLE}.pdf')
print(f'已打包 {len(set(files))} 份源文件和交付物')
