import { reactive } from 'vue';
const key = 'rbac-token';
export interface Me {
  subject: string;
  no: string;
  name: string;
  departmentId: number;
  roles: string[];
  permissions: string[];
}
export const auth = reactive({ token: sessionStorage.getItem(key) || '', me: null as Me | null });
export function saveToken(token: string) {
  auth.token = token;
  sessionStorage.setItem(key, token);
}
export function clearToken() {
  saveToken('');
  auth.me = null;
}
export async function request<T>(path: string, method = 'GET', body?: unknown): Promise<T> {
  const response = await fetch(path, {
    method,
    headers: {
      ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
      ...(auth.token ? { Authorization: `Bearer ${auth.token}` } : {}),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (!response.ok) {
    if (response.status === 401) clearToken();
    if (response.status === 403 && path !== '/auth/me')
      await refresh().catch(() => {
        auth.me = null;
      });
    const problem = await response.json().catch(() => ({ message: '服务暂不可用' }));
    if (problem.constraintKey) {
      const message = problem.message || '写入违反关系约束';
      const text = message.startsWith('违反约束：') ? message : `违反约束：${message}`;
      throw new Error(`${text}（${problem.constraintKey}）`);
    }
    throw new Error(`${response.status} ${problem.message || '请求失败'}`);
  }
  const text = await response.text();
  return text ? (JSON.parse(text) as T) : (undefined as T);
}
export async function refresh() {
  auth.me = await request<Me>('/auth/me');
}
export function allowed(code: string) {
  return auth.me?.permissions.includes(code) || false;
}
export interface Page<T> {
  items: T[];
  page: number;
  size: number;
  total: number;
}
export interface Named {
  id: string;
  name: string;
}
export interface DepartmentNode extends Named {
  parentId: string | null;
  children: DepartmentNode[];
}
export interface User extends Named {
  username: string;
  departmentId: string;
}
export interface Role extends Named {
  departmentId: string;
}
export interface System extends Named {
  systemKey: string;
}
export interface Permission extends Named {
  systemId: string;
  code: string;
}

/** MongoDB 审计记录，编号以字符串传输以保留精度。 */
export interface AuditLog {
  id: string;
  occurredAt: string;
  eventType: string;
  outcome: string;
  actorId: string | null;
  actorUsername: string | null;
  actorDepartmentId: string | null;
  targetSystem: string | null;
  action: string;
  targetType: string;
  targetId: string;
  reasonCode: string | null;
  requestId: string;
  traceId: string;
  clientIp: string | null;
  durationMs: number | null;
}

/** 管理后台列表的默认每页记录数，与后端默认值一致并随请求显式传递。 */
export const PAGE_SIZE = 20;

/** RBAC2 约束定义；后端响应 VO 将 scopeRef 与 id 一样转为字符串以保留编号精度。 */
export interface Constraint extends Named {
  key: string;
  type: string;
  relationType: string;
  scopeType: string;
  scopeRef: string | null;
  parameters: Record<string, unknown>;
  enabled: boolean;
  description: string | null;
}

/** 遍历有界分页，授权下拉框展示完整目录。 */
export async function allPages<T>(path: string): Promise<T[]> {
  const items: T[] = [];
  for (let page = 0; ; page++) {
    const data = await request<Page<T>>(
      `${path}${path.includes('?') ? '&' : '?'}page=${page}&size=100`,
    );
    items.push(...data.items);
    if (items.length >= data.total || data.items.length === 0) return items;
  }
}
