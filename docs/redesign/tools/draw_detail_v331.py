"""v3.2.2 class-chain and package layouts, updated to the executable baseline."""
import draw_spec as u
import re
from draw_complete import Sequence,wrap
from v33_catalog import MODULES
D=u.D

def cls(d,name,x,y,w=340,methods=(),attrs=(),interface=False,stereo='',static_methods=(),compact=False):
 m=d.model('UMLInterface' if interface else 'UMLClass',name=name,attributes=[],operations=[],stereotype=stereo)
 for a,t in attrs:m['attributes'].append(u.obj('UMLAttribute',m,name=a,type=t,visibility='private'))
 for a in methods:
  method=u.obj('UMLOperation',m,name=a,visibility='public',parameters=[],isStatic=a in static_methods)
  m['operations'].append(method)
 old=u.CLASSES.get(name);u.CLASSES[name]=m
 start=len(d.svg)
 result=u.klass(d,name,x,y,w,compact=compact)
 # As in v3.2.2, module plates project operation names; the detailed
 # function tables carry the inputs and results.
 result[1]['showOperationSignature']=False
 for i in range(start,len(d.svg)):
  d.svg[i]=re.sub(r'(?<=>)\+ (\w+)\([^<]*\): [^<]*(?=</text>)',r'+ \1()',d.svg[i])
 for compartment in result[1]['subViews']:
  if compartment['_type']=='UMLOperationCompartmentView':
   for item in compartment['subViews']:
    item['text']=re.sub(r': void$', '',item['text'])
 if old:u.CLASSES[name]=old
 else:u.CLASSES.pop(name,None)
 return result

def note(d,x,y,w,lines):
 d.note(x,y,w,[s for line in lines for s in wrap(line,w-30,20)])

def bottom(a):return a[1]['top']+a[1]['height']
def center(a):return a[1]['left']+a[1]['width']/2

def ref(d,a,b,pts,label=''):
 u.assoc(d,a,b,pts,role=label,mult='1')
def dep(d,a,b,pts,real=False):d.edge(a,b,pts,real=real)

FIELDS={
 'User':[('id','Long'),('username','String'),('name','String'),('phone','String'),('departmentId','Long')],
 'Role':[('id','Long'),('name','String')],
 'Department':[('id','Long'),('name','String'),('parentId','Long')],
 'System':[('id','Long'),('systemKey','String'),('name','String')],
 'Permission':[('id','Long'),('systemId','Long'),('code','String'),('name','String')]}
METHODS = {
 'User':['list','roles','assign','revoke'],
 'Role':['list','create','update','delete','permissions','grant','revoke'],
 'Department':['list'], 'System':['list'],
 'Permission':['list']}
STORE={
 'User':['users','user','userRoles','assignRole','revokeRole'],
 'Role':['roles','role','createRole','roleAssignableToDepartment','renameRole','deleteRole','rolePermissions','grantPermission','revokePermission'],
 'Department':['departments','department'],
 'System':['systems'],
 'Permission':['permissions']}
REQUEST={
 'User':('ManagementDTOs.AssignRoleDTO',[('roleId','Long')]),
 'Role':('ManagementDTOs.NameDTO',[('name','String')])}
DOMAIN={
 'User':([('data','Data.User')],['requireRoleAssignable']),
 'Role':([('data','Data.Role')],['requireBaseRole'])}

def classes():
 for module in ['User','Role','Department','System','Permission']:
  modes=[('shared','')] if module not in DOMAIN else []
  for mode,prefix in modes:
   title=MODULES[module][0];label={'structured':'结构化','ddd':'DDD','shared':'共享'}[mode]
   d=D(f'class-{mode}-{module.lower()}',f'{title}模块 {label} 类图',1180,1710)
   methods=METHODS[module]
   a=cls(d,module+'Controller',30,110,330,methods)
   b=cls(d,module+'UseCase',425,110,330,methods,interface=True)
   c=cls(d,prefix+module+'Service',820,110,330,methods)
   ref(d,a,b,[(360,190),(425,190)],'service')
   dep(d,c,b,[(820,174),(755,174)],True)
   request=cls(d,REQUEST[module][0],30,500,330,attrs=REQUEST[module][1]) if module in REQUEST else None
   data=cls(d,'Data.'+module,425,500,330,attrs=FIELDS[module],stereo='record')
   store=cls(d,'ManagementStore',820,500,330,STORE[module],interface=True)
   dep(d,c,data,[(850,bottom(c)+5),(850,440),(590,440),(590,490)])
   ref(d,c,store,[(985,bottom(c)+5),(985,490)],'store')
   command_name='Data.Name' if module == 'Role' else None
   if command_name:
    command=cls(d,command_name,30,730,330,attrs=REQUEST[module][1],stereo='record')
    copy=cls(d,'CloneFactory',30,1010,330,['copy'],stereo='utility')
    dep(d,a,copy,[(30,285),(12,285),(12,1060),(25,1060)])
    dep(d,copy,command,[(195,1005),(195,bottom(command)+10)])
   policy=cls(d,'AccessPolicy',425,1010,330,['require','scope','allowed'])
   adapter=cls(d,'JpaManagementStore',820,1010,330,STORE[module])
   dep(d,adapter,store,[(985,1005),(985,bottom(store)+10)],True)
   if request:dep(d,a,request,[(195,bottom(a)+5),(195,490)])
   ref(d,c,policy,[(1150,280),(1168,280),(1168,940),(590,940),(590,1010)],'access')
   if mode=='ddd':
    attrs,ops=DOMAIN[module]
    entity=cls(d,module,425,1290,330,ops,attrs)
    y=min(1400,bottom(entity)-20)
    dep(d,c,entity,[(1150,320),(1175,320),(1175,y),(765,y)])
   else:
    note(d,30,1310,725,['Data 是共享查询结果及持久化契约。','参数及返回类型见对应功能调用表。'])
   repository=cls(d,module+'JpaRepository',820,1460,330,(['findById','findByDepartmentId'] if module=='User' else ['findAll'] if module=='Department' else ['findById','save','deleteById']),interface=True)
   ref(d,adapter,repository,[(985,bottom(adapter)+5),(985,1450)])
   d.text(590,1660,('继承操作及 RoleHierarchy 见 RBAC1 专题类图。' if module=='Role' else 'Controller 依赖端口，Service 实现端口；JPA 适配器实现 ManagementStore。'),20,True)
 domain()

def domain():
 d=D('domain','DDD 领域对象类图',1000,980)
 user=cls(d,'User',35,105,430,['assign','revoke','requireRoleAssignable'],DOMAIN['User'][0],stereo='aggregate root')
 role=cls(d,'Role',535,105,430,['grant','revoke','requireBaseRole'],DOMAIN['Role'][0],stereo='aggregate root')
 ud=cls(d,'Data.User',35,360,430,attrs=FIELDS['User'],stereo='record')
 rd=cls(d,'Data.Role',535,360,430,attrs=FIELDS['Role'],stereo='record')
 graph=cls(d,'RoleHierarchy',535,650,430,['requireAcyclic'],static_methods=['requireAcyclic'])
 ref(d,user,ud,[(250,bottom(user)),(250,360)],'data')
 ref(d,role,rd,[(750,bottom(role)),(750,360)],'data')
 dep(d,user,rd,[(465,212),(500,212),(500,420),(535,420)])
 dep(d,role,graph,[(965,210),(985,210),(985,720),(965,720)])
 note(d,35,820,930,['User 校验角色在部门可分配集合内。Role 校验基础角色可分配性并委托无环规则。','应用服务通过 ManagementStore 查询 department_role，并从 EffectiveAccessStore 取得可达集合。'])


def supporting():
 selection_class();persistence();common_sequences();authentication()


def selection_class():
 d=D('class-selection','共享授权候选查询 类图',1100,1220)
 svc=cls(d,'SelectionService',360,390,390,['roles','systems','permissions'])
 for i,name in enumerate(['RoleController','SystemController','PermissionController']):
  ctrl=cls(d,name,30+i*365,100,330,['options'])
  ref(d,ctrl,svc,[(195+i*365,bottom(ctrl)),(195+i*365,320),(555,320),(555,390)],'selections')
 policy=cls(d,'AccessPolicy',30,850,450,['require','allowed','scope'])
 store=cls(d,'ManagementStore',620,850,450,['roles','systems','permissions'],interface=True)
 ref(d,svc,policy,[(360,495),(255,495),(255,850)],'access')
 ref(d,svc,store,[(750,495),(845,495),(845,850)],'store')
 note(d,30,1080,1040,['三个只读候选接口共用授权任务许可；数据仍由同一 ManagementStore 分页读取。'])


def persistence():
 d=D('class-persistence','共享持久化适配器 类图',1160,1030)
 adapters=[
  ('ManagementStore',30,['createRole','renameRole','deleteRole'],
   'RoleJpaRepository',['findById','save','deleteById']),
  ('EffectiveAccessStore',410,['reachableRoles','rolesForUser','effectiveRolePermissions'],
   'RoleInheritanceJpaRepository',['juniorIds']),
  ('SessionStore',790,['save','find','revoke'],
   'LoginSessionJpaRepository',['findById','save','revoke']),
 ]
 for name,x,methods,repository_name,repositories in adapters:
  port=cls(d,name,x,110,340,methods,interface=True)
  adapter=cls(d,'Jpa'+name,x,380,340,methods)
  repository=cls(d,repository_name,x,680,340,repositories,interface=True)
  mid=x+170
  dep(d,adapter,port,[(mid,375),(mid,bottom(port))],True)
  ref(d,adapter,repository,[(mid,bottom(adapter)),(mid,680)])
 note(d,30,925,1100,['三个适配器委托给 Spring Data JPA 仓储。有效授权查询逐层读取基础角色。'])
 for stem,title,steps in [
 ('adapter-insert','JPA 角色适配器 新建顺序图',[
  (0,1,'createRole(departmentId, name)'),(1,2,'save(new RoleEntity(name))'),(1,2,'save(new DepartmentRoleEntity(departmentId, id))'),
  (2,1,'生成编号'),(1,0,'返回 Data.Role')]),
 ('adapter-update','JPA 角色适配器 更新顺序图',[
  (0,1,'renameRole(id, name)'),(1,2,'findById(id)'),(2,1,'事务内受管 RoleEntity'),
  (1,1,'role.rename(name)'),(1,0,'返回；提交时同步实体')]),
 ('adapter-delete','JPA 角色适配器 删除顺序图',[
  (0,1,'deleteRole(id)'),(1,2,'deleteById(id)'),(2,1,'当前事务记录删除'),
  (1,0,'返回；提交时数据库校验引用')])]:
  seq=Sequence(stem,title,[('service','RoleUseCase'),('adapter','JpaManagementStore'),('roles','RoleJpaRepository')],height=195+(len(steps)-1)*81+138)
  for i,(a,b,text) in enumerate(steps):
   y=195+i*81
   seq.msg(a,b,y,text,end=195+(len(steps)-1)*81 if i==0 else y+39,reply=(a==2 or b==0))
  seq.note(y+58,'写入在服务事务内执行。外键或唯一约束冲突返回 409。')


def common_sequences():
 for stem,title,parts,messages,note in [
 ('flow-copy','API 边界对象拷贝 顺序图',[('api','RoleController'),('copy','CloneFactory'),('port','RoleUseCase')],[(0,1,'copy(new Data.Name(null), request)'),(1,0,'返回 Data.Name'),(0,2,'create(current.get(), command)'),(2,0,'Data.Role；201 Location')],'@Valid 已完成格式校验；生成的 copy 仅覆盖 @CopyTo 声明类型，拒绝未知输入字段。'),
 ('flow-adapter','持久化读取与数据映射 顺序图',[('service','UserUseCase'),('store','JpaManagementStore'),('users','UserJpaRepository')],[(0,1,'user(id)'),(1,2,'findById(id)'),(2,1,'返回 UserEntity 或空结果'),(1,0,'返回 Data.User 或对象缺失错误')],'JPA 负责实体和表的映射，适配器把持久化实体转换为共享 Data。')]:
  seq=Sequence(stem,title,parts,height=608)
  for i,(a,b,text) in enumerate(messages):seq.msg(a,b,195+i*89,text,reply=(b==0 or (a==2 and b==1)))
  seq.note(525,note)

 seq=Sequence('flow-preflight','受保护请求 校验顺序图',[('filter','BearerFilter'),('decoder','JwtDecoder'),('sessions','SessionStore'),('store','ManagementStore'),('effective','EffectiveAccessStore')],height=1018)
 for i,(a,b,text,reply) in enumerate([
  (0,1,'decode(Authorization 中的令牌)',False),(1,0,'验签后的 JWT；失败抛出异常',True),
  (0,2,'find(jti)；核验用户及有效期',False),(2,0,'Session 或认证失败',True),
  (0,3,'user(userId)',False),(3,0,'当前账号',True),
  (0,4,'permissionsForUser(userId, system)',False),(4,0,'当前 login 权限',True),
  (0,0,'设置 Data.Identity；chain.doFilter',False)]):seq.msg(a,b,195+i*82,text,reply=reply)
 seq.note(927,'认证失败终止请求并返回 401；login 撤销返回 403；数据库故障返回 503。业务 Service 另查操作许可及部门。')

def authentication():
 seq=Sequence('flow-login-session','建立登录会话与签发凭据',[('auth','AuthService'),('sessions','SessionStore'),('encoder','JwtEncoder')],height=675)
 seq.msg(0,1,195,'save(UUID, userId, expiresAt)',end=249)
 seq.msg(1,0,251,'会话写入当前事务',reply=True)
 seq.msg(0,2,329,'encode(RS256, iss/sub/aud/jti/iat/exp)',end=393)
 seq.msg(2,0,398,'JWT accessToken',reply=True)
 seq.msg(0,0,486,'返回 LoginResult；事务提交')
 seq.note(581,'账号及目标系统 login 权限先校验。签发失败时回滚会话写入；成功响应包含 accessToken、tokenType、expiresIn。')
 d=D('class-auth-request','Bearer 认证与实时鉴权 类图',1120,1450)
 f=cls(d,'BearerFilter',30,120,470,['doFilterInternal'],[('decoder','JwtDecoder'),('sessions','SessionStore'),('store','ManagementStore'),('effectiveAccess','EffectiveAccessStore')])
 decoder=cls(d,'JwtDecoder',630,120,450,['decode'],interface=True)
 sessions=cls(d,'SessionStore',630,470,450,['find'],interface=True)
 store=cls(d,'ManagementStore',630,775,450,['user'],interface=True)
 effective=cls(d,'EffectiveAccessStore',630,1030,450,['permissionsForUser'],interface=True)
 current=cls(d,'CurrentIdentity',30,830,470,['get'])
 context=cls(d,'SecurityContextHolder',30,1190,470,['getContext','clearContext'],stereo='framework')
 ref(d,f,decoder,[(505,215),(620,215)],'decoder')
 ref(d,f,sessions,[(505,300),(565,300),(565,550),(620,550)])
 ref(d,f,store,[(505,285),(585,285),(585,855),(620,855)])
 ref(d,f,effective,[(505,320),(550,320),(550,1120),(620,1120)])
 dep(d,f,context,[(25,250),(10,250),(10,1140),(265,1140),(265,1180)])
 dep(d,current,context,[(160,bottom(current)+5),(160,1180)])
 note(d,630,1250,450,['Filter 设置并在 finally 清理身份。','CurrentIdentity 供 Controller 读取。','后续每次请求重新检查当前权限。'])
