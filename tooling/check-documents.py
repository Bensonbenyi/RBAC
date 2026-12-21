#!/usr/bin/env python3
"""核对主题文档、测试追溯、图稿、PDF 和课程交付包。"""
from datetime import date
import json
from pathlib import Path
import re
import sys
from zipfile import ZipFile

from pypdf import PdfReader

ROOT = Path(__file__).resolve().parents[1]
DOCS = ROOT / 'docs'
sys.path.insert(0, str(DOCS / 'redesign/tools'))

from blackbox_cases import cases, trace_table, test_url
from v33_catalog import OPS
from write_v33 import CHAPTERS, TITLE, table

version = (DOCS / 'redesign/VERSION').read_text().strip()
api = json.loads((DOCS / 'api/openapi.json').read_text())
assert api['info']['version'] == version
assert len(OPS) == 38
for operation in OPS:
    assert operation.method.lower() in api['paths'].get(operation.route, {}), operation

topics = [(DOCS / f'{name}.adoc') for name, _ in CHAPTERS]
reference = DOCS / 'generated/test-trace.adoc'
links = {test_url(case_id, target).split('[', 1)[0] for case_id, _, _, _, target in cases()}
blackbox_ids = {case_id for case_id, *_ in cases()}
trace_text = reference.read_text()
assert blackbox_ids == set(re.findall(r'(?m)^\|(BB-[A-Z]+-\d{2,3}-\d{2})\b', trace_text))
assert trace_table(table).strip() in trace_text

figures = []
for source in topics:
    for image in re.findall(r'(?m)^image::([^[]+)', source.read_text()):
        assert (DOCS / image).is_file(), image
        figures.append(image)
assert len(figures) == len(set(figures)), '图稿只在所属主题中插入一次'
model = json.loads((DOCS / 'design/model-check.json').read_text())
audit = json.loads((DOCS / 'redesign/build/figure-audit.json').read_text())
assert model['references'] == 'resolved' and model['diagrams'] == len(figures) - 2, model
assert not audit['errors'] and audit['figures'] == len(figures), audit

pdf_name = f'{TITLE}-v{version}.pdf'
reader = PdfReader(str(DOCS / pdf_name))
page = reader.pages[0]
assert abs(float(page.mediabox.width) - 595.28) < 2, page.mediabox
assert abs(float(page.mediabox.height) - 841.89) < 2, page.mediabox
assert all(item.mediabox == page.mediabox for item in reader.pages)
assert any(name.lstrip('/') == 'blackbox-tests' for name in reader.named_destinations)
pdf_links = {
    action['/URI']
    for item in reader.pages
    for annotation in item.get('/Annots', [])
    if (action := annotation.get_object().get('/A')) and action.get('/URI')
}
assert links <= pdf_links, links - pdf_links

archive = f'统一权限管理系统设计-v{version}.zip'
with ZipFile(DOCS / archive) as bundle:
    assert bundle.testzip() is None, archive
    paths = {name.split('/', 1)[1] for name in bundle.namelist()}
    expected = {
        pdf_name, f'{TITLE}.adoc', reference.relative_to(DOCS).as_posix(),
        'OOAD_Grading_2026_V7.pdf', 'design/rbac-spec.mdj', 'database/chen.mdj',
        'database/schema.mdj', *(source.name for source in topics), *figures,
    }
    assert expected <= paths, expected - paths

report = {
    'version': version,
    'date': date.today().isoformat(),
    'openapiVersion': api['info']['version'],
    'openapiOperations': len(OPS),
    'topics': [topic.name for topic in topics],
    'pdfs': [{'name': pdf_name, 'pageSize': 'A4 portrait', 'pages': len(reader.pages)}],
    'starUmlModel': model,
    'svgFiguresChecked': audit['figures'],
    'blackboxCases': len(blackbox_ids),
    'zipFile': archive,
    'toc': 'converged',
}
output = DOCS / 'implementation' / f'document-check-v{version}.json'
output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n')
print(f'文档核对通过，写入 {output.relative_to(ROOT)}')
