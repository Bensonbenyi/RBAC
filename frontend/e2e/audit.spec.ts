import { test, expect } from './fixtures';
import { bearer, login, openMenu, sessionToken } from './support/actions';

test.describe('MongoDB 审计页', () => {
  test('BB-AUD-01-03 BB-AUD-02-04 正常情况：展示登录审计，可按类型筛选并导出 CSV', async ({
    page,
  }) => {
    await login(page);
    await openMenu(page, '审计', '/audit', '审计日志');
    await expect(page.locator('tbody tr').first()).toContainText('LOGIN_SUCCESS');

    await page.getByLabel('操作者').fill('no-such-auditor');
    await page.getByRole('button', { name: '查询' }).click();
    await expect(page.getByText('没有符合条件的审计记录')).toBeVisible();

    const token = await sessionToken(page);
    const exported = await page.request.get('/api/audit-logs/export?eventType=LOGIN_SUCCESS', {
      headers: bearer(token),
    });
    expect(exported.status(), await exported.text()).toBe(200);
    expect(exported.headers()['content-type']).toContain('text/csv');
    expect(await exported.text()).toContain('occurredAt,eventType,outcome');
    expect(await exported.text()).toContain('LOGIN_SUCCESS');
  });
});
