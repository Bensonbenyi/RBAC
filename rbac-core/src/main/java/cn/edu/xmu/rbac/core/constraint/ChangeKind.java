package cn.edu.xmu.rbac.core.constraint;

/** 关系集合的一次变更方向. */
public enum ChangeKind {
  /** 向集合加入一个成员. */
  ADD,
  /** 从集合移除一个成员. */
  REMOVE
}
