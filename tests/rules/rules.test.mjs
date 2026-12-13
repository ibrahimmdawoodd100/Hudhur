// Security tests for database.rules.json (Realtime Database emulator).
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment, assertSucceeds, assertFails } from '@firebase/rules-unit-testing';

const TS = { '.sv': 'timestamp' };
const C = 'companies/c1';
const env = await initializeTestEnvironment({
  projectId: 'basma-test',
  database: { rules: readFileSync('../../database.rules.json', 'utf8'), host: '127.0.0.1', port: 9000 },
});

let passed = 0, failed = 0;
async function t(name, fn) {
  try { await fn(); passed++; console.log('  ✓', name); }
  catch (e) { failed++; console.log('  ✗', name, '\n     ', e.message); }
}
const db = (uid) => (uid ? env.authenticatedContext(uid) : env.unauthenticatedContext()).database();
const far = Date.now() + 365 * 86400000;

async function seed(info = { nameAr: 'شركة', status: 'active', expiresAt: far }) {
  await env.clearDatabase();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const d = ctx.database();
    await d.ref().set({
      seller: { owner: 'seller' },
      companies: {
        c1: {
          info,
          vault: { adminPin: '1234', backupKey: 'k1' },
          members: {
            seller: { role: 'seller' },
            mgr: { role: 'manager' },
            u1: { role: 'employee', employeeId: 'e1' },
            u2: { role: 'employee', employeeId: 'e2' },
          },
          settings: { checkIn: { from: '08:00', to: '09:00' } },
          warehouses: { w1: { name: 'الفرع', pin: '1234', active: true } },
          employees: {
            e1: { name: 'أحمد', empId: '100', status: 'pending_activation' },
            e2: { name: 'علي', empId: '200', status: 'approved', deviceFingerprint: 'dev2' },
          },
          devices: { dev2: 'e2' },
          today: { e2: { dateKey: '2026-01-01', checkIn: 'x', empId: 'e2' } },
          records: { r2: { empId: 'e2', type: 'in' } },
          missions: { m1: { empId: 'e1', status: 'assigned', date: '2026-01-01' } },
          leaves: { l2: { empId: 'e2', status: 'pending' } },
        },
        c2: { info: { nameAr: 'أخرى' }, members: { x: { role: 'manager' } }, vault: { backupKey: 'k2' } },
      },
    });
  });
}

console.log('Directory & seller');
await seed();
await t('user creates own directory record once', async () => {
  await assertSucceeds(db('n1').ref('directory/employees/n1').set({ companyId: 'c1' }));
  await assertFails(db('n1').ref('directory/employees/n1').set({ companyId: 'c2' }));
});
await t('nobody reads another user directory record', () => assertFails(db('n2').ref('directory/employees/n1').get()));
await t('seller reads directory', () => assertSucceeds(db('seller').ref('directory/employees/n1').get()));
await t('non-owner cannot read seller data', () => assertFails(db('mgr').ref('seller').get()));
await t('owner cannot be replaced', () => assertFails(db('evil').ref('seller/owner').set('evil')));
await t('unauthenticated reads nothing', () => assertFails(db(null).ref(C + '/info').get()));

console.log('Company isolation');
await t('manager of c2 cannot read c1', () => assertFails(db('x').ref(C).get()));
await t('manager of c2 cannot read c1 vault (backup key)', () => assertFails(db('x').ref(C + '/vault').get()));
await t('stranger cannot join c1 as member', () =>
  assertFails(db('evil').ref(C + '/members/evil').set({ role: 'manager' })));
await t('stranger cannot claim an existing company as seller', () =>
  assertFails(db('evil').ref(C + '/members/evil').set({ role: 'seller' })));
await t('owner seller bootstraps a new empty company', () =>
  assertSucceeds(db('seller').ref('companies/c9/members/seller').set({ role: 'seller' })));
await t('non-owner cannot bootstrap a company where a seller owner exists', () =>
  assertFails(db('evil').ref('companies/c8/members/evil').set({ role: 'seller' })));

console.log('Manager');
await t('manager reads whole company', () => assertSucceeds(db('mgr').ref(C).get()));
await t('manager reads vault (admin PIN, backup key)', () => assertSucceeds(db('mgr').ref(C + '/vault').get()));
await t('manager cannot change subscription', () =>
  assertFails(db('mgr').ref(C + '/info/expiresAt').set(far * 2)));
await t('manager cannot unsuspend', () => assertFails(db('mgr').ref(C + '/info/status').set('active')));
await t('manager adds employee member', () =>
  assertSucceeds(db('mgr').ref(C + '/members/u3').set({ role: 'employee', employeeId: 'e3' })));
await t('manager cannot create seller member', () =>
  assertFails(db('mgr').ref(C + '/members/u4').set({ role: 'seller' })));
await t('manager cannot delete seller member', () => assertFails(db('mgr').ref(C + '/members/seller').remove()));
await t('manager writes settings/warehouses/employees', async () => {
  await assertSucceeds(db('mgr').ref(C + '/settings/checkIn').set({ from: '07:00', to: '08:00' }));
  await assertSucceeds(db('mgr').ref(C + '/warehouses/w2').set({ name: 'ب' }));
  await assertSucceeds(db('mgr').ref(C + '/employees/e1/salary').set(500));
});
await t('seller renews subscription', () => assertSucceeds(db('seller').ref(C + '/info/expiresAt').set(far * 2)));

console.log('Employee');
await seed();
await t('employee reads info, settings, warehouses', async () => {
  await assertSucceeds(db('u1').ref(C + '/info').get());
  await assertSucceeds(db('u1').ref(C + '/settings').get());
  await assertSucceeds(db('u1').ref(C + '/warehouses').get());
});
await t('employee cannot read vault/admin PIN', () => assertFails(db('u1').ref(C + '/vault').get()));
await t('employee cannot read all employees', () => assertFails(db('u1').ref(C + '/employees').get()));
await t('employee reads own record only', async () => {
  await assertSucceeds(db('u1').ref(C + '/employees/e1').get());
  await assertFails(db('u1').ref(C + '/employees/e2').get());
});
await t('employee cannot raise own salary', () => assertFails(db('u1').ref(C + '/employees/e1/salary').set(9999)));
await t('employee activates own account on a free device', async () => {
  await assertSucceeds(db('u1').ref(C + '/devices/dev1').set('e1'));
  await assertSucceeds(db('u1').ref(C + '/employees/e1').update({ credId: 'k', deviceFingerprint: 'dev1', status: 'approved' }));
});
await t('employee cannot take a device owned by another employee', () =>
  assertFails(db('u1').ref(C + '/devices/dev2').set('e1')));
await t('employee cannot approve another employee', () =>
  assertFails(db('u2').ref(C + '/employees/e1/status').set('approved')));
await t('bypass approved by manager lets employee take the device', async () => {
  await assertSucceeds(db('u1').ref(C + '/deviceBypassRequests/e1').set({ status: 'pending', name: 'أحمد' }));
  await assertFails(db('u1').ref(C + '/deviceBypassRequests/e1/status').set('approved'));
  await assertSucceeds(db('mgr').ref(C + '/deviceBypassRequests/e1/status').set('approved'));
  await assertSucceeds(db('u1').ref(C + '/devices/dev2').set('e1'));
});
await t('employee checks in with server time', () =>
  assertSucceeds(db('u1').ref(C + '/today/e1').update({ dateKey: '2026-01-02', empId: 'e1', checkIn: '2026-01-02T08:10:00Z', inTs: TS, delayMins: 10 })));
await t('employee cannot check in twice the same day', () =>
  assertFails(db('u1').ref(C + '/today/e1').update({ checkIn: '2026-01-02T08:00:00Z', inTs: TS })));
await t('employee cannot fake the time stamp', () =>
  assertFails(db('u1').ref(C + '/today/e1').update({ dateKey: '2026-01-03', checkIn: 'x', inTs: 5 })));
await t('employee checks out after check-in', () =>
  assertSucceeds(db('u1').ref(C + '/today/e1').update({ checkOut: '2026-01-02T16:00:00Z', outTs: TS })));
await t('employee cannot write another employee day', () =>
  assertFails(db('u1').ref(C + '/today/e2').update({ dateKey: '2026-01-05', checkIn: 'x', inTs: TS })));
await t('employee cannot grant self an excuse', () =>
  assertFails(db('u1').ref(C + '/today/e1').update({ excuseCheckout: true })));
await t('employee cannot check out without check-in on a new day', () =>
  assertFails(db('u1').ref(C + '/today/e1').update({ dateKey: '2026-01-09', checkIn: null, inTs: null, checkOut: 'x', outTs: TS })));
await t('employee pushes own record with server time', () =>
  assertSucceeds(db('u1').ref(C + '/records/r9').set({ empId: 'e1', type: 'in', ts: TS, locStatus: 'pending' })));
await t('employee cannot push record for another employee', () =>
  assertFails(db('u1').ref(C + '/records/r10').set({ empId: 'e2', type: 'in', ts: TS })));
await t('employee queries only own records', async () => {
  await assertSucceeds(db('u1').ref(C + '/records').orderByChild('empId').equalTo('e1').get());
  await assertFails(db('u1').ref(C + '/records').orderByChild('empId').equalTo('e2').get());
  await assertFails(db('u1').ref(C + '/records').get());
});
await t('employee requests leave (pending only)', async () => {
  await assertSucceeds(db('u1').ref(C + '/leaves/l1').set({ empId: 'e1', status: 'pending', date: '2026-02-01' }));
  await assertFails(db('u1').ref(C + '/leaves/l3').set({ empId: 'e1', status: 'approved' }));
  await assertFails(db('u1').ref(C + '/leaves/l2').update({ status: 'approved' }));
});
await t('employee starts then completes own mission', async () => {
  await assertSucceeds(db('u1').ref(C + '/missions/m1').update({ status: 'started', startedAt: 'now' }));
  await assertSucceeds(db('u1').ref(C + '/missions/m1').update({ status: 'completed', completedAt: 'now' }));
  await assertFails(db('u2').ref(C + '/missions/m1/status').set('assigned'));
});
await t('employee notifies admin but cannot read admin feed', async () => {
  await assertSucceeds(db('u1').ref(C + '/notifications/admin/n1').set({ message: 'hi' }));
  await assertFails(db('u1').ref(C + '/notifications/admin').get());
});
await t('employee reads own notifications only', async () => {
  await assertSucceeds(db('u1').ref(C + '/notifications/e1').get());
  await assertFails(db('u1').ref(C + '/notifications/e2').get());
});

console.log('Subscription');
await seed({ nameAr: 'شركة', status: 'suspended', expiresAt: far });
await t('suspended: employee can still read info (blocked screen)', () => assertSucceeds(db('u1').ref(C + '/info').get()));
await t('suspended: employee cannot check in', () =>
  assertFails(db('u1').ref(C + '/today/e1').update({ dateKey: '2026-01-02', checkIn: 'x', inTs: TS })));
await t('suspended: manager locked out of data', () => assertFails(db('mgr').ref(C + '/employees').get()));
await t('suspended: seller still manages', () => assertSucceeds(db('seller').ref(C + '/info/status').set('active')));
await seed({ nameAr: 'شركة', status: 'active', expiresAt: Date.now() - 1000 });
await t('expired: manager locked out', () => assertFails(db('mgr').ref(C + '/settings').get()));
await t('expired: employee locked out', () => assertFails(db('u1').ref(C + '/settings').get()));


console.log('Seller app flows');
await seed();
await t('seller seeds a new company in one update after claiming it', async () => {
  const d = db('seller');
  await assertSucceeds(d.ref('companies/c7/members/seller').set({ role: 'seller' }));
  await assertSucceeds(d.ref('companies/c7').update({
    info: { nameAr: 'جديدة', status: 'active', expiresAt: far },
    settings: { checkIn: { from: '08:00', to: '09:00' } },
    vault: { adminPin: '1234', backupKey: 'k7' },
    'warehouses/w1': { name: 'الفرع الرئيسي', pin: '1234', active: true },
    'members/m7': { role: 'manager' },
  }));
});
await t('owner switches off an old manager login in the directory', async () => {
  await env.withSecurityRulesDisabled((ctx) => ctx.database().ref('directory/managers/old').set({ companyId: 'c1', active: true }));
  await assertSucceeds(db('seller').ref('directory/managers/old/active').set(false));
  await assertFails(db('mgr').ref('directory/managers/old/active').set(true));
});
await t('seller restores company data from a backup', () =>
  assertSucceeds(db('seller').ref(C + '/records').set({ r9: { empId: 'e2', type: 'in' } })));
await t('manager cannot remove the seller from the company', () =>
  assertFails(db('mgr').ref(C + '/members/seller').remove()));
await t('manager cannot overwrite the backup key', () =>
  assertFails(db('mgr').ref(C + '/vault/backupKey').set('evil')));
await t('employee cannot read the vault', () => assertFails(db('u2').ref(C + '/vault').get()));
await t('seller deletes a company', () => assertSucceeds(db('seller').ref(C).remove()));

await env.cleanup();
console.log(`\n${passed} passed, ${failed} failed`);
process.exit(failed ? 1 : 0);
