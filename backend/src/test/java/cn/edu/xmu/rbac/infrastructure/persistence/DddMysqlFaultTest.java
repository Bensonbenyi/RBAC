package cn.edu.xmu.rbac.infrastructure.persistence;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "app.backend-strategy=ddd")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DddMysqlFaultTest extends MysqlFaultContract {}
