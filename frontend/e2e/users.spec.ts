import { test, expect } from './fixtures';
import { rows, scalar } from './support/db';
import { bearer, expectTableRows, login, openMenu, sessionToken } from './support/actions';

test.describe('用户列表与角色分配', () => {
  test('BB-USER-01-01 正常情况与边界：27 名用户按 20/7 分页，上一页和下一页在边界禁用', async ({
    page,
  }) => {
    await login(page);
    await openMenu(page, '用户', '/users', '本部门用户');

    await expect(page.getByText('第 1 页 共 27 人')).toBeVisible();
    await expectTableRows(page, 20);
    await expect(page.getByRole('button', { name: '上一页' })).toBeDisabled();
    await expect(page.getByRole('button', { name: '下一页' })).toBeEnabled();

    const firstPage = await rows<{ username: string }>(
      'select username from app_user where department_id = 1 order by id limit 20',
    );
    expect(await page.locator('tbody tr td:first-child').allTextContents()).toEqual(
      firstPage.map((item) => item.username),
    );
    await expect(page.getByText('other', { exact: true })).toHaveCount(0);

    await page.getByRole('button', { name: '下一页' }).click();
    await expect(page.getByText('第 2 页 共 27 人')).toBeVisible();
    await expectTableRows(page, 7);
    await expect(page.getByRole('button', { name: '上一页' })).toBeEnabled();
    await expect(page.getByRole('button', { name: '下一页' })).toBeDisabled();

    const secondPage = await rows<{ username: string }>(
      'select username from app_user where department_id = 1 order by id limit 20 offset 20',
    );
    expect(await page.locator('tbody tr td:first-child').allTextContents()).toEqual(
      secondPage.map((item) => item.username),
    );

    await page.getByRole('button', { name: '上一页' }).click();
    await expect(page.getByText('第 1 页 共 27 人')).toBeVisible();
  });

  test('BB-USER-07-01 BB-USER-08-01 正常情况：分配角色后数据库出现关联，撤销后关联删除', async ({
    page,
  }) => {
    await login(page);
    await openMenu(page, '用户', '/users', '本部门用户');

    const row = page.getByRole('row', { name: /bulk-user-01/ });
    await row.getByRole('button', { name: '分配角色' }).click();
    await expect(page.getByRole('heading', { name: '批量用户01 的角色' })).toBeVisible();

    const roleSelect = page.getByLabel('角色');
    await expect(roleSelect.getByRole('option', { name: '批量角色01' })).toHaveCount(1);
    const options = await roleSelect.locator('option').allTextContents();
    expect(options).toContain('批量角色01');
    expect(options).not.toContain('外部门角色');

    await roleSelect.selectOption({ label: '批量角色01' });
    await page.getByRole('button', { name: '分配', exact: true }).click();

    const chip = page.locator('.chip-list li').filter({ hasText: '批量角色01' });
    await expect(chip).toBeVisible();
    expect(
      await scalar(
        `select count(*) from user_role ur
         join app_user u on u.id = ur.user_id
         join \`role\` r on r.id = ur.role_id
         where u.username = 'bulk-user-01' and r.name = '批量角色01'`,
      ),
    ).toBe(1);

    await chip.getByRole('button', { name: '撤销' }).click();
    await expect(chip).toHaveCount(0);
    expect(
      await scalar(
        `select count(*) from user_role ur
         join app_user u on u.id = ur.user_id
         join \`role\` r on r.id = ur.role_id
         where u.username = 'bulk-user-01' and r.name = '批量角色01'`,
      ),
    ).toBe(0);
  });

  test('BB-USER-07-02 异常情况：重复分配同一角色返回 409，数据库只保留一行关联', async ({
    page,
  }) => {
    await login(page);
    await openMenu(page, '用户', '/users', '本部门用户');

    await page
      .getByRole('row', { name: /bulk-user-01/ })
      .getByRole('button', { name: '分配角色' })
      .click();
    const roleSelect = page.getByLabel('角色');
    await expect(roleSelect.getByRole('option', { name: '批量角色01' })).toHaveCount(1);
    await roleSelect.selectOption({ label: '批量角色01' });
    await page.getByRole('button', { name: '分配', exact: true }).click();
    await expect(page.locator('.chip-list li').filter({ hasText: '批量角色01' })).toHaveCount(1);

    await roleSelect.selectOption({ label: '批量角色01' });
    await page.getByRole('button', { name: '分配', exact: true }).click();
    await expect(page.getByRole('alert')).toHaveText(/^409 存在关联或重复数据$/);

    expect(
      await scalar(
        `select count(*) from user_role ur
         join app_user u on u.id = ur.user_id
         join \`role\` r on r.id = ur.role_id
         where u.username = 'bulk-user-01' and r.name = '批量角色01'`,
      ),
    ).toBe(1);
    await expect(page.locator('.chip-list li').filter({ hasText: '批量角色01' })).toHaveCount(1);
  });

  test('BB-USER-07-04 异常情况：不能把其他部门的角色分配给本部门用户', async ({ page }) => {
    await login(page);
    const token = await sessionToken(page);
    const userId = await scalar<number>('select id from app_user where username = ?', [
      'bulk-user-01',
    ]);
    const otherRoleId = await scalar<number>('select id from `role` where name = ?', [
      '外部门角色',
    ]);

    const response = await page.request.post(`/api/users/${userId}/roles`, {
      headers: bearer(token),
      data: { roleId: otherRoleId },
    });
    expect(response.status()).toBe(403);
    expect(
      await scalar('select count(*) from user_role where user_id = ? and role_id = ?', [
        userId,
        otherRoleId,
      ]),
    ).toBe(0);
  });

  test('BB-USER-07-05 异常情况：不能给其他部门的用户分配本部门角色', async ({ page }) => {
    await login(page);
    const token = await sessionToken(page);
    const otherUserId = await scalar<number>('select id from app_user where username = ?', [
      'other',
    ]);
    const roleId = await scalar<number>('select id from `role` where name = ?', ['批量角色01']);

    const response = await page.request.post(`/api/users/${otherUserId}/roles`, {
      headers: bearer(token),
      data: { roleId },
    });
    expect(response.status()).toBe(403);
    expect(
      await scalar('select count(*) from user_role where user_id = ? and role_id = ?', [
        otherUserId,
        roleId,
      ]),
    ).toBe(0);
  });
});
