package cn.edu.xmu.rbac.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.edu.xmu.rbac.shared.ContractFixture;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 部门、业务系统和权限目录的查询契约. */
abstract class CatalogContract extends ContractFixture {
  @Test
  @DisplayName(
      "BB-ROLE-01-03 BB-ROLE-09-02 BB-ROLE-09-03 BB-DEPT-01-02 BB-DEPT-01-03 "
          + "BB-SYS-01-02 BB-SYS-01-03 BB-SYS-05-03 BB-PERM-01-03 BB-PERM-05-03")
  void validatesCatalogPaginationBoundaries() {
    long system = systemId("rbac");
    for (String path :
        List.of(
            "/api/departments?",
            "/api/systems?",
            "/api/roles?",
            "/api/roles/options?",
            "/api/systems/options?",
            "/api/systems/" + system + "/permissions?",
            "/api/permissions/options?systemId=" + system + "&")) {
      var first = expect(200, "GET", path + "page=0&size=1", null, token);
      assertEquals(1, first.path("items").size(), path);
      assertTrue(first.path("total").asInt() >= 1, path);
      expect(200, "GET", path + "page=0&size=100", null, token);
      expect(400, "GET", path + "page=-1", null, token);
      expect(400, "GET", path + "size=0", null, token);
      expect(400, "GET", path + "size=101", null, token);
      expect(401, "GET", path + "size=1", null, null);
    }
  }

  @Test
  void readsCatalogsWithoutWriteEndpoints() {
    expect(405, "POST", "/api/departments", "{}", token);
    expect(200, "GET", "/api/departments", null, token);
    expect(405, "POST", "/api/systems", "{}", token);
    assertEquals(2, expect(200, "GET", "/api/systems", null, token).path("total").asInt());
    var system = expect(200, "GET", "/api/systems", null, token).path("items").get(0);
    String sid = system.path("id").asText();
    String permissions = "/api/systems/" + sid + "/permissions";
    assertTrue(expect(200, "GET", permissions, null, token).path("total").asInt() > 0);
    expect(405, "POST", permissions, "{}", token);
    expect(404, "DELETE", "/api/systems/" + sid, null, token);
    expect(404, "PATCH", "/api/permissions/1", "{}", token);
    expect(404, "DELETE", "/api/permissions/1", null, token);
  }
}
