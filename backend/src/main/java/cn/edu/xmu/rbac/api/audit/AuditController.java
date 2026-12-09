package cn.edu.xmu.rbac.api.audit;

import cn.edu.xmu.rbac.api.audit.vo.AuditVOs;
import cn.edu.xmu.rbac.api.shared.vo.ManagementVOs;
import cn.edu.xmu.rbac.infrastructure.security.CurrentIdentity;
import cn.edu.xmu.rbac.service.audit.AuditQueryService;
import cn.edu.xmu.rbac.service.audit.AuditQueryService.Export;
import cn.edu.xmu.rbac.service.port.AuditLogStore.Filter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 审计记录的查询与 CSV 导出. */
@RestController
@Validated
@RequestMapping("/api/audit-logs")
public class AuditController {
  private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

  private final AuditQueryService service;
  private final CurrentIdentity current;

  /**
   * 注入审计查询服务和当前身份.
   *
   * @param service 处理审计查询用例的服务
   * @param current 读取请求中已认证身份的组件
   */
  public AuditController(AuditQueryService service, CurrentIdentity current) {
    this.service = service;
    this.current = current;
  }

  /**
   * 按时间、类型、结果、操作者和目标筛选审计记录.
   *
   * @param from 起始时间，包含
   * @param to 结束时间，包含
   * @param eventType 事件类型
   * @param outcome 结果
   * @param actor 操作者编号或登录账号
   * @param targetType 目标类型
   * @param targetId 目标主键
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 包含当前页记录及总数的分页结果
   */
  @GetMapping
  public ManagementVOs.PageVO<AuditVOs.AuditLogVO> list(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant to,
      @RequestParam(required = false) String eventType,
      @RequestParam(required = false) String outcome,
      @RequestParam(required = false) String actor,
      @RequestParam(required = false) String targetType,
      @RequestParam(required = false) String targetId,
      @RequestParam(defaultValue = "0") @Min(0) @Max(1_000_000) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
    var result =
        service.list(
            current.get(),
            new Filter(from, to, eventType, outcome, actor, targetType, targetId, null),
            page,
            size);
    return new ManagementVOs.PageVO<>(
        result.items().stream().map(AuditVOs::audit).toList(),
        result.page(),
        result.size(),
        result.total());
  }

  /**
   * 按当前筛选导出 CSV，最多一万行.
   *
   * @param from 起始时间，包含
   * @param to 结束时间，包含
   * @param eventType 事件类型
   * @param outcome 结果
   * @param actor 操作者编号或登录账号
   * @param targetType 目标类型
   * @param targetId 目标主键
   * @param format 导出格式，只支持 csv
   * @return CSV 附件
   */
  @GetMapping("/export")
  public ResponseEntity<byte[]> export(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant to,
      @RequestParam(required = false) String eventType,
      @RequestParam(required = false) String outcome,
      @RequestParam(required = false) String actor,
      @RequestParam(required = false) String targetType,
      @RequestParam(required = false) String targetId,
      @RequestParam(defaultValue = "csv") @Pattern(regexp = "csv") String format) {
    Export export =
        service.export(
            current.get(),
            new Filter(from, to, eventType, outcome, actor, targetType, targetId, null));
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + export.filename())
        .contentType(CSV)
        .body(export.content().getBytes(StandardCharsets.UTF_8));
  }
}
