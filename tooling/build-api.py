#!/usr/bin/env python3
"""从当前接口目录构建 OpenAPI 3.0 与本地 Swagger UI。"""
from pathlib import Path
import json,re,sys,shutil
ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/'docs/redesign/tools'))
from v33_catalog import OPS
R=ROOT/'docs/api';version=(ROOT/'docs/redesign/VERSION').read_text().strip()
def obj(properties,required=()):return dict(type='object',properties=properties,additionalProperties=False,**({'required':list(required)} if required else {}))
def ref(name):return {'$ref':'#/components/schemas/'+name}
def arr(name):return {'type':'array','items':ref(name)}
string={'type':'string'};id_schema={'type':'string','pattern':'^[1-9][0-9]*$','description':'BIGINT 以字符串返回，避免前端精度丢失'}
name={'type':'string','minLength':1,'maxLength':100,'pattern':r'.*\S.*'}
integer_id={'type':'integer','format':'int64','minimum':1}
identity_operations={
 'AUTH-01':'login','AUTH-02':'getIdentityCurrentUser','AUTH-03':'logout',
 'AUTH-05':'checkIdentityPermission','AUTH-06':'getApiAuthority','AUTH-07':'lookupIdentityUser',
 'AUTH-08':'listIdentityDepartments','AUTH-09':'listIdentityDepartmentUsers',
 'AUTH-11':'listApiAuthorities',
}
schemas={
 'Login':obj({'username':{'type':'string','minLength':1,'maxLength':128},'password':{'type':'string','format':'password','minLength':1,'maxLength':256,'writeOnly':True,'description':'演示账号初始密码为手机号，登录后可通过 PUT /auth/password 修改'},'systems':{'type':'array','minItems':1,'uniqueItems':True,'items':{'type':'string','minLength':1}}},['username','password','systems']),
 'LoginResult':obj({'accessToken':string,'tokenType':{'type':'string','enum':['Bearer']},'expiresIn':{'type':'integer','minimum':1}},['accessToken','tokenType','expiresIn']),
 'Me':obj({'subject':string,'no':string,'name':string,'departmentId':integer_id,'roles':{'type':'array','items':string},'permissions':{'type':'array','items':string,'description':'当前系统有效界面码'}},['subject','roles','permissions']),
 'Allowed':obj({'allowed':{'type':'boolean'}},['allowed']),
 'IdentityUser':obj({'userId':string,'no':string,'name':string},['userId','no','name']),
 'IdentityDepartment':obj({'id':integer_id,'code':string,'name':string,'parentId':dict(integer_id,nullable=True),'hasChildren':{'type':'boolean'}},['id','code','name','hasChildren']),
 'IdentityDepartmentUser':obj({'userId':string,'no':string,'name':string,'departmentId':integer_id,'departmentName':string},['userId','no','name','departmentId','departmentName']),
 'Error':obj({'code':string,'message':string,'constraintKey':string,'constraintType':string,'details':{'type':'object','additionalProperties':True}}),
 'ApiAuthority':obj({'operationId':string,'allowed':{'type':'boolean'}},['operationId','allowed']),
 'ApiAuthorityList':obj({'operationIds':{'type':'array','items':string,'description':'当前用户在当前目标系统中可调用的全部后端 API 全局权限码，来自角色-权限有效集合且剔除界面权限码'}},['operationIds']),
 'Name':obj({'name':name},['name']),
 'AssignRole':obj({'roleId':{'type':'integer','format':'int64','minimum':1}},['roleId']),
 'GrantPermission':obj({'permissionId':integer_id},['permissionId']),
 'InheritRole':obj({'juniorId':integer_id},['juniorId']),
 'ChangePassword':obj({'currentPassword':{'type':'string','format':'password','maxLength':256,'writeOnly':True},'newPassword':{'type':'string','format':'password','minLength':8,'maxLength':72,'writeOnly':True,'description':'按 UTF-8 字节计的最小长度'}}),
 'Constraint':obj({'id':id_schema,'key':string,'name':string,'type':{'type':'string','enum':['CARDINALITY','MUTUAL_EXCLUSION','COEXISTENCE']},'relationType':{'type':'string','enum':['USER_ROLE','ROLE_PERMISSION']},'scopeType':{'type':'string','enum':['GLOBAL','DEPARTMENT','SYSTEM']},'scopeRef':dict(id_schema,nullable=True),'parameters':{'type':'object','additionalProperties':True},'enabled':{'type':'boolean'},'description':dict(string,nullable=True)},['id','key','name','type','relationType','scopeType','parameters','enabled']),
 'ConstraintCreate':obj({'key':{'type':'string','minLength':1,'maxLength':64},'name':name,'type':{'type':'string','enum':['CARDINALITY','MUTUAL_EXCLUSION','COEXISTENCE']},'relationType':{'type':'string','enum':['USER_ROLE','ROLE_PERMISSION']},'scopeType':{'type':'string','enum':['GLOBAL','DEPARTMENT','SYSTEM']},'scopeRef':dict(integer_id,nullable=True),'parameters':{'type':'object','additionalProperties':True},'enabled':{'type':'boolean','default':True},'description':{'type':'string','maxLength':255}},['key','name','type','relationType','scopeType','parameters']),
 'ConstraintPatch':obj({'name':name,'parameters':{'type':'object','additionalProperties':True},'enabled':{'type':'boolean'},'description':{'type':'string','maxLength':255}}),
 'AuditLog':obj({n:dict(string,nullable=True) for n in ['id','eventType','outcome','actorId','actorUsername','actorDepartmentId','targetSystem','action','targetType','targetId','reasonCode','requestId','traceId','clientIp']}|{'occurredAt':{'type':'string','format':'date-time'},'durationMs':{'type':'integer','format':'int64','nullable':True}},['id','occurredAt','eventType','outcome'])}
for entity,fields in {'User':['id','username','name','departmentId'],'Role':['id','name','departmentId'],'Department':['id','name','parentId'],'System':['id','systemKey','name'],'Permission':['id','systemId','code','name']}.items():
 schemas[entity]=obj({n:(dict(id_schema,nullable=True) if n=='parentId' else id_schema if n=='id' or n.endswith('Id') else string) for n in fields})
 schemas['Page'+entity]=obj({'items':arr(entity),'page':{'type':'integer'},'size':{'type':'integer'},'total':{'type':'integer','format':'int64'}})
for entity in ['IdentityDepartment','IdentityDepartmentUser']:
 schemas[entity+'Page']=obj({'items':arr(entity),'page':{'type':'integer','minimum':1},'pageSize':{'type':'integer','minimum':1,'maximum':100},'total':{'type':'integer','minimum':0}},['items','page','pageSize','total'])
for entity in ['Constraint','AuditLog']:
 schemas['Page'+entity]=obj({'items':arr(entity),'page':{'type':'integer','minimum':0},'size':{'type':'integer','minimum':1,'maximum':100},'total':{'type':'integer','minimum':0}},['items','page','size','total'])
actual=set()
for controller in (ROOT/'backend/src/main/java/cn/edu/xmu/rbac/api').rglob('*Controller.java'):
 # TestSupportController is enabled only for end-to-end tests; it is not part of the public API.
 if '/api/support/' in controller.as_posix():
  continue
 source=controller.read_text()
 base_match=re.search(r'@RequestMapping\("([^\"]*)"\)',source)
 base=base_match.group(1) if base_match else ''
 for method,route in re.findall(r'@(Get|Post|Put|Patch|Delete)Mapping(?:\("([^\"]*)"\))?',source):
  actual.add((method.upper(),base+route))
expected={(op.method,op.route) for op in OPS}
assert actual==expected, f'API catalog mismatch: missing={actual-expected}, stale={expected-actual}'
paths={}
for op in OPS:
 operation={'operationId':identity_operations.get(op.key, op.module.lower()+'.'+op.function),'tags':['统一身份鉴权' if op.key in identity_operations else op.module],'summary':op.title,'description':op.rule+'\n\nAPI 许可：'+op.permission,'parameters':[],'responses':{},'security':[] if op.key=='AUTH-01' else [{'Bearer':[]}]}
 for n in re.findall(r'\{([^}]+)\}',op.route):operation['parameters'].append({'name':n,'in':'path','required':True,'schema':{'type':'string','minLength':1,'maxLength':128} if n=='operationId' else {'type':'string','minLength':1} if n in ['permission','userId'] else integer_id})
 if op.key in identity_operations and op.key!='AUTH-01':
  operation['parameters'].append({'name':'X-Target-System','in':'header','description':'可选目标系统，必须在令牌 aud 中。默认使用 aud 首项。','schema':string})
 if op.key in {'AUTH-05','AUTH-08','AUTH-09'}:
  operation['description']+='\n\n课程网页可通过 VITE_IDENTITY_BASE_URL 直连。允许已配置来源以 Bearer 访问。浏览器的 OPTIONS 预检不发送令牌。'
 if op.key in {'AUTH-08','AUTH-09'}:
  operation['parameters'].extend([
   {'name':'keyword','in':'query','schema':dict(string,maxLength=100)},
   {'name':'page','in':'query','schema':{'type':'integer','minimum':1,'default':1}},
   {'name':'pageSize','in':'query','schema':{'type':'integer','minimum':1,'maximum':100,'default':20}}])
  if op.key=='AUTH-08':operation['parameters'].append({'name':'parentId','in':'query','schema':integer_id})
 if op.function in ['list','options']:
  for n,default,minimum,maximum in [('page',0,0,1000000),('size',20,1,100)]:operation['parameters'].append({'name':n,'in':'query','schema':{'type':'integer','default':default,'minimum':minimum,'maximum':maximum}})
 if op.key=='PERM-05':operation['parameters'].append({'name':'systemId','in':'query','required':True,'schema':{'type':'integer','format':'int64','minimum':1}})
 if op.key=='CON-01':
  operation['parameters'].extend([
   {'name':'relationType','in':'query','schema':{'type':'string','enum':['USER_ROLE','ROLE_PERMISSION']}},
   {'name':'enabled','in':'query','schema':{'type':'boolean'}}])
 if op.key in {'AUD-01','AUD-02'}:
  operation['parameters'].extend([
   {'name':'from','in':'query','schema':{'type':'string','format':'date-time'}},
   {'name':'to','in':'query','schema':{'type':'string','format':'date-time'}},
   {'name':'eventType','in':'query','schema':string},
   {'name':'outcome','in':'query','schema':string},
   {'name':'actor','in':'query','schema':string},
   {'name':'targetType','in':'query','schema':string},
   {'name':'targetId','in':'query','schema':string}])
  if op.key=='AUD-02':operation['parameters'].append({'name':'format','in':'query','schema':{'type':'string','enum':['csv'],'default':'csv'}})
 body={'AUTH-01':'Login','AUTH-10':'ChangePassword','USER-07':'AssignRole','ROLE-03':'Name','ROLE-04':'Name','ROLE-07':'GrantPermission','ROLE-11':'InheritRole','CON-03':'ConstraintCreate','CON-04':'ConstraintPatch'}.get(op.key)
 if body:operation['requestBody']={'required':True,'content':{'application/json':{'schema':ref(body)}}}
 status=op.result.split()[0]
 result={'AUTH-01':'LoginResult','AUTH-02':'Me','AUTH-05':'Allowed','AUTH-06':'ApiAuthority','AUTH-07':'IdentityUser','AUTH-08':'IdentityDepartmentPage','AUTH-09':'IdentityDepartmentUserPage','AUTH-11':'ApiAuthorityList'}.get(op.key)
 if op.module!='Auth':
  result=('Page'+op.module if op.function in ['list','options'] else op.module if op.function in ['get','create'] else None)
  if op.module=='Audit' and op.function=='list':result='PageAuditLog'
  if op.function in ['permissions','effectivePermissions']:result=arr('Permission')
  if op.function=='roles' or op.function=='inheritedRoles':result=arr('Role')
 response={'description':op.result}
 # USER-07 responds with 201 and no body.
 if result:response['content']={'application/json':{'schema':ref(result) if isinstance(result,str) else result}}
 if op.key=='AUD-02':response['content']={'text/csv':{'schema':string}}
 if status=='201':response['headers']={'Location':{'description':'新资源地址','schema':string}}
 operation['responses'][status]=response
 for code,description in [('400','输入校验失败或 INVALID_CONSTRAINT_PARAMETERS'),('401','凭据或会话无效'),('403','无操作许可或越界'),('404','对象不存在'),('405','HTTP 方法不支持'),('409','重复、引用冲突、ROLE_CYCLE 或违反 RBAC2 约束（携带 constraintKey、constraintType）'),('500','DATA_INTEGRITY_VIOLATION 完整性校验失败或未预期错误'),('503','数据库、审计或缓存不可用')]:operation['responses'][code]={'description':description,'content':{'application/json':{'schema':ref('Error')}}}
 if op.method=='GET':operation['responses'].pop('409',None)
 if op.key in identity_operations:
  error_codes={'400':'BAD_REQUEST','401':'UNAUTHORIZED','403':'FORBIDDEN','503':'IDENTITY_SERVICE_UNAVAILABLE'}
  missing={'AUTH-06':'API_OPERATION_NOT_FOUND','AUTH-07':'IDENTITY_USER_NOT_FOUND','AUTH-09':'IDENTITY_DEPARTMENT_NOT_FOUND'}.get(op.key)
  if missing:error_codes['404']=missing
  for code,error in error_codes.items():
   operation['responses'][code]['content']['application/json']['example']={'code':error,'message':operation['responses'][code]['description']}
  if not missing:operation['responses'].pop('404')
  operation['responses'].pop('409',None)
 paths.setdefault(op.route,{})[op.method.lower()]=operation
spec={'openapi':'3.0.3','info':{'title':'统一权限管理平台 API','version':version,'description':'RBAC2 关系约束、BCrypt 密码、AES-GCM 姓名电话、HMAC 签名、MongoDB 审计与 Redis 授权缓存；结构化、DDD 与满血响应式模型共用 HTTP 契约。课程前端通过统一身份接口实时读取界面权限和组织目录。'},'servers':[{'url':'/'}],'paths':paths,'components':{'securitySchemes':{'Bearer':{'type':'http','scheme':'bearer','bearerFormat':'JWT'}},'schemas':schemas}}
(R/'openapi.json').write_text(json.dumps(spec,ensure_ascii=False,indent=2)+'\n')
# Swagger UI assets are assembled at build time from the pinned official npm package.
assets=R/'node_modules/swagger-ui-dist'
assert assets.exists(),'Run npm ci --prefix docs/api first'
out=ROOT/'.runtime/api-site';out.mkdir(parents=True,exist_ok=True)
for f in ['swagger-ui-bundle.js','swagger-ui.css']:
 shutil.copyfile(assets/f,out/f)
for f in ['index.html','init.js','openapi.json']:
 shutil.copyfile(R/f,out/f)
print(f'OpenAPI and Swagger UI: {len(OPS)} operations, v{version}')
