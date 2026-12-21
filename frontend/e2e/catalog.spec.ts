import { test, expect } from './fixtures';
import { rows, scalar } from './support/db';
import { expectTableRows, login, openMenu } from './support/actions';

function treeNodeCount(codes: string[], prefix = ''): number {
  const nodes = new Set<string>();
  for (const code of codes) {
    let path = '';
    for (const segment of code.split('.').filter(Boolean)) {
      path = path ? `${path}.${segment}` : segment;
      if (path.startsWith(prefix)) nodes.add(path);
    }
  }
  return nodes.size;
}

test.describe('部门、业务系统与权限目录', () => {
  test('BB-DEPT-01-01 正常情况：部门树按数据库层级展示，可逐级展开和折叠', async ({ page }) => {
    await login(page);
    await openMenu(page, '部门', '/departments', '部门目录');

    await expect(page.getByText('教学部（1）')).toBeVisible();
    await expect(page.getByText('教务部（2）')).toBeVisible();
    await expect(page.getByText('直属部（3）')).toBeVisible();
    await expect(page.getByText('机房（5）')).toBeHidden();

    await page.getByText('教务部（2）').click();
    await expect(page.getByText('实训中心（4）')).toBeVisible();
    await page.getByText('实训中心（4）').click();
    await expect(page.getByText('机房（5）')).toBeVisible();

    await page.getByText('教学部（1）').click();
    await expect(page.getByText('教务部（2）')).toBeHidden();
    await page.getByText('教学部（1）').click();
    await expect(page.getByText('教务部（2）')).toBeVisible();

    const departments = await rows<{ name: string; parent_id: number | null }>(
      'select name, parent_id from department order by id',
    );
    expect(departments).toEqual([
      { name: '教学部', parent_id: null },
      { name: '教务部', parent_id: 1 },
      { name: '直属部', parent_id: null },
      { name: '实训中心', parent_id: 2 },
      { name: '机房', parent_id: 4 },
    ]);
    await expect(page.locator('form')).toHaveCount(0);
  });

  test('BB-SYS-01-01 正常情况：业务系统列表与数据库一致，3 条记录没有下一页', async ({ page }) => {
    await login(page);
    await openMenu(page, '业务系统', '/systems', '业务系统');

    await expectTableRows(page, 3);
    for (const key of ['rbac', 'course-project-management', 'empty-system']) {
      await expect(page.getByRole('cell', { name: key, exact: true })).toBeVisible();
    }
    await expect(page.getByText('第 1 页 共 3 条')).toBeVisible();
    await expect(page.getByRole('button', { name: '上一页' })).toBeDisabled();
    await expect(page.getByRole('button', { name: '下一页' })).toBeDisabled();
    expect(await scalar('select count(*) from business_system')).toBe(3);
  });

  test('BB-PERM-01-05 正常情况与边界：权限目录按编码层级建树，折叠只隐藏子节点', async ({
    page,
  }) => {
    await login(page);
    await openMenu(page, '权限目录', '/permissions', '权限目录');

    const codes = (
      await rows<{ code: string }>(
        `select p.code from permission p join business_system s on s.id = p.system_id
         where s.system_key = 'rbac'`,
      )
    ).map((item) => item.code);
    const totalNodes = treeNodeCount(codes);
    const uiDescendants = treeNodeCount(codes, 'ui.');

    await expect(page.getByText('共 23 个权限')).toBeVisible();
    await expectTableRows(page, totalNodes);
    await expect(page.getByRole('cell', { name: 'ui.users', exact: true })).toBeVisible();
    await expect(page.getByRole('cell', { name: 'user.view', exact: true })).toBeVisible();

    await page.getByRole('button', { name: '折叠 ui' }).click();
    await expectTableRows(page, totalNodes - uiDescendants);
    await expect(page.getByRole('cell', { name: 'ui.users', exact: true })).toHaveCount(0);
    await expect(page.getByRole('button', { name: '展开 ui' })).toHaveAttribute(
      'aria-expanded',
      'false',
    );

    await page.getByRole('button', { name: '展开 ui' }).click();
    await expectTableRows(page, totalNodes);
    await expect(page.getByRole('cell', { name: 'ui.users', exact: true })).toBeVisible();
  });

  test('BB-PERM-01-01 正常情况：切换到课程管理系统展示 34 个扁平权限', async ({ page }) => {
    await login(page);
    await openMenu(page, '权限目录', '/permissions', '权限目录');

    await page.getByLabel('所属系统').selectOption({ label: '课程管理系统' });
    await expect(page.getByText('共 34 个权限')).toBeVisible();
    await expectTableRows(page, 34);
    await expect(page.getByRole('cell', { name: 'MCO', exact: true })).toBeVisible();
    await expect(page.getByRole('cell', { name: 'MTEC', exact: true })).toBeVisible();
    expect(
      await scalar(
        `select count(*) from permission p join business_system s on s.id = p.system_id
         where s.system_key = 'course-project-management'`,
      ),
    ).toBe(34);
  });

  test('BB-PERM-01-04 边界值：没有权限的业务系统显示 0 条和空表体', async ({ page }) => {
    await login(page);
    await openMenu(page, '权限目录', '/permissions', '权限目录');

    await page.getByLabel('所属系统').selectOption({ label: '空目录系统' });
    await expect(page.getByText('共 0 个权限')).toBeVisible();
    await expectTableRows(page, 0);
    expect(
      await scalar(
        `select count(*) from permission p join business_system s on s.id = p.system_id
         where s.system_key = 'empty-system'`,
      ),
    ).toBe(0);
  });
});
