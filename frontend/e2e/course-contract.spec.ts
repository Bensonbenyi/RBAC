import { expect, type APIRequestContext } from '@playwright/test';
import { test } from './fixtures';
import { apiLogin, bearer } from './support/actions';
import { rows, scalar } from './support/db';

const course = process.env.E2E_COURSE_API_URL ?? 'http://127.0.0.1:18081';
const identity = process.env.E2E_API_URL ?? 'http://127.0.0.1:18080';
const origin = process.env.E2E_COURSE_URL ?? 'http://127.0.0.1:15174';

async function courseRequest(
  request: APIRequestContext,
  path: string,
  status: number,
  options?: Parameters<APIRequestContext['fetch']>[1],
) {
  const response = await request.fetch(course + path, options);
  expect(response.status(), await response.text()).toBe(status);
  return response;
}

test('BB-COURSE-01-01 BB-COURSE-01-02 BB-COURSE-02-01 BB-COURSE-02-02 BB-COURSE-02-03 BB-COURSE-03-01 BB-COURSE-03-02 BB-COURSE-04-01 BB-COURSE-04-02 学期列表 / 新建 / 修改 / 删除', async ({
  page,
}) => {
  const systems = ['course-project-management'];
  const reviewer = bearer(await apiLogin(page, { username: 'reviewer', systems }));
  const viewer = bearer(await apiLogin(page, { username: 'viewer', systems }));
  const day = { name: '黑盒边界学期', startDate: '2027-01-01', endDate: '2027-01-01' };
  const create = { method: 'POST', data: day, headers: reviewer };
  // 空列表与单日学期均合法；反向日期和无新建许可分别返回 400、403。
  expect(
    (await (await courseRequest(page.request, '/terms', 200, { headers: viewer })).json()).items,
  ).toBeDefined();
  await courseRequest(page.request, '/terms', 401);
  await courseRequest(page.request, '/terms', 403, { ...create, headers: viewer });
  await courseRequest(page.request, '/terms', 400, {
    ...create,
    data: { ...day, endDate: '2026-12-31' },
  });
  const created = await courseRequest(page.request, '/terms', 201, create);
  const term = await created.json();
  const url = '/terms/' + term.id;
  try {
    expect(term.current).toBe(false);
    const list = await courseRequest(page.request, '/terms', 200, { headers: viewer });
    expect((await list.json()).items).toEqual(
      expect.arrayContaining([expect.objectContaining({ id: term.id })]),
    );
    const rename = { method: 'PATCH', data: { ...day, name: '修改后学期' }, headers: reviewer };
    await courseRequest(page.request, url, 403, { ...rename, headers: viewer });
    await courseRequest(page.request, url, 400, {
      ...rename,
      data: { ...rename.data, endDate: '2026-12-31' },
    });
    await courseRequest(page.request, url, 200, rename);
    expect(await scalar('select name from course_e2e.term where id = ?', [term.id])).toBe(
      rename.data.name,
    );
    await courseRequest(page.request, url, 403, { method: 'DELETE', headers: viewer });
  } finally {
    await courseRequest(page.request, url, 204, { method: 'DELETE', headers: reviewer });
  }
  expect(await scalar('select count(*) from course_e2e.term where id = ?', [term.id])).toBe(0);
});

test('BB-COURSE-05-01 BB-COURSE-05-02 BB-COURSE-05-03 BB-COURSE-06-01 BB-COURSE-06-02 BB-COURSE-07-01 BB-COURSE-07-02 管理课程列表 / 课程详情 / 审核课程', async ({
  page,
}) => {
  // 课程数据库在本套测试中独立创建，审核只修改本用例插入的待审核课程。
  await rows(`insert into course_e2e.term
    (name, starts_on, ends_on, is_current, creator, created_at, modifier, modi_at)
    values ('课程黑盒学期', '2027-01-01', '2027-06-30', 0, 'e2e', now(6), 'e2e', now(6))`);
  const termId = await scalar<number>("select id from course_e2e.term where name = '课程黑盒学期'");
  await rows(
    `insert into course_e2e.course
    (term_id, code, name, description, work_mode, status, review_requested_at, creator, created_at, modifier, modi_at)
    values (?, 'BB-REVIEW', '待审核测试课程', '黑盒测试夹具', 'individual', 2, now(6), 'e2e', now(6), 'e2e', now(6))`,
    [termId],
  );
  const courseId = await scalar<number>(
    "select id from course_e2e.course where code = 'BB-REVIEW'",
  );
  const systems = ['course-project-management'];
  const reviewer = bearer(await apiLogin(page, { username: 'reviewer', systems }));
  const viewer = bearer(await apiLogin(page, { username: 'viewer', systems }));
  const list = '/admin/courses';
  const url = '/courses/' + courseId;
  try {
    const response = await courseRequest(
      page.request,
      list + '?page=1&pageSize=1&termId=' + termId,
      200,
      { headers: reviewer },
    );
    expect((await response.json()).items).toEqual([expect.objectContaining({ code: 'BB-REVIEW' })]);
    await courseRequest(page.request, list + '?page=0', 400, { headers: reviewer });
    await courseRequest(page.request, list + '?pageSize=101', 400, { headers: reviewer });
    await courseRequest(page.request, list, 401);
    const detail = await courseRequest(page.request, url, 200, { headers: reviewer });
    expect((await detail.json()).courseStatus).toBe(2);
    await courseRequest(page.request, '/courses/9999999', 404, { headers: reviewer });
    const review = { method: 'POST', data: { decision: 'approved' }, headers: reviewer };
    await courseRequest(page.request, url + '/review', 403, { ...review, headers: viewer });
    await courseRequest(page.request, url + '/review', 400, {
      ...review,
      data: { decision: 'invalid' },
    });
    const approved = await courseRequest(page.request, url + '/review', 200, review);
    expect((await approved.json()).courseStatus).toBe(3);
    expect(await scalar('select status from course_e2e.course where id = ?', [courseId])).toBe(3);
    await courseRequest(page.request, url + '/review', 409, review);
  } finally {
    await rows('delete from course_e2e.course where id = ?', [courseId]);
    await rows('delete from course_e2e.term where id = ?', [termId]);
  }
});

test('BB-COURSE-10-01 BB-COURSE-10-02 BB-COURSE-10-03 跨域身份目录与教师建档', async ({ page }) => {
  const systems = ['course-project-management'];
  const admin = bearer(await apiLogin(page, { username: 'admin', systems }));
  const viewer = bearer(await apiLogin(page, { username: 'viewer', systems }));
  const id = String(await scalar<number>("select id from app_user where username = 'other'"));
  const departmentId = await scalar<number>(
    "select department_id from app_user where username = 'other'",
  );
  for (const path of [
    '/auth/permissions/MTE',
    '/auth/departments',
    `/auth/departments/${departmentId}/users`,
  ]) {
    const preflight = await page.request.fetch(identity + path, {
      method: 'OPTIONS',
      headers: {
        Origin: origin,
        'Access-Control-Request-Method': 'GET',
        'Access-Control-Request-Headers': 'authorization',
      },
    });
    expect(preflight.status()).toBe(200);
    expect(preflight.headers()['access-control-allow-origin']).toBe(origin);
    const anonymous = await page.request.get(identity + path, { headers: { Origin: origin } });
    expect(anonymous.status()).toBe(401);
    const supplied = await page.request.get(identity + path, {
      headers: { ...admin, Origin: origin },
    });
    expect(supplied.status()).toBe(200);
  }
  const deniedDirectory = await page.request.get(identity + '/auth/departments', {
    headers: viewer,
  });
  expect(deniedDirectory.status()).toBe(403);
  const input = { userId: id, title: '讲师', dept: '教务部' };
  const create = { method: 'POST', data: input, headers: admin };
  await courseRequest(page.request, '/teachers', 403, { ...create, headers: viewer });
  await courseRequest(page.request, '/teachers', 400, { ...create, data: { ...input, title: '' } });
  await courseRequest(page.request, '/teachers', 201, create);
  try {
    expect(await scalar('select employee_no from course_e2e.teacher where user_id = ?', [id])).toBe(
      'other',
    );
    const response = await courseRequest(page.request, '/teachers?keyword=other&pageSize=1', 200, {
      headers: admin,
    });
    expect((await response.json()).total).toBe(1);
    await courseRequest(page.request, '/teachers?pageSize=101', 400, { headers: admin });
    await courseRequest(page.request, '/teachers', 403, { headers: viewer });
  } finally {
    await rows('delete from course_e2e.teacher where user_id = ?', [id]);
  }
});

test('BB-COURSE-08-01 BB-COURSE-08-02 BB-COURSE-09-03 BB-COURSE-09-04 BB-COURSE-11-01 BB-COURSE-11-02 当前身份 / 师生登录 / 我的课程与归属', async ({
  page,
}) => {
  const reviewerId = String(
    await scalar<number>("select id from app_user where username = 'reviewer'"),
  );
  await rows(`insert into app_user(username, name, phone, department_id)
    select 'bb-student', '测试学生', '13800000000', department_id
    from app_user where username = 'viewer'`);
  await rows("insert into \`role\` (name) values ('student')");
  await rows(`insert into department_role (department_id, role_id)
    select u.department_id, r.id from app_user u cross join \`role\` r
    where u.username = 'bb-student' and r.name = 'student'`);
  await rows(`insert into user_role (user_id, role_id)
    select u.id, r.id from app_user u cross join \`role\` r
    where u.username = 'bb-student' and r.name = 'student'`);
  await rows(`insert into role_permission (role_id, permission_id)
    select r.id, p.id from \`role\` r cross join permission p
    join business_system s on s.id = p.system_id
    where r.name = 'student' and s.system_key = 'course-project-management' and p.code = 'login'`);
  const backfill = await fetch(identity + '/test-support/backfill', { method: 'POST' });
  expect(backfill.ok).toBe(true);
  const studentId = String(
    await scalar<number>("select id from app_user where username = 'bb-student'"),
  );
  await rows(
    `insert into course_e2e.teacher
    (user_id, employee_no, name, title, department, creator, created_at, modifier, modi_at)
    values (?, 'reviewer', '测试教师', '讲师', '教学部', 'e2e', now(6), 'e2e', now(6))`,
    [reviewerId],
  );
  await rows(
    `insert into course_e2e.student
    (user_id, student_no, name, status, creator, created_at, modifier, modi_at)
    values (?, 'bb-student', '测试学生', 'active', 'e2e', now(6), 'e2e', now(6))`,
    [studentId],
  );
  await rows(`insert into course_e2e.term
    (name, starts_on, ends_on, is_current, creator, created_at, modifier, modi_at)
    values ('我的课程测试学期', '2027-01-01', '2027-06-30', 0, 'e2e', now(6), 'e2e', now(6))`);
  const termId = await scalar<number>(
    "select id from course_e2e.term where name = '我的课程测试学期'",
  );
  await rows(
    `insert into course_e2e.course
    (term_id, code, name, description, work_mode, status, creator, created_at, modifier, modi_at)
    values (?, 'BB-OWN', '已选课程', '黑盒测试夹具', 'individual', 3, 'e2e', now(6), 'e2e', now(6)),
           (?, 'BB-OTHER', '未选课程', '黑盒测试夹具', 'individual', 3, 'e2e', now(6), 'e2e', now(6))`,
    [termId, termId],
  );
  const ownId = await scalar<number>("select id from course_e2e.course where code = 'BB-OWN'");
  const otherId = await scalar<number>("select id from course_e2e.course where code = 'BB-OTHER'");
  try {
    await rows(
      `insert into course_e2e.teaching_class
      (course_id, no, name, creator, created_at, modifier, modi_at)
      values (?, 1, '课程测试班', 'e2e', now(6), 'e2e', now(6))`,
      [ownId],
    );
    await rows(
      `insert into course_e2e.course_leader_assignment
      (course_id, teacher_id, creator, created_at, modifier, modi_at)
      select ?, id, 'e2e', now(6), 'e2e', now(6) from course_e2e.teacher where employee_no = 'reviewer'`,
      [ownId],
    );
    await rows(
      `insert into course_e2e.enrollment
      (class_id, student_id, course_id, source, creator, created_at, modifier, modi_at)
      select c.id, s.id, c.course_id, 'manual', 'e2e', now(6), 'e2e', now(6)
      from course_e2e.teaching_class c cross join course_e2e.student s
      where c.course_id = ? and s.student_no = 'bb-student'`,
      [ownId],
    );

    await courseRequest(page.request, '/me', 401);
    for (const [role, account, userId, path] of [
      ['teacher', 'reviewer', reviewerId, '/teacher/courses'],
      ['student', 'bb-student', studentId, '/me/courses'],
    ]) {
      const login = { method: 'POST', data: { role, account, password: '13800000000' } };
      const response = await courseRequest(page.request, '/login', 200, login);
      const headers = bearer((await response.json()).accessToken);
      const profile = await courseRequest(page.request, '/me', 200, { headers });
      expect(await profile.json()).toMatchObject({ userId, number: account, roles: [role] });
      await courseRequest(page.request, '/login', 404, {
        ...login,
        data: { ...login.data, role: role === 'teacher' ? 'student' : 'teacher' },
      });
      const list = await courseRequest(page.request, path + '?termId=' + termId, 200, { headers });
      expect((await list.json()).items.map((item: { code: string }) => item.code)).toEqual([
        'BB-OWN',
      ]);
      await courseRequest(page.request, `/courses/${ownId}/milestones`, 200, { headers });
      if (role === 'student') {
        await courseRequest(page.request, `/courses/${otherId}/milestones`, 403, { headers });
        await courseRequest(page.request, `/me/courses/${ownId}/grades`, 200, { headers });
      }
    }
    await page.goto(origin);
    await page.getByRole('tab', { name: '学生登录' }).click();
    await page.getByPlaceholder('请输入学号').fill('bb-student');
    await page.getByPlaceholder('请输入密码').fill('13800000000');
    await page.getByRole('button', { name: '登录', exact: true }).click();
    await expect(page).toHaveURL(/\/student\/courses$/);
    await expect(page.getByRole('heading', { name: '我的课程' })).toBeVisible();
  } finally {
    await rows('delete from course_e2e.enrollment where course_id = ?', [ownId]);
    await rows('delete from course_e2e.course_leader_assignment where course_id = ?', [ownId]);
    await rows('delete from course_e2e.teaching_class where course_id = ?', [ownId]);
    await rows('delete from course_e2e.course where term_id = ?', [termId]);
    await rows('delete from course_e2e.term where id = ?', [termId]);
    await rows("delete from course_e2e.student where student_no = 'bb-student'");
    await rows("delete from course_e2e.teacher where employee_no = 'reviewer'");
  }
});
