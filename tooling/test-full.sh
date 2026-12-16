#!/usr/bin/env bash
# 运行 rbac-core 与满血模型测试，校验 BlockHound 无阻塞告警并归档覆盖率与证据。
set -euo pipefail
cd "$(dirname "$0")/.."
export DOCKER_HOST="${DOCKER_HOST:-$(docker context inspect --format '{{.Endpoints.docker.Host}}')}"
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE="${TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE:-/var/run/docker.sock}"
log="$(mktemp)"
trap 'rm -f "$log"' EXIT

./mvnw -pl backend-full -am verify | tee "$log"
if grep -q 'BlockingOperationError' "$log"; then
  echo 'BlockHound 检测到阻塞调用，详见上方日志。' >&2
  exit 1
fi
python3 - "$log" <<'PY'
from datetime import date
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

root = Path.cwd()
log = Path(sys.argv[1]).read_text(errors='replace')
warnings = log.count('BlockingOperationError')
lines = ['# 满血模型 BlockHound 与覆盖率证据', '',
         f'- 日期：{date.today().isoformat()}',
         '- 命令：`./tooling/test-full.sh`（等价于 `./mvnw -pl backend-full -am verify`）',
         f'- BlockHound 阻塞告警：{warnings}（完整 Maven 日志检索 `BlockingOperationError` 命中 {warnings} 次）']
for module in ('rbac-core', 'backend-full'):
    reports = root / module / 'target/surefire-reports'
    total = 0
    for report in reports.glob('TEST-*.xml'):
        total += int(ET.parse(report).getroot().attrib.get('tests', 0))
    xml = root / module / 'target/site/jacoco/jacoco.xml'
    tree = ET.parse(xml).getroot()
    counters = {c.attrib['type']: c.attrib for c in tree.findall('counter')}
    line = counters.get('LINE', {'missed': '?', 'covered': '?'})
    branch = counters.get('BRANCH', {'missed': '?', 'covered': '?'})
    lines.append(
        f'- {module}：{total} 个测试；行遗漏 {line["missed"]}，分支遗漏 {branch["missed"]}')

integration = (root / 'backend-full/src/test/java/cn/edu/xmu/rbac/full/FullBlockHoundIntegration.java')
allows = re.findall(
    r'allowBlockingCallsInside\(\s*"([^"]+)",\s*"([^"]+)"\)', integration.read_text(), re.S)
lines += ['', '## BlockHound 放行清单', '',
          '来源：`backend-full/src/test/java/cn/edu/xmu/rbac/full/FullBlockHoundIntegration.java`', '']
lines += [f'- `{cls}#{method}`' for cls, method in allows]
lines += ['',
          '放行范围仅限 Mongo 驱动内部会话标识/锁、连接池释放和 Lettuce 共享连接内部写锁；'
          '应用路由、缓存、R2DBC、BCrypt、AES/HMAC 与审计链未放行。']
(root / 'docs/implementation/blockhound.txt').write_text('\n'.join(lines) + '\n')
print(f'BlockHound 与覆盖率证据写入 docs/implementation/blockhound.txt')
PY
