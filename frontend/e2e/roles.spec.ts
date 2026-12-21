import { test, expect } from './fixtures';
import { scalar } from './support/db';
import {
  bearer,
  expectScalar,
  expectTableRows,
  login,
  openMenu,
  sessionToken,
} from './support/actions';

test.describe('角色列表、授权与继承', () => {
  test('BB-ROLE-01-01 正常情况与边界：33 个角色按 20/13 分页', async ({ page }) => {
    await login(page);
    await openMenu(page, '角色', '/roles', '本部门角色');

    await expect(page.getByText('第 1 页 共 33 个')).toBeVisible();
    await expectTableRows(page, 20);
    await expect(page.getByRole('button', { name: '上一页' })).toBeDisabled();
    await expect(page.getByRole('button', { name: '下一页' })).toBeEnabled();

    await page.getByRole('button', { name: '下一页' }).click();
    await expect(page.getByText('第 2 页 共 33 个')).toBeVisible();
    await expectTableRows(page, 13);
    await expect(page.getByRole('button', { name: '上一页' })).toBeEnabled();
    await expect(page.getByRole('button', { name: '下一页' })).toBeDisabled();
  });

  test('BB-ROLE-03-01 BB-ROLE-04-01 正常情况：新建角色并重命名，数据库同步更新', async ({
    page,
  }) => {
    await login(page);
    await openMenu(page, '角色', '/roles', '本部门角色');

    await page.getByLabel('新建角色').fill('测试角色');
    await page.getByRole('button', { name: '保存', exact: true }).click();

    await expectScalar('select count(*) from `role` where name = ?', ['测试角色'], 1);
    const roleId = await scalar<number>('select id from `role` where name = ?', ['测试角色']);

    await page.getByRole('button', { name: '下一页' }).click();
    const row = page.getByRole('row', { name: /测试角色/ });
    await expect(row).toBeVisible();
    await row.getByRole('button', { name: '重命名' }).click();

    const renameInput = page.getByLabel('重命名角色');
    await expect(renameInput).toHaveValue('测试角色');
    await renameInput.fill('测试角色改名');
    await page.getByRole('button', { name: '保存', exact: true }).click();

    await expect(page.getByRole('row', { name: /测试角色改名/ })).toBeVisible();
    expect(await scalar<string>('select name from `role` where id = ?', [roleId])).toBe(
      '测试角色改名',
    );
    expect(await scalar('select count(*) from `role` where name = ?', ['测试角色'])).toBe(0);
  });

  test('BB-ROLE-03-03 边界值：角色名 1 字符、100 字符可保存，101 字符被输入框截断', async ({
    page,
  }) => {
    await login(page);
    await openMenu(page, '角色', '/roles', '本部门角色');
    const input = page.getByLabel('新建角色');
    const save = page.getByRole('button', { name: '保存', exact: true });

    await input.fill('甲');
    await save.click();
    await expectScalar('select count(*) from `role` where name = ?', ['甲'], 1);

    const oneHundred = '乙'.repeat(100);
    await input.fill(oneHundred);
    await save.click();
    await expectScalar('select count(*) from `role` where name = ?', [oneHundred], 1);

    await input.fill('丙'.repeat(101));
    await expect(input).toHaveValue('丙'.repeat(100));
    await save.click();
    await expectScalar('select count(*) from `role` where name = ?', ['丙'.repeat(100)], 1);
  });

  test('BB-ROLE-03-04 边界值：空白角色名被必填校验拦截，后端拒绝 101 字符', async ({ page }) => {
    await login(page);
    await openMenu(page, '角色', '/roles', '本部门角色');
    const before = await scalar<number>('select count(*) from `role`');

    await page.getByLabel('新建角色').fill('   ');
    await page.getByRole('button', { name: '保存', exact: true }).click();
    await expect
      .poll(() =>
        page
          .getByLabel('新建角色')
          .evaluate((input: HTMLInputElement) => input.validity.valueMissing),
      )
      .toBe(true);
    expect(await scalar('select count(*) from `role`')).toBe(before);

    const token = await sessionToken(page);
    const tooLong = await page.request.post('/api/roles', {
      headers: bearer(token),
      data: { name: '丁'.repeat(101) },
    });
    expect(tooLong.status()).toBe(400);
    const blank = await page.request.post('/api/roles', {
      headers: bearer(token),
      data: { name: '   ' },
    });
    expect(blank.status()).toBe(400);
    const valid = await page.request.post('/api/roles', {
      headers: bearer(token),
      data: { name: '戊'.repeat(100) },
    });
    expect(valid.status()).toBe(201);

    expect(await scalar('select count(*) from `role` where name = ?', ['丁'.repeat(101)])).toBe(0);
    expect(await scalar('select count(*) from `role` where name = ?', ['戊'.repeat(100)])).toBe(1);
  });

  test('BB-ROLE-03-02 异常情况：重复角色名返回 409 且不新增记录', async ({ page }) => {
    await login(page);
    await openMenu(page, '角色', '/roles', '本部门角色');

    await page.getByLabel('新建角色').fill('admin');
    await page.getByRole('button', { name: '保存', exact: true }).click();
    await expect(page.getByRole('alert')).toHaveText(/^409 存在关联或重复数据$/);
    expect(await scalar('select count(*) from `role` where name = ?', ['admin'])).toBe(1);
  });

  test('BB-ROLE-05-01 BB-ROLE-05-02 正常情况与异常情况：删除无关联角色成功，删除有关联角色返回 409', async ({
    page,
  }) => {
    await login(page);
    const token = await sessionToken(page);
    const created = await page.request.post('/api/roles', {
      headers: bearer(token),
      data: { name: '待删除角色' },
    });
    expect(created.status()).toBe(201);

    page.on('dialog', (dialog) => dialog.accept());
    await openMenu(page, '角色', '/roles', '本部门角色');
    await page.getByRole('button', { name: '下一页' }).click();
    await page
      .getByRole('row', { name: /待删除角色/ })
      .getByRole('button', { name: '删除' })
      .click();
    await expect(page.getByRole('row', { name: /待删除角色/ })).toHaveCount(0);
    expect(await scalar('select count(*) from `role` where name = ?', ['待删除角色'])).toBe(0);

    await page.getByRole('button', { name: '上一页' }).click();
    await page.getByRole('row', { name: /admin/ }).getByRole('button', { name: '删除' }).click();
    await expect(page.getByRole('alert')).toHaveText(/^409 存在关联或重复数据$/);
    expect(await scalar('select count(*) from `role` where name = ?', ['admin'])).toBe(1);
  });

  test('BB-ROLE-07-01 BB-ROLE-07-02 BB-ROLE-08-01 正常情况：授予权限后数据库出现关联，重复授予 409，撤销后关联删除', async ({
    page,
  }) => {
    await login(page);
    await openMenu(page, '角色', '/roles', '本部门角色');
    await page
      .getByRole('row', { name: /批量角色01/ })
      .getByRole('button', { name: '配置权限' })
      .click();

    const section = page.locator('section').filter({ hasText: '批量角色01 的权限' });
    await expect(section).toBeVisible();
    const permissionCount = await scalar<number>(
      `select count(*) from permission p join business_system s on s.id = p.system_id
       where s.system_key = 'rbac'`,
    );
    await section.locator('select').nth(0).selectOption({ label: '统一权限管理后台' });
    const permissionSelect = section.locator('select').nth(1);
    await expect(permissionSelect.locator('option')).toHaveCount(permissionCount + 1);
    await permissionSelect.selectOption({ label: '查看用户（user.view）' });
    await section.getByRole('button', { name: '授予', exact: true }).click();

    const assignedRow = section.locator('tbody tr').filter({ hasText: 'user.view' });
    await expect(assignedRow).toBeVisible();
    const linkCount = () =>
      scalar(
        `select count(*) from role_permission rp
         join \`role\` r on r.id = rp.role_id
         join permission p on p.id = rp.permission_id
         where r.name = '批量角色01' and p.code = 'user.view'`,
      );
    expect(await linkCount()).toBe(1);

    await permissionSelect.selectOption({ label: '查看用户（user.view）' });
    await section.getByRole('button', { name: '授予', exact: true }).click();
    await expect(page.getByRole('alert')).toHaveText(/^409 存在关联或重复数据$/);
    expect(await linkCount()).toBe(1);

    await assignedRow.getByRole('button', { name: '撤销' }).click();
    await expect(assignedRow).toHaveCount(0);
    expect(await linkCount()).toBe(0);
  });

  test('BB-ROLE-11-01 BB-ROLE-13-03 正常情况：添加继承后有效权限包含基础角色权限，解除后消失', async ({
    page,
  }) => {
    await login(page);
    await openMenu(page, '角色', '/roles', '本部门角色');
    await page
      .getByRole('row', { name: /继承上级/ })
      .getByRole('button', { name: '配置继承' })
      .click();

    const section = page.locator('section').filter({ hasText: '继承上级 的角色继承' });
    await expect(section).toBeVisible();
    await section.getByLabel('基础角色').selectOption({ label: '继承基础' });
    await section.getByRole('button', { name: '添加继承' }).click();

    await expect(section.locator('.chip-list li').filter({ hasText: '继承基础' })).toBeVisible();
    await expect(section.locator('tbody tr').filter({ hasText: 'user.view' })).toBeVisible();
    expect(
      await scalar(
        `select count(*) from role_inheritance ri
         join \`role\` senior on senior.id = ri.senior_role_id
         join \`role\` junior on junior.id = ri.junior_role_id
         where senior.name = '继承上级' and junior.name = '继承基础'`,
      ),
    ).toBe(1);

    await section
      .locator('.chip-list li')
      .filter({ hasText: '继承基础' })
      .getByRole('button', { name: '解除继承' })
      .click();
    await expect(section.locator('.chip-list li').filter({ hasText: '继承基础' })).toHaveCount(0);
    await expect(section.locator('tbody tr')).toHaveCount(0);
    expect(
      await scalar(
        `select count(*) from role_inheritance ri
         join \`role\` senior on senior.id = ri.senior_role_id
         join \`role\` junior on junior.id = ri.junior_role_id
         where senior.name = '继承上级' and junior.name = '继承基础'`,
      ),
    ).toBe(0);
  });

  test('BB-ROLE-11-02 异常情况：自继承和环继承返回 409，数据库不写入非法边', async ({ page }) => {
    await login(page);
    const token = await sessionToken(page);
    const seniorId = await scalar<number>('select id from `role` where name = ?', ['继承上级']);
    const juniorId = await scalar<number>('select id from `role` where name = ?', ['继承基础']);
    const post = (id: number, junior: number) =>
      page.request.post(`/api/roles/${id}/inherited-roles`, {
        headers: bearer(token),
        data: { juniorId: junior },
      });

    expect((await post(seniorId, juniorId)).status()).toBe(201);
    const cycle = await post(juniorId, seniorId);
    expect(cycle.status()).toBe(409);
    expect((await cycle.json()).code).toBe('ROLE_CYCLE');
    expect((await post(seniorId, seniorId)).status()).toBe(409);

    expect(await scalar('select count(*) from role_inheritance')).toBe(1);
    expect(
      await scalar(
        'select count(*) from role_inheritance where senior_role_id = ? and junior_role_id = ?',
        [seniorId, juniorId],
      ),
    ).toBe(1);
  });

  test('BB-ROLE-12-03 边界值：重复解除继承保持幂等，返回 204', async ({ page }) => {
    await login(page);
    const token = await sessionToken(page);
    const seniorId = await scalar<number>('select id from `role` where name = ?', ['继承上级']);
    const juniorId = await scalar<number>('select id from `role` where name = ?', ['继承基础']);
    const created = await page.request.post(`/api/roles/${seniorId}/inherited-roles`, {
      headers: bearer(token),
      data: { juniorId },
    });
    expect(created.status()).toBe(201);

    const path = `/api/roles/${seniorId}/inherited-roles/${juniorId}`;
    expect((await page.request.delete(path, { headers: bearer(token) })).status()).toBe(204);
    expect((await page.request.delete(path, { headers: bearer(token) })).status()).toBe(204);
    expect(await scalar('select count(*) from role_inheritance')).toBe(0);
  });

  test('BB-ROLE-04-02 BB-ROLE-05-04 异常情况：跨部门角色改名和删除返回 403 且数据库不变', async ({
    page,
  }) => {
    await login(page);
    const token = await sessionToken(page);
    const otherRoleId = await scalar<number>('select id from `role` where name = ?', [
      '外部门角色',
    ]);

    const renamed = await page.request.patch(`/api/roles/${otherRoleId}`, {
      headers: bearer(token),
      data: { name: '越权改名' },
    });
    expect(renamed.status()).toBe(403);
    const deleted = await page.request.delete(`/api/roles/${otherRoleId}`, {
      headers: bearer(token),
    });
    expect(deleted.status()).toBe(403);

    expect(await scalar<string>('select name from `role` where id = ?', [otherRoleId])).toBe(
      '外部门角色',
    );
  });
});
