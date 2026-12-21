package cn.edu.xmu.rbac.infrastructure.cache;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "app.backend-strategy=structured")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class StructuredCacheFaultTest extends CacheFaultContract {}
