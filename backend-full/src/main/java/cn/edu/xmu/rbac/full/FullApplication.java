package cn.edu.xmu.rbac.full;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 满血模型启动入口：WebFlux 函数式路由与 R2DBC 数据访问. */
@SpringBootApplication
public class FullApplication {
  /**
   * 启动 Spring Boot 响应式权限应用.
   *
   * @param args 应用启动参数
   */
  public static void main(String[] args) {
    SpringApplication.run(FullApplication.class, args);
  }
}
