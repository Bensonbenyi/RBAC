"""Check dependency boundaries against source imports without starting the application."""
from pathlib import Path
backend=Path(__file__).resolve().parents[1]/'backend'
root=backend/'src/main/java/cn/edu/xmu/rbac'
for path in root.rglob('*.java'):
    source=path.read_text()
    assert not any(api in source for api in (
        'import org.springframework.jdbc.', 'import java.sql.', 'import org.apache.ibatis.',
        'createNativeQuery(', 'nativeQuery = true', 'import com.baomidou.mybatisplus.',
    )),path
    if '/api/' in str(path):
        assert '.infrastructure.persistence' not in source,path
        assert '.service.structured' not in source and '.service.ddd' not in source,path
    if '/service/ddd/domain/' in str(path):
        assert 'org.springframework' not in source and '.infrastructure' not in source,path
    if '/service/structured/' in str(path) or '/service/ddd/Ddd' in str(path):
        assert '.infrastructure' not in source,path
for module in ['User', 'Role']:
    for mode, prefix in [('structured', 'Structured'), ('ddd', 'Ddd')]:
        assert (root / f'service/{mode}/{prefix}{module}Service.java').exists()
for module in ['Department', 'System', 'Permission']:
    assert (root / f'service/catalog/{module}Service.java').exists()
assert '<artifactId>spring-boot-starter-data-jpa</artifactId>' in (backend / 'pom.xml').read_text()

core=Path(__file__).resolve().parents[1]/'rbac-core'
for path in (core/'src/main/java').rglob('*.java'):
    source=path.read_text()
    assert not any(token in source for token in (
        'org.springframework', 'jakarta.persistence', 'io.r2dbc', 'org.springframework.web',
    )), path
full=Path(__file__).resolve().parents[1]/'backend-full'
full_root=full/'src/main/java/cn/edu/xmu/rbac/full'
for path in full_root.rglob('*.java'):
    source=path.read_text()
    assert not any(token in source for token in (
        'jakarta.persistence', 'org.springframework.jdbc.', 'org.springframework.web.servlet',
    )), path
assert '<artifactId>spring-boot-starter-webflux</artifactId>' in (full / 'pom.xml').read_text()
assert '<artifactId>spring-boot-starter-data-r2dbc</artifactId>' in (full / 'pom.xml').read_text()
assert 'cn.edu.xmu' in (full / 'pom.xml').read_text() and 'rbac-core' in (full / 'pom.xml').read_text()
assert '<artifactId>backend</artifactId>' not in (full / 'pom.xml').read_text()
print('Architecture boundaries: passed; rbac-core, Spring MVC/JPA and WebFlux/R2DBC; two strategies, shared catalogs and full model')
