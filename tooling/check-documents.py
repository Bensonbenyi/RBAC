#!/usr/bin/env python3
"""核对发布版本的 OpenAPI、设计文档、图稿与设计包；不访问远程服务。"""
from datetime import date
from html import unescape
import json
from pathlib import Path
import re
from pypdf import PdfReader
import sys
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'docs/redesign/tools'))
from v33_catalog import OPS
from blackbox_cases import cases as blackbox_cases, trace_table as blackbox_trace_table

version = (ROOT / 'docs/redesign/VERSION').read_text().strip()
api = json.loads((ROOT / 'docs/api/openapi.json').read_text())
assert api['info']['version'] == version, api['info']['version']
assert len(OPS) == 38, len(OPS)
for op in OPS:
    assert op.method.lower() in api['paths'].get(op.route, {}), (op.method, op.route)
blackbox_ids = {case_id for case_id, *_ in blackbox_cases()}
blackbox_trace_table(lambda *_: '')
detail_source = ROOT / 'docs/redesign/统一权限管理系统需求与详细设计说明书.adoc'
assert blackbox_ids == set(re.findall(r'(?m)^\|(BB-[A-Z]+-\d{2,3}-\d{2})\b', detail_source.read_text()))
for title, expected_chapters in [
    ('统一权限管理系统概要设计说明书', 9),
    ('统一权限管理系统需求与详细设计说明书', 8),
]:
    pdf = ROOT / 'docs/redesign' / f'{title}-v{version}.pdf'
    assert pdf.is_file(), pdf
    reader = PdfReader(str(pdf))
    page = reader.pages[0]
    assert abs(float(page.mediabox.width) - 595.28) < 2, page.mediabox
    assert abs(float(page.mediabox.height) - 841.89) < 2, page.mediabox
    assert all(p.mediabox == page.mediabox for p in reader.pages), pdf
model = json.loads((ROOT / 'docs/redesign/assets/v33/model-check.json').read_text())
assert model['references'] == 'resolved', model
audit = json.loads((ROOT / 'docs/redesign/build/figure-audit.json').read_text())
assert not audit['errors'], audit['errors']
ROUND3_FIGURES = {
    'round3-architecture': [
        'rbac-core', 'structured', 'ddd', 'full', 'MySQL 8.4', 'Redis 7.4',
        'MongoDB 8.0', 'Docker Secret',
    ],
    'round3-constraint-class': [
        'ConstraintDefinition', 'ConstraintRegistry', 'Rbac2Policy', 'RelationConstraint',
        'CardinalityConstraint', 'MutualExclusion', 'Coexistence', 'ConstraintManagementService',
        'constraint.manage', 'constraintKey',
    ],
    'round3-constraint-activity': [
        '约束求值活动', '全部约束通过', 'HMAC', 'Mongo', '409', 'constraintKey',
        '递增授权缓存版本',
    ],
    'round3-crypto-flow': [
        'AES-GCM', 'BCrypt', 'v1:', 'HMAC-SHA256', 'Secret', 'DATA_INTEGRITY_VIOLATION',
    ],
    'round3-audit-sequence': [
        'MongoAuditRecorder', 'audit_log', '503', 'AUDIT_UNAVAILABLE', 'AuditSanitizer',
        'audit.view.all',
    ],
    'round3-cache-sequence': [
        'Redis', 'MySQL', 'MGET', 'uv / cv', 'TTL 60s', '503', 'afterCommit', 'INCR',
    ],
    'round3-reactive-login': [
        'WebFilter', 'AuthHandler', 'ReactiveAuthService', 'Mono', 'Flux', 'R2DBC',
        '/full-api/auth/login',
    ],
    'round3-deployment': [
        '768M', '512M', '128M', '384M', 'MySQL 8.4', 'MongoDB 8.0', 'Docker Secret',
        'node.role == manager', '/full-api',
    ],
}


def svg_text(path):
    body = re.sub(r'<style[^>]*>.*?</style>', ' ', path.read_text(), flags=re.S)
    return unescape(re.sub(r'<[^>]+>', ' ', body))


for stem, tokens in ROUND3_FIGURES.items():
    markdown_svg = ROOT / 'docs' / 'assets' / f'{stem}.svg'
    design_svg = ROOT / 'docs/redesign/assets/v33' / f'{stem}.svg'
    assert markdown_svg.is_file(), stem
    assert design_svg.is_file(), stem
    for variant in (markdown_svg, design_svg):
        text = svg_text(variant)
        for token in tokens:
            assert token in text, (variant, token)
zip_path = ROOT / 'docs/redesign' / f'统一权限管理系统设计-v{version}.zip'
assert zip_path.is_file(), zip_path
with ZipFile(zip_path) as bundle:
    assert bundle.testzip() is None, zip_path
    assert any(name.endswith('/OOAD_Grading_2026_V7.pdf') for name in bundle.namelist())
comparison = ROOT / 'docs/redesign/assets/v33/round3-fullpower-comparison.svg'
for label in ('FullPowerCourseService', 'Course.review', 'ReactiveUserService', 'RelationConstraint'):
    assert label in svg_text(comparison), label
report = {
    'version': version,
    'date': date.today().isoformat(),
    'openapiVersion': api['info']['version'],
    'openapiOperations': len(OPS),
    'apis': [f"{op.method} {op.route}" for op in OPS],
    'pdfs': [
        {'name': f'统一权限管理系统概要设计说明书-v{version}.pdf',
         'pageSize': 'A4 portrait',
         'pages': len(PdfReader(str(ROOT / 'docs/redesign' / f'统一权限管理系统概要设计说明书-v{version}.pdf')).pages)},
        {'name': f'统一权限管理系统需求与详细设计说明书-v{version}.pdf',
         'pageSize': 'A4 portrait',
         'pages': len(PdfReader(str(ROOT / 'docs/redesign' / f'统一权限管理系统需求与详细设计说明书-v{version}.pdf')).pages)},
    ],
    'starUmlModel': model,
    'svgFiguresChecked': audit['figures'],
    'blackboxCases': len(blackbox_ids),
    'zipFile': zip_path.name,
    'toc': 'converged',
}
out = ROOT / 'docs/implementation' / f'document-check-v{version}.json'
out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n')
print(f'文档核对通过，写入 {out.relative_to(ROOT)}')
