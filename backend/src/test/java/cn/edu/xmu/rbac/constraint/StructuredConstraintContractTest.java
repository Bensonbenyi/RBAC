package cn.edu.xmu.rbac.constraint;

import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "app.backend-strategy=structured")
class StructuredConstraintContractTest extends ConstraintContract {}
