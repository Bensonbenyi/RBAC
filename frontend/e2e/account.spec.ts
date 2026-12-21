import { test, expect } from './fixtures';
import { scalar } from './support/db';
import { apiLogin, bearer } from './support/actions';

test.describe('改密与课程身份登录', () => {
  test('BB-AUTH-10-01 正常情况：改密后旧密码失败、新密码成功，其他会话失效', async ({ page }) => {
    const current = await apiLogin(page, {
      username: 'viewer',
      systems: ['course-project-management'],
    });
    const other = await apiLogin(page, {
      username: 'viewer',
      systems: ['course-project-management'],
    });
    const before = await scalar<string>(
      "select password_hash from app_user where username = 'viewer'",
    );

    const changed = await page.request.put('/auth/password', {
      headers: bearer(current),
      data: { currentPassword: '13800000000', newPassword: 'new-secret-2026' },
    });
    expect(changed.status(), await changed.text()).toBe(204);

    const after = await scalar<string>(
      "select password_hash from app_user where username = 'viewer'",
    );
    expect(after).not.toBe(before);
    expect(after).toMatch(/^\$2[aby]\$/);
    expect(
      await scalar<number>('select count(*) from login_session where revoked_at is null'),
    ).toBe(1);
    expect((await page.request.get('/auth/me', { headers: bearer(other) })).status()).toBe(401);

    const oldLogin = await page.request.post('/auth/login', {
      data: {
        username: 'viewer',
        password: '13800000000',
        systems: ['course-project-management'],
      },
    });
    expect(oldLogin.status()).toBe(401);
    const newLogin = await page.request.post('/auth/login', {
      data: {
        username: 'viewer',
        password: 'new-secret-2026',
        systems: ['course-project-management'],
      },
    });
    expect(newLogin.status(), await newLogin.text()).toBe(200);
    const token = (await newLogin.json()).accessToken as string;
    const me = await page.request.get('/auth/me', { headers: bearer(token) });
    expect(me.status()).toBe(200);
    expect((await me.json()).roles).toEqual(['teacher']);
  });

  test('BB-AUTH-10-02 异常情况：错误当前密码、过短新密码和相同新密码分别拒绝', async ({ page }) => {
    const token = await apiLogin(page, {
      username: 'viewer',
      systems: ['course-project-management'],
    });
    const change = (currentPassword: string, newPassword: string) =>
      page.request.put('/auth/password', {
        headers: bearer(token),
        data: { currentPassword, newPassword },
      });

    expect((await change('wrong-password', 'new-secret-2026')).status()).toBe(401);
    expect((await change('13800000000', 'short')).status()).toBe(400);
    expect((await change('13800000000', '13800000000')).status()).toBe(400);
    expect(
      await scalar<string>("select password_hash from app_user where username = 'viewer'"),
    ).toMatch(/^\$2[aby]\$/);
    expect((await page.request.get('/auth/me', { headers: bearer(token) })).status()).toBe(200);
  });

  test('BB-AUTH-02-05 正常情况：课程目标系统登录后按课程权限与界面目录判定', async ({ page }) => {
    const token = await apiLogin(page, {
      username: 'viewer',
      systems: ['course-project-management'],
    });
    const allowed = await page.request.get('/auth/permissions/MCO', { headers: bearer(token) });
    expect(allowed.status()).toBe(200);
    expect((await allowed.json()).allowed).toBe(true);
    const denied = await page.request.get('/auth/permissions/MTR', { headers: bearer(token) });
    expect(denied.status()).toBe(200);
    expect((await denied.json()).allowed).toBe(false);
    const api = await page.request.get('/auth/api-permissions/reviewCourse', {
      headers: bearer(token),
    });
    expect(api.status()).toBe(200);
    expect((await api.json()).allowed).toBe(false);
    const me = await (await page.request.get('/auth/me', { headers: bearer(token) })).json();
    expect(me.roles).toEqual(['teacher']);
    expect(me.permissions).toContain('MCO');
    expect(me.permissions).not.toContain('ui.users');
  });
});
