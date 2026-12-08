package cn.edu.xmu.rbac.api.constraint;

import cn.edu.xmu.rbac.api.shared.dto.ManagementDTOs;
import cn.edu.xmu.rbac.api.shared.vo.ManagementVOs;
import cn.edu.xmu.rbac.infrastructure.security.CurrentIdentity;
import cn.edu.xmu.rbac.service.port.ConstraintUseCase;
import cn.edu.xmu.rbac.service.port.Data;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** RBAC2 约束定义的 HTTP 输入与响应映射. */
@RestController
@Validated
@RequestMapping("/api/constraints")
public class ConstraintController {
  private final ConstraintUseCase service;
  private final CurrentIdentity current;

  /**
   * 注入约束用例和身份组件.
   *
   * @param service 处理约束定义用例的服务
   * @param current 读取请求中已认证身份的组件
   */
  public ConstraintController(ConstraintUseCase service, CurrentIdentity current) {
    this.service = service;
    this.current = current;
  }

  /**
   * 分页查询约束定义.
   *
   * @param relationType 关系类型过滤；空白表示不过滤
   * @param enabled 启用状态过滤；null 表示不过滤
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 包含当前页记录及总数的分页结果
   */
  @GetMapping
  public ManagementVOs.PageVO<ManagementVOs.ConstraintVO> list(
      @RequestParam(required = false) String relationType,
      @RequestParam(required = false) Boolean enabled,
      @RequestParam(defaultValue = "0") @Min(0) @Max(1000000) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
    return ManagementVOs.page(
        service.list(current.get(), relationType, enabled, page, size), ManagementVOs::constraint);
  }

  /**
   * 读取单条约束定义.
   *
   * @param id 约束编号
   * @return 目标约束的数据
   */
  @GetMapping("/{id}")
  public ManagementVOs.ConstraintVO get(@PathVariable @Positive Long id) {
    return ManagementVOs.constraint(service.get(current.get(), id));
  }

  /**
   * 创建约束定义.
   *
   * @param request 包含完整新值的请求体
   * @return HTTP 201、约束详情与 Location 响应头
   */
  @PostMapping
  public ResponseEntity<ManagementVOs.ConstraintVO> create(
      @RequestBody @Valid ManagementDTOs.ConstraintDTO request) {
    boolean enabled = request.enabled() == null || request.enabled();
    Data.Constraint created =
        service.create(
            current.get(),
            new Data.Constraint(
                null,
                request.key(),
                request.name(),
                request.type(),
                request.relationType(),
                request.scopeType(),
                request.scopeRef(),
                request.parameters(),
                enabled,
                request.description()));
    return ResponseEntity.created(URI.create("/api/constraints/" + created.id()))
        .body(ManagementVOs.constraint(created));
  }

  /**
   * 修改名称、参数、启用状态或说明.
   *
   * @param id 约束编号
   * @param request 可替换字段
   */
  @PatchMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void update(
      @PathVariable @Positive Long id,
      @RequestBody @Valid ManagementDTOs.ConstraintPatchDTO request) {
    service.update(
        current.get(),
        id,
        new Data.ConstraintPatch(
            request.name(), request.parameters(), request.enabled(), request.description()));
  }

  /**
   * 删除约束定义.
   *
   * @param id 约束编号
   */
  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@PathVariable @Positive Long id) {
    service.delete(current.get(), id);
  }
}
