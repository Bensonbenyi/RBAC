// @vitest-environment jsdom
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { mount, flushPromises } from '@vue/test-utils';
import { auth, request } from './auth';
import ProfileView from './views/ProfileView.vue';
import AuditView from './views/AuditView.vue';

afterEach(() => {
  vi.unstubAllGlobals();
});

beforeEach(() => {
  auth.token = 'test-token';
  auth.me = {
    subject: '1',
    no: 'admin',
    name: '演示管理员',
    departmentId: 1,
    roles: ['admin'],
    permissions: ['ui.audit'],
  };
});

test('违反约束的错误包含约束名称与 constraintKey', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn(
      async () =>
        new Response(
          JSON.stringify({
            code: 'CONSTRAINT_VIOLATED',
            message: '违反约束：E2E 无角色',
            constraintKey: 'e2e-zero-role',
            constraintType: 'CARDINALITY',
          }),
          { status: 409, headers: { 'Content-Type': 'application/json' } },
        ),
    ),
  );
  await expect(request('/api/users/1/roles', 'POST', { roleId: 1 })).rejects.toThrow(
    '违反约束：E2E 无角色（e2e-zero-role）',
  );
});

test('个人资料改密校验长度并提交 PUT /auth/password', async () => {
  const calls: string[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn(async (url: string, init?: RequestInit) => {
      calls.push(`${init?.method ?? 'GET'} ${url}`);
      if (url === '/auth/me') return new Response(JSON.stringify(auth.me), { status: 200 });
      if (url === '/auth/password') return new Response(null, { status: 204 });
      return new Response('{}', { status: 200 });
    }),
  );
  const view = mount(ProfileView);
  await flushPromises();
  await view.get('input[autocomplete="current-password"]').setValue('13800000000');
  await view.get('input[autocomplete="new-password"]').setValue('short');
  const inputs = view.findAll('input[autocomplete="new-password"]');
  await inputs[1].setValue('short');
  await view.get('form').trigger('submit');
  await flushPromises();
  expect(view.get('[role="alert"]').text()).toContain('8 至 72 字节');
  expect(calls.filter((call) => call.includes('/auth/password'))).toHaveLength(0);

  await inputs[0].setValue('new-secret-2026');
  await inputs[1].setValue('new-secret-2026');
  await view.get('form').trigger('submit');
  await vi.waitFor(() => {
    expect(view.text()).toContain('密码已修改，其他设备的会话已退出');
  });
  expect(calls.filter((call) => call === 'PUT /auth/password')).toHaveLength(1);
  view.unmount();
});

test('审计服务 503 显示稍后重试并保留页面状态', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          items: [
            {
              id: '1',
              occurredAt: '2026-12-16T00:00:00Z',
              eventType: 'LOGIN_SUCCESS',
              outcome: 'SUCCESS',
              actorId: '1',
              actorUsername: 'admin',
              actorDepartmentId: '1',
              targetSystem: 'rbac',
              action: 'login',
              targetType: 'SESSION',
              targetId: 's1',
              reasonCode: null,
              requestId: 'r1',
              traceId: 't1',
              clientIp: null,
              durationMs: 10,
            },
          ],
          page: 0,
          size: 20,
          total: 1,
        }),
        { status: 200 },
      ),
    )
    .mockResolvedValueOnce(
      new Response(JSON.stringify({ code: 'AUDIT_UNAVAILABLE', message: '审计服务暂不可用' }), {
        status: 503,
        headers: { 'Content-Type': 'application/json' },
      }),
    );
  vi.stubGlobal('fetch', fetchMock);
  const view = mount(AuditView);
  await flushPromises();
  expect(view.find('tbody tr').text()).toContain('LOGIN_SUCCESS');
  await view.get('form').trigger('submit');
  await flushPromises();
  expect(view.get('[role="alert"]').text()).toBe('审计服务暂不可用，请稍后重试');
  expect(view.find('tbody tr').text()).toContain('LOGIN_SUCCESS');
  view.unmount();
});
