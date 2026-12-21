package cn.edu.xmu.rbac.infrastructure.cache;

import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "app.backend-strategy=ddd")
class DddCacheContractTest extends CacheContract {}
