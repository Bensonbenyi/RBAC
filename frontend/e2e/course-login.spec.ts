import { test, expect } from './fixtures';
import { rows, scalar } from './support/db';
import { apiLogin, bearer } from './support/actions';

const COURSE_URL = process.env.E2E_COURSE_URL ?? 'http://127.0.0.1:15174';
const COURSE_API = process.env.E2E_COURSE_API_URL ?? 'http://127.0.0.1:18081';
const API_URL = process.env.E2E_API_URL ?? 'http://127.0.0.1:18080';

test.describe('新建测试角色的真实课程网页登录回归', () => {
  test('BB-COURSE-09-01 BB-COURSE-09-02 正常情况与异常：任意名称测试角色授予课程 login 后可登录，撤权后拒绝', async ({
    page,
  }) => {
    await rows(
      `insert into app_user(username, name, phone, department_id)
       select 'course-roster-teacher', '课程名册教师', '13800000000', id
       from department where name = '教学部'`,
    );
    const backfill = await fetch(`${API_URL}/test-support/backfill`, { method: 'POST' });
    expect(backfill.ok).toBe(true);
    const userId = await scalar<number>('select id from app_user where username = ?', [
      'course-roster-teacher',
    ]);
    await rows(
      `insert into course_e2e.teacher
         (user_id, employee_no, name, title, department, creator, created_at, modifier, modi_at)
       values (?, ?, ?, ?, ?, 'e2e', now(6), 'e2e', now(6))
       on duplicate key update user_id = values(user_id), name = values(name)`,
      [String(userId), 'course-roster-teacher', '课程名册教师', '讲师', '教学部'],
    );
    // 课程名册身份来自课程库 teacher 表；平台登录许可来自 RBAC 的 role_permission(login)。
    expect(
      await scalar<string>('select user_id from course_e2e.teacher where employee_no = ?', [
        'course-roster-teacher',
      ]),
    ).toBe(String(userId));

    const admin = await apiLogin(page, { username: 'admin', systems: ['rbac'] });
    const headers = bearer(admin);
    const created = await page.request.post('/api/roles', {
      headers,
      data: { name: '验收测试角色' },
    });
    expect(created.status(), await created.text()).toBe(201);
    const roleId = (await created.json()).id as string;
    expect(
      await scalar(
        'select count(*) from department_role dr join `role` r on r.id = dr.role_id where r.name = ?',
        ['验收测试角色'],
      ),
    ).toBe(1);
    const loginPermissionId = await scalar<number>(
      `select p.id from permission p join business_system s on s.id = p.system_id
       where s.system_key = 'course-project-management' and p.code = 'login'`,
    );

    const deniedBeforeGrant = await page.request.post(`${COURSE_API}/login`, {
      data: {
        role: 'teacher',
        account: 'course-roster-teacher',
        password: '13800000000',
      },
    });
    expect(deniedBeforeGrant.status()).toBe(403);

    const grant = await page.request.post(`/api/roles/${roleId}/permissions`, {
      headers,
      data: { permissionId: loginPermissionId },
    });
    expect(grant.status(), await grant.text()).toBe(201);
    const assign = await page.request.post(`/api/users/${userId}/roles`, {
      headers,
      data: { roleId },
    });
    expect(assign.status(), await assign.text()).toBe(201);
    expect(
      await scalar(
        `select count(*) from user_role ur
         join \`role\` r on r.id = ur.role_id
         join role_permission rp on rp.role_id = r.id
         join permission p on p.id = rp.permission_id
         join business_system s on s.id = p.system_id
         where ur.user_id = ? and r.name = '验收测试角色'
           and s.system_key = 'course-project-management' and p.code = 'login'`,
        [userId],
      ),
    ).toBe(1);

    await page.goto(COURSE_URL);
    await page.getByRole('tab', { name: '教师登录' }).click();
    await page.getByPlaceholder('请输入工号').fill('course-roster-teacher');
    await page.getByPlaceholder('请输入密码').fill('13800000000');
    await page.getByRole('button', { name: '登录', exact: true }).click();
    await expect(page).toHaveURL(/\/teacher\/courses$/);
    await expect(page.getByRole('heading', { name: '我的课程' })).toBeVisible();
    expect(
      await scalar<string>('select user_id from course_e2e.teacher where employee_no = ?', [
        'course-roster-teacher',
      ]),
    ).toBe(String(userId));

    const revoked = await page.request.delete(`/api/users/${userId}/roles/${roleId}`, { headers });
    expect(revoked.status(), await revoked.text()).toBe(204);
    expect(
      await scalar('select count(*) from user_role where user_id = ? and role_id = ?', [
        userId,
        roleId,
      ]),
    ).toBe(0);

    await page.evaluate(() => localStorage.clear());
    await page.goto(COURSE_URL);
    await page.getByRole('tab', { name: '教师登录' }).click();
    await page.getByPlaceholder('请输入工号').fill('course-roster-teacher');
    await page.getByPlaceholder('请输入密码').fill('13800000000');
    await page.getByRole('button', { name: '登录', exact: true }).click();
    await expect(page.getByRole('alert')).toContainText('未获得本系统登录许可');
    await expect(page).toHaveURL(new RegExp(`^${COURSE_URL}/?$`));
  });
});
