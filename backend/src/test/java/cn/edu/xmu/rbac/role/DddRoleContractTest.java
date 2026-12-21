package cn.edu.xmu.rbac.role;

import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "app.backend-strategy=ddd")
class DddRoleContractTest extends RoleContract {}
