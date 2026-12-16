package cn.edu.xmu.rbac.service.constraint;

import cn.edu.xmu.rbac.core.constraint.CardinalityParameterParser;
import cn.edu.xmu.rbac.core.constraint.CoexistenceParameterParser;
import cn.edu.xmu.rbac.core.constraint.ConstraintParameterParser;
import cn.edu.xmu.rbac.core.constraint.ConstraintParameterRegistry;
import cn.edu.xmu.rbac.core.constraint.ConstraintRegistry;
import cn.edu.xmu.rbac.core.constraint.MutualExclusionParameterParser;
import cn.edu.xmu.rbac.core.constraint.RelationConstraint;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 把容器中的约束策略和参数解析器组装成注册表. */
@Configuration
public class ConstraintConfiguration {
  /**
   * 建立约束类型到求值策略的映射.
   *
   * @param implementations 容器中的全部约束策略
   * @return 约束策略注册表
   */
  @Bean
  ConstraintRegistry constraintRegistry(List<RelationConstraint> implementations) {
    return new ConstraintRegistry(implementations);
  }

  /**
   * 建立约束类型到参数解析器的映射.
   *
   * @param implementations 容器中的全部参数解析器
   * @return 参数解析器注册表
   */
  @Bean
  ConstraintParameterRegistry constraintParameterRegistry(
      List<ConstraintParameterParser> implementations) {
    return new ConstraintParameterRegistry(implementations);
  }

  /**
   * 注册基数约束求值器.
   *
   * @return 基数约束实现
   */
  @Bean
  RelationConstraint cardinalityConstraint() {
    return new CardinalityConstraint();
  }

  /**
   * 注册互斥约束求值器.
   *
   * @return 互斥约束实现
   */
  @Bean
  RelationConstraint mutualExclusionConstraint() {
    return new MutualExclusionConstraint();
  }

  /**
   * 注册共现约束求值器.
   *
   * @return 共现约束实现
   */
  @Bean
  RelationConstraint coexistenceConstraint() {
    return new CoexistenceConstraint();
  }

  /**
   * 注册基数约束参数解析器.
   *
   * @return 基数约束参数解析器
   */
  @Bean
  ConstraintParameterParser cardinalityParameterParser() {
    return new CardinalityParameterParser();
  }

  /**
   * 注册互斥约束参数解析器.
   *
   * @return 互斥约束参数解析器
   */
  @Bean
  ConstraintParameterParser mutualExclusionParameterParser() {
    return new MutualExclusionParameterParser();
  }

  /**
   * 注册共现约束参数解析器.
   *
   * @return 共现约束参数解析器
   */
  @Bean
  ConstraintParameterParser coexistenceParameterParser() {
    return new CoexistenceParameterParser();
  }
}
