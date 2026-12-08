import { test, expect } from './fixtures';
import { rows, scalar } from './support/db';
import { bearer, login, loginAndExpectError, sessionToken } from './support/actions';

test.describe('登录认证与浏览器会话', () => {
  test('正常情况：管理员用用户名和手机号登录并进入个人资料', async ({ page }) => {
    await login(page);

    await expect(page.getByRole('banner').getByText('演示管理员')).toBeVisible();
    for (const menu of ['用户', '角色', '部门', '业务系统', '权限目录', '约束']) {
      await expect(page.getByRole('button', { name: menu, exact: true })).toBeEnabled();
    }

    const sessions = await rows<{
      user_id: number;
      revoked_at: Date | null;
      expires_at: Date;
    }>('select user_id, revoked_at, expires_at from login_session');
    expect(sessions).toHaveLength(1);
    expect(sessions[0].user_id).toBe(1);
    expect(sessions[0].revoked_at).toBeNull();
    expect(new Date(sessions[0].expires_at).getTime()).toBeGreaterThan(Date.now());
  });

  test('正常情况：用户名前后空格在提交前被去除', async ({ page }) => {
    await login(page, '  admin  ', '13800000000');
    await expect(page.getByRole('banner').getByText('演示管理员')).toBeVisible();
    expect(await scalar('select count(*) from login_session where user_id = 1')).toBe(1);
  });

  test.describe('等价类与边界值：合法手机号均可登录', () => {
    for (const [username, phone, name] of [
      ['boundary-min', '13000000000', '最小号段'],
      ['boundary-max', '19999999999', '最大号段'],
    ]) {
      test(`${phone} 落在 1[3-9] + 9 位数字的合法边界内`, async ({ page }) => {
        await login(page, username, phone);
        await expect(page.getByRole('banner').getByText(name)).toBeVisible();
        await expect(page.getByRole('button', { name: '用户', exact: true })).toHaveCount(0);
        const userId = await scalar<number>('select id from app_user where username = ?', [
          username,
        ]);
        expect(await scalar('select count(*) from login_session where user_id = ?', [userId])).toBe(
          1,
        );
      });
    }
  });

  test('异常情况：密码错误、账号不存在和手机号不匹配均返回同一 401', async ({ page }) => {
    for (const [username, password] of [
      ['admin', '13800000001'],
      ['missing-user', '13800000000'],
      ['admin', '13900000000'],
    ]) {
      await loginAndExpectError(page, username, password, /^401 账号或密码错误$/);
    }
    expect(await scalar('select count(*) from login_session')).toBe(0);
  });

  test('异常值：SQL 注入样式用户名按普通账号处理并返回 401', async ({ page }) => {
    await loginAndExpectError(page, "' OR 1=1 --", '13800000000', /^401 账号或密码错误$/);
    expect(await scalar('select count(*) from app_user')).toBeGreaterThan(1);
    expect(await scalar('select count(*) from login_session')).toBe(0);
  });

  test('异常情况：没有目标系统登录许可的账号返回 403 且不创建会话', async ({ page }) => {
    for (const username of ['reviewer', 'viewer', 'other']) {
      await loginAndExpectError(page, username, '13800000000', /^403 无操作权限$/);
    }
    expect(await scalar('select count(*) from login_session')).toBe(0);
  });

  test('边界值：用户名输入框在 64 字符处截断，超长值不会进入后端', async ({ page }) => {
    await page.goto('/');
    const username = page.getByLabel('用户名');
    await username.fill('u'.repeat(65));
    await expect(username).toHaveValue('u'.repeat(64));
    await page.getByLabel('手机号').fill('13800000000');
    await page.getByRole('button', { name: '登录', exact: true }).click();
    await expect(page.getByRole('alert')).toHaveText(/^401 账号或密码错误$/);
    expect(await scalar('select count(*) from login_session')).toBe(0);
  });

  test('边界值：手机号 10 位、12 位、错误号段和字母被浏览器格式校验拦截', async ({ page }) => {
    const invalidPhones = [
      '1380000000',
      '138000000000',
      '12800000000',
      '03800000000',
      '1380000000a',
    ];
    await page.goto('/');
    await page.getByLabel('用户名').fill('admin');
    const phone = page.getByLabel('手机号');
    for (const value of invalidPhones) {
      await phone.fill(value);
      await page.getByRole('button', { name: '登录', exact: true }).click();
      await expect
        .poll(() => phone.evaluate((input: HTMLInputElement) => input.validity.patternMismatch))
        .toBe(true);
      await expect(page.getByRole('heading', { name: '登录' })).toBeVisible();
    }
    expect(await scalar('select count(*) from login_session')).toBe(0);
  });

  test('边界值：空用户名和纯空格用户名触发必填校验', async ({ page }) => {
    await page.goto('/');
    const username = page.getByLabel('用户名');
    await page.getByLabel('手机号').fill('13800000000');
    for (const value of ['', '   ']) {
      await username.fill(value);
      await page.getByRole('button', { name: '登录', exact: true }).click();
      await expect
        .poll(() => username.evaluate((input: HTMLInputElement) => input.validity.valueMissing))
        .toBe(true);
    }
    expect(await scalar('select count(*) from login_session')).toBe(0);
  });

  test('正常情况：退出登录撤销数据库会话并清除浏览器令牌', async ({ page }) => {
    await login(page);
    const token = await sessionToken(page);

    await page.getByRole('button', { name: '退出' }).click();
    await expect(page.getByRole('heading', { name: '登录' })).toBeVisible();
    expect(await page.evaluate(() => sessionStorage.getItem('rbac-token'))).toBe('');

    const revokedAt = await scalar<Date | null>('select revoked_at from login_session');
    expect(revokedAt).not.toBeNull();
    const response = await page.request.get('/auth/me', { headers: bearer(token) });
    expect(response.status()).toBe(401);
  });

  test('异常情况：失效令牌访问受保护路由时清除会话并回到登录页', async ({ page }) => {
    await page.addInitScript(() => sessionStorage.setItem('rbac-token', 'invalid-token'));
    await page.goto('/roles');
    await expect(page).toHaveURL(/\/profile$/);
    await expect(page.getByRole('heading', { name: '登录' })).toBeVisible();
    expect(await page.evaluate(() => sessionStorage.getItem('rbac-token'))).toBe('');
  });

  test('异常情况：未登录直接访问受保护路径被重定向到个人资料', async ({ page }) => {
    await page.goto('/users');
    await expect(page).toHaveURL(/\/profile$/);
    await expect(page.getByRole('heading', { name: '登录' })).toBeVisible();
  });

  test('权限等价类：只有 ui.users 的账号仅可使用用户菜单', async ({ page }) => {
    await login(page, 'limited', '13800000000');

    await expect(page.getByRole('button', { name: '用户', exact: true })).toBeEnabled();
    for (const menu of ['角色', '部门', '业务系统', '权限目录', '约束']) {
      await expect(page.getByRole('button', { name: menu, exact: true })).toBeDisabled();
    }

    await page.getByRole('button', { name: '用户', exact: true }).click();
    await expect(page.getByRole('heading', { name: '本部门用户' })).toBeVisible();
    await expect(page.getByRole('button', { name: '分配角色' }).first()).toBeDisabled();

    await page.goto('/roles');
    await expect(page).toHaveURL(/\/profile$/);
    await expect(page.getByRole('heading', { name: '个人资料' })).toBeVisible();
  });
});
