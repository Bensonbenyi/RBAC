import { test, expect } from './fixtures';
import { scalar } from './support/db';
import { login, openMenu } from './support/actions';

test.describe('RBAC2 约束页与违规提示', () => {
  test('BB-CON-03-04 BB-CON-04-03 BB-CON-05-03 BB-GRANT-003-05 正常情况：展示演示约束，可启停、创建和删除', async ({
    page,
  }) => {
    await login(page);
    await openMenu(page, '约束', '/constraints', '关系约束');
    await expect(page.locator('tbody tr')).toHaveCount(3);
    await expect(page.getByText('demo-user-role-cardinality')).toBeVisible();
    await expect(page.getByText('demo-role-mutex')).toBeVisible();
    await expect(page.getByText('demo-permission-coexistence')).toBeVisible();

    const mutex = page.getByRole('row', { name: /demo-role-mutex/ });
    await mutex.getByRole('button', { name: '停用' }).click();
    await expect
      .poll(() =>
        scalar<number>('select enabled from rbac_constraint where constraint_key = ?', [
          'demo-role-mutex',
        ]),
      )
      .toBe(0);
    await mutex.getByRole('button', { name: '启用' }).click();
    await expect
      .poll(() =>
        scalar<number>('select enabled from rbac_constraint where constraint_key = ?', [
          'demo-role-mutex',
        ]),
      )
      .toBe(1);

    await page.getByLabel('标识').fill('e2e-zero-role');
    await page.getByLabel('名称').fill('E2E 无角色');
    await page.getByLabel('上限').fill('0');
    await page.getByRole('button', { name: '保存', exact: true }).click();
    await expect(page.getByText('E2E 无角色')).toBeVisible();
    expect(
      await scalar('select count(*) from rbac_constraint where constraint_key = ?', [
        'e2e-zero-role',
      ]),
    ).toBe(1);

    await openMenu(page, '用户', '/users', '本部门用户');
    const userRow = page.getByRole('row', { name: /bulk-user-01/ });
    await userRow.getByRole('button', { name: '分配角色' }).click();
    await page.getByLabel('角色').selectOption({ label: '批量角色01' });
    await page.getByRole('button', { name: '分配', exact: true }).click();
    await expect(page.getByRole('alert')).toHaveText(/违反约束：E2E 无角色（e2e-zero-role）/);
    expect(
      await scalar(
        `select count(*) from user_role ur
         join app_user u on u.id = ur.user_id
         join \`role\` r on r.id = ur.role_id
         where u.username = 'bulk-user-01' and r.name = '批量角色01'`,
      ),
    ).toBe(0);

    await openMenu(page, '约束', '/constraints', '关系约束');
    page.once('dialog', (dialog) => dialog.accept());
    await page
      .getByRole('row', { name: /e2e-zero-role/ })
      .getByRole('button', { name: '删除' })
      .click();
    await expect(page.getByText('e2e-zero-role')).toHaveCount(0);
    expect(
      await scalar('select count(*) from rbac_constraint where constraint_key = ?', [
        'e2e-zero-role',
      ]),
    ).toBe(0);
  });

  test('BB-CON-03-02 异常情况：重复标识返回 409 并保留原记录', async ({ page }) => {
    await login(page);
    await openMenu(page, '约束', '/constraints', '关系约束');
    await page.getByLabel('标识').fill('demo-role-mutex');
    await page.getByLabel('名称').fill('重复约束');
    await page.getByLabel('上限').fill('1');
    await page.getByRole('button', { name: '保存', exact: true }).click();
    await expect(page.getByRole('alert')).toHaveText(/^409 约束标识已存在/);
    expect(await scalar('select count(*) from rbac_constraint')).toBe(3);
  });
});
