"""RBAC1 的人工坐标 UML 类图与逐操作交互。"""
from draw_complete import Sequence

def hierarchy_sequence(op,mode):
 prefix={'structured':'Structured','ddd':'Ddd','shared':''}[mode]
 label={'structured':'结构化','ddd':'DDD','shared':'共享'}[mode]
 add=op.function=='inherit'
 remove=op.function=='uninherit'
 effective=op.function=='effectivePermissions'
 parts=[('api','RoleController'),('service',(prefix+'RoleService') if prefix else 'RoleUseCase'),('access','AccessPolicy'),('store','ManagementStore')]
 if effective or add:parts.append(('effective','EffectiveAccessStore'))
 if add:parts.append(('rule','Role' if mode=='ddd' else 'RoleHierarchy'))
 height=1340 if add else 950
 s=Sequence(op.key.lower()+'-'+mode,op.key+' '+label+' '+op.title,parts,height=height)
 s.msg(0,1,280,op.function+'(actor, id'+(', juniorId)' if add or remove else ')'),end=1165 if add else 740)
 s.msg(1,2,375,'require(actor, role.manage)',end=410)
 s.msg(1,3,465,'role(id)'+('、role(juniorId)' if add or remove else ''),end=505)
 s.msg(1,2,550,'校验高级角色对操作者部门可分配' if add and mode=='ddd' else '校验涉及角色对操作者部门可分配',end=590)
 y=640
 if add:
  s.msg(1,4,y,'reachableRoles([juniorId])',end=y+45)
  s.msg(1,5,y+105,'requireBaseRole(junior, assignable, reachable)' if mode=='ddd' else 'requireAcyclic(reachable, id)',end=y+150)
  s.frame(y+180,120,'break','自环或间接环')
  s.msg(1,0,y+265,'409 ROLE_CYCLE',reply=True)
  s.msg(1,3,y+345,'inheritRole(id, juniorId)',end=y+390)
  y+=495
 elif remove:
  s.msg(1,3,y,'removeInheritance(id, juniorId)',end=y+45)
  y+=105
 else:
  s.msg(1,4 if effective else 3,y,('effectiveRolePermissions' if effective else 'inheritedRoles')+'(id)',end=y+45)
  y+=105
 s.msg(1,0,y,'返回结果' if not add and not remove else ('创建关联，提交事务' if add else '移除关联，提交事务'),reply=True)
 s.note(height-95, '重复新增由组合主键拒绝。' if add else '解除指定直接边后，其他继承路径仍有效。' if remove else '有效权限包括直接权限和所有可达基础角色权限。')
