package cn.edu.xmu.rbac.audit;

import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "app.backend-strategy=structured")
class StructuredAuditContractTest extends AuditContract {}
