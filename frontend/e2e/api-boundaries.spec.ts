import { expect, type APIResponse } from '@playwright/test';
import { test as fixtureTest } from './fixtures';
import { scalar } from './support/db';
import { apiLogin, bearer } from './support/actions';

async function expectProblem(response: APIResponse, status: number, code: string): Promise<void> {
  const body = await response.json().catch(() => null);
  expect(response.status(), JSON.stringify(body)).toBe(status);
  expect(body?.code).toBe(code);
}

fixtureTest.describe('接口边界与鉴权边界（浏览器代理到后端与数据库）', () => {
  fixtureTest(
    'BB-USER-01-04 异常情况：缺少令牌、错误方案和畸形令牌均返回 401',
    async ({ page }) => {
      let response = await page.request.get('/api/users');
      await expectProblem(response, 401, 'UNAUTHORIZED');
      response = await page.request.get('/api/users', { headers: { Authorization: 'Basic x' } });
      await expectProblem(response, 401, 'UNAUTHORIZED');
      response = await page.request.get('/api/users', { headers: bearer('not-a-jwt') });
      await expectProblem(response, 401, 'UNAUTHORIZED');
      expect(await scalar('select count(*) from login_session')).toBe(0);
    },
  );

  fixtureTest('BB-USER-01-03 边界值：page 与 size 的上下边界和非法类型', async ({ page }) => {
    const token = await apiLogin(page);
    const headers = bearer(token);
    const total = await scalar<number>('select count(*) from app_user where department_id = 1');

    let response = await page.request.get('/api/users?page=0&size=1', { headers });
    expect(response.status()).toBe(200);
    let body = await response.json();
    expect(body.items).toHaveLength(1);
    expect(body.total).toBe(total);

    response = await page.request.get('/api/users?page=0&size=100', { headers });
    expect(response.status()).toBe(200);
    body = await response.json();
    expect(body.items).toHaveLength(total);
    expect(body.total).toBe(total);

    for (const query of ['page=-1', 'page=1000001', 'page=abc', 'size=0', 'size=101', 'size=-1']) {
      response = await page.request.get(`/api/users?${query}`, { headers });
      await expectProblem(response, 400, 'INVALID_ARGUMENT');
    }

    response = await page.request.get('/api/users?page=1000000&size=100', { headers });
    expect(response.status()).toBe(200);
    body = await response.json();
    expect(body.items).toHaveLength(0);
    expect(body.total).toBe(total);
  });

  fixtureTest(
    'BB-USER-06-03 BB-ROLE-06-02 BB-PERM-01-02 异常值：编号 0、负数、未知编号和超大编号',
    async ({ page }) => {
      const token = await apiLogin(page);
      const headers = bearer(token);

      for (const path of [
        '/api/users/0/roles',
        '/api/users/-1/roles',
        '/api/systems/0/permissions',
        '/api/roles/0/permissions',
      ]) {
        await expectProblem(await page.request.get(path, { headers }), 400, 'INVALID_ARGUMENT');
      }

      await expectProblem(
        await page.request.get('/api/users/999999/roles', { headers }),
        404,
        'NOT_FOUND',
      );
      await expectProblem(
        await page.request.get('/api/systems/999999/permissions', { headers }),
        404,
        'NOT_FOUND',
      );
    },
  );

  fixtureTest('BB-PERM-05-02 异常值：未知路径、错误方法和缺少必要参数', async ({ page }) => {
    const token = await apiLogin(page);
    const headers = bearer(token);

    await expectProblem(await page.request.get('/api/nope', { headers }), 404, 'NOT_FOUND');
    await expectProblem(
      await page.request.post('/api/users', { headers }),
      405,
      'METHOD_NOT_ALLOWED',
    );
    await expectProblem(
      await page.request.delete('/api/users', { headers }),
      405,
      'METHOD_NOT_ALLOWED',
    );
    await expectProblem(
      await page.request.get('/api/permissions/options', { headers }),
      400,
      'INVALID_ARGUMENT',
    );
    await expectProblem(
      await page.request.get('/api/departments?size=101', { headers }),
      400,
      'INVALID_ARGUMENT',
    );
  });

  fixtureTest(
    'BB-ROLE-03-05 异常值：请求体缺字段、未知字段、畸形 JSON 和错误类型均返回 400',
    async ({ page }) => {
      const token = await apiLogin(page);
      const headers = bearer(token);

      for (const data of [
        {},
        { name: '角色', unknownField: true },
        { name: '   ' },
        { name: '超'.repeat(101) },
      ]) {
        const response = await page.request.post('/api/roles', { headers, data });
        await expectProblem(response, 400, 'INVALID_ARGUMENT');
      }

      const numericName = await page.request.post('/api/roles', {
        headers,
        data: { name: 123 },
      });
      expect(numericName.status()).toBe(201);
      expect((await numericName.json()).name).toBe('123');

      const malformed = await page.request.post('/api/roles', {
        headers: { ...headers, 'Content-Type': 'application/json' },
        data: '{"name":',
      });
      await expectProblem(malformed, 400, 'INVALID_ARGUMENT');

      const wrongType = await page.request.post('/api/roles/1/inherited-roles', {
        headers,
        data: { juniorId: 'abc' },
      });
      await expectProblem(wrongType, 400, 'INVALID_ARGUMENT');
      expect(
        await scalar("select count(*) from `role` where name = '角色' or char_length(name) = 101"),
      ).toBe(0);
      expect(await scalar('select count(*) from `role` where name = ?', ['123'])).toBe(1);
    },
  );

  fixtureTest(
    'BB-AUTH-01-04 边界值：登录用户名 128 字符、密码 256 字符、系统列表非空且不重复',
    async ({ page }) => {
      const login = (data: unknown) => page.request.post('/auth/login', { data });

      await expectProblem(
        await login({ username: 'u'.repeat(129), password: '13800000000', systems: ['rbac'] }),
        400,
        'BAD_REQUEST',
      );
      await expectProblem(
        await login({ username: 'u'.repeat(128), password: '13800000000', systems: ['rbac'] }),
        401,
        'UNAUTHORIZED',
      );
      await expectProblem(
        await login({ username: 'admin', password: '1'.repeat(257), systems: ['rbac'] }),
        400,
        'BAD_REQUEST',
      );
      await expectProblem(
        await login({ username: 'admin', password: '1'.repeat(256), systems: ['rbac'] }),
        400,
        'INVALID_PASSWORD_LENGTH',
      );
      await expectProblem(
        await login({ username: 'admin', password: '13800000000', systems: [] }),
        400,
        'BAD_REQUEST',
      );
      await expectProblem(
        await login({ username: 'admin', password: '13800000000', systems: ['rbac', 'rbac'] }),
        400,
        'BAD_REQUEST',
      );
      await expectProblem(
        await login({ username: 'admin', password: '13800000000', systems: ['unknown'] }),
        403,
        'FORBIDDEN',
      );
      expect(await scalar('select count(*) from login_session')).toBe(0);
    },
  );

  fixtureTest(
    'BB-AUTH-02-06 异常情况：跨目标系统请求按令牌受众与目标系统许可拒绝',
    async ({ page }) => {
      const courseToken = await apiLogin(page, {
        username: 'reviewer',
        systems: ['course-project-management'],
      });
      await expectProblem(
        await page.request.get('/api/users', { headers: bearer(courseToken) }),
        403,
        'FORBIDDEN',
      );

      const rbacToken = await apiLogin(page);
      await expectProblem(
        await page.request.get('/auth/me', {
          headers: { ...bearer(rbacToken), 'X-Target-System': 'course-project-management' },
        }),
        403,
        'FORBIDDEN',
      );

      const both = await apiLogin(page, { systems: ['rbac', 'course-project-management'] });
      const me = await page.request.get('/auth/me', {
        headers: { ...bearer(both), 'X-Target-System': 'course-project-management' },
      });
      expect(me.status()).toBe(200);
      const body = await me.json();
      expect(body.roles).toContain('admin');
      expect(body.permissions).toContain('MCO');
      expect(body.permissions).not.toContain('ui.users');
    },
  );

  fixtureTest(
    'BB-AUTH-06-03 权限边界：界面码与 API 码分别判断，未知操作返回 404',
    async ({ page }) => {
      const admin = await apiLogin(page);
      const token = await apiLogin(page, { username: 'limited' });
      const check = async (path: string) =>
        (await (await page.request.get(path, { headers: bearer(token) })).json()).allowed;

      expect(await check('/auth/permissions/ui.users')).toBe(true);
      expect(await check('/auth/permissions/ui.roles')).toBe(false);
      expect(await check('/auth/permissions/user.view')).toBe(false);
      expect(await check('/auth/permissions/not-a-ui-code')).toBe(false);
      expect(await check('/auth/api-permissions/user.list')).toBe(true);
      expect(await check('/auth/api-permissions/role.list')).toBe(false);

      await expectProblem(
        await page.request.get('/auth/api-permissions/not-a-real-operation', {
          headers: bearer(admin),
        }),
        404,
        'API_OPERATION_NOT_FOUND',
      );
      await expectProblem(
        await page.request.get(`/auth/api-permissions/${'x'.repeat(129)}`, {
          headers: bearer(admin),
        }),
        400,
        'BAD_REQUEST',
      );
      await expectProblem(
        await page.request.get(`/auth/api-permissions/${'x'.repeat(128)}`, {
          headers: bearer(admin),
        }),
        404,
        'API_OPERATION_NOT_FOUND',
      );

      expect((await page.request.get('/api/users', { headers: bearer(token) })).status()).toBe(200);
      await expectProblem(
        await page.request.get('/api/roles', { headers: bearer(token) }),
        403,
        'FORBIDDEN',
      );
    },
  );

  fixtureTest(
    'BB-USER-01-02 异常情况：无效令牌或已撤销令牌不能读取数据库资源',
    async ({ page }) => {
      const token = await apiLogin(page);
      const logout = await page.request.post('/auth/logout', { headers: bearer(token) });
      expect(logout.status()).toBe(204);

      await expectProblem(
        await page.request.get('/api/users', { headers: bearer(token) }),
        401,
        'UNAUTHORIZED',
      );
      expect(await scalar<Date | null>('select revoked_at from login_session')).not.toBeNull();
    },
  );
});
