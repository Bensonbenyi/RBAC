import { test, expect } from './fixtures';
import { scalar } from './support/db';
import { login, openMenu } from './support/actions';

test.describe('树状页面串联授权操作', () => {
  test('BB-USER-07-06 正常情况：部门节点切换、成员分配撤销、角色权限授予撤销均落库', async ({
    page,
  }) => {
    await login(page);
    await openMenu(page, '部门', '/departments', '部门目录');

    await expect(page.getByRole('heading', { name: '教学部 的成员与可分配角色' })).toBeVisible();
    await expect(page.getByText('成员（27）')).toBeVisible();
    await expect(page.getByText('可分配角色（33）')).toBeVisible();

    await page.getByRole('button', { name: '查看部门 教务部' }).click();
    await expect(page.getByRole('heading', { name: '教务部 的成员与可分配角色' })).toBeVisible();
    await expect(page.getByRole('status')).toContainText('仅可管理本部门');
    await page.getByRole('button', { name: '查看部门 教学部' }).click();
    await expect(page.getByRole('heading', { name: '教学部 的成员与可分配角色' })).toBeVisible();

    await page.getByRole('button', { name: '查看成员 bulk-user-01' }).click();
    const memberSection = page.locator('.inline-auth-actions');
    await expect(memberSection).toContainText('bulk-user-01 的已分配角色');
    await memberSection.getByLabel('可分配角色').selectOption({ label: '批量角色01' });
    await memberSection.getByRole('button', { name: '分配', exact: true }).click();
    const assignCount = () =>
      scalar(
        `select count(*) from user_role ur
         join app_user u on u.id = ur.user_id
         join \`role\` r on r.id = ur.role_id
         where u.username = 'bulk-user-01' and r.name = '批量角色01'`,
      );
    await expect.poll(assignCount).toBe(1);
    const chip = memberSection.locator('.chip-list').filter({ hasText: '批量角色01' });
    await expect(chip).toBeVisible();

    await page.getByRole('button', { name: '查看成员 bulk-user-02' }).click();
    await expect(page.locator('.inline-auth-actions')).toContainText('bulk-user-02 的已分配角色');
    await memberSection.getByLabel('可分配角色').selectOption({ label: '批量角色01' });
    await memberSection.getByRole('button', { name: '分配', exact: true }).click();
    await expect.poll(assignCount).toBe(1);

    await page.getByRole('button', { name: '查看成员 bulk-user-01' }).click();
    await page.getByRole('button', { name: '撤销 批量角色01' }).click();
    await expect.poll(assignCount).toBe(0);

    await page.getByRole('button', { name: '进入角色 批量角色01' }).click();
    const permissionSection = page.locator('.role-permission-branches');
    await expect(permissionSection).toContainText('批量角色01 的权限分支');
    await permissionSection.getByRole('button', { name: '授予 user.view' }).click();
    const linkCount = (code: string) =>
      scalar(
        `select count(*) from role_permission rp
         join \`role\` r on r.id = rp.role_id
         join permission p on p.id = rp.permission_id
         where r.name = '批量角色01' and p.code = ?`,
        [code],
      );
    await expect.poll(() => linkCount('user.view')).toBe(1);
    await expect(permissionSection.getByRole('button', { name: '撤销 user.view' })).toBeVisible();
    await permissionSection.getByRole('button', { name: '撤销 user.view' }).click();
    await expect.poll(() => linkCount('user.view')).toBe(0);

    await permissionSection.locator('summary').filter({ hasText: '课程管理系统' }).click();
    await permissionSection.getByRole('button', { name: '授予 CV' }).click();
    await expect.poll(() => linkCount('CV')).toBe(1);
    await expect(permissionSection.getByRole('button', { name: '撤销 CV' })).toBeVisible();
    await permissionSection.getByRole('button', { name: '撤销 CV' }).click();
    await expect.poll(() => linkCount('CV')).toBe(0);

    await page.getByRole('button', { name: '进入角色 批量角色02' }).click();
    await expect(permissionSection).toContainText('批量角色02 的权限分支');
  });
});
