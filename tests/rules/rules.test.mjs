import { initializeTestEnvironment, assertSucceeds, assertFails } from '@firebase/rules-unit-testing';
import { doc, setDoc, getDoc, updateDoc, deleteDoc, writeBatch, collection, query, where, getDocs, serverTimestamp, increment, Timestamp, addDoc } from 'firebase/firestore';
import fs from 'fs';

const env = await initializeTestEnvironment({ projectId: 'hudhur-test',
  firestore: { rules: fs.readFileSync(new URL('../../firestore.rules', import.meta.url), 'utf8'), host: '127.0.0.1', port: 8080 } });

const future = Timestamp.fromMillis(Date.now() + 30*864e5);
const past = Timestamp.fromMillis(Date.now() - 864e5);
const local = new Date(Date.now() + 180*60000);
const ymd = local.getUTCFullYear()*10000 + (local.getUTCMonth()+1)*100 + local.getUTCDate();
const ym = Math.floor(ymd/100);
const B = { lat: 24.7136, lng: 46.6753 };

async function seed() {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async ctx => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'platformAdmins/admin'), { name: 'A' });
    await setDoc(doc(db, 'companies/c1'), { name: 'C1', status: 'active', plan: 'basic', expiresAt: future, maxEmployees: 2, employeeCount: 1, tzOffsetMin: 180, lastAdded: 'emp1', lastRemoved: '' });
    await setDoc(doc(db, 'companies/c2'), { name: 'C2', status: 'active', plan: 'basic', expiresAt: future, maxEmployees: 5, employeeCount: 0, tzOffsetMin: 180, lastAdded: '', lastRemoved: '' });
    await setDoc(doc(db, 'companies/c1/branches/b1'), { name: 'HQ', lat: B.lat, lng: B.lng, cosLat: Math.cos(B.lat*Math.PI/180), radiusM: 150, active: true, shift: {start:'08:00', end:'16:00', graceMin:10} });
    await setDoc(doc(db, 'users/mgr1'), { companyId: 'c1', role: 'manager', name: 'M', active: true, deviceId: null, branchId: '' });
    await setDoc(doc(db, 'users/mgr2'), { companyId: 'c2', role: 'manager', name: 'M2', active: true, deviceId: null, branchId: '' });
    await setDoc(doc(db, 'users/emp1'), { companyId: 'c1', role: 'employee', name: 'E', active: true, deviceId: null, branchId: 'b1', allowRemote: false });
  });
}
const as = uid => env.authenticatedContext(uid).firestore();
const punch = (type, lat=B.lat, lng=B.lng, extra={}) => ({ uid: 'emp1', name: 'E', branchId: 'b1', type, at: serverTimestamp(), ym, ymd, lat, lng, accuracyM: 5, remote: false, deviceId: 'dev1', note: '', manual: false, by: 'emp1', ...extra });

let pass = 0, fail = 0;
async function t(name, p) { try { await p; console.log('PASS', name); pass++; } catch (e) { console.log('FAIL', name, e.message.split('\n')[0]); fail++; } }

await seed();
const e = as('emp1'), m = as('mgr1'), m2 = as('mgr2'), anon = env.unauthenticatedContext().firestore(), stranger = as('nobody'), admin = as('admin');

await t('anon cannot read company', assertFails(getDoc(doc(anon, 'companies/c1'))));
await t('stranger cannot read company', assertFails(getDoc(doc(stranger, 'companies/c1'))));
await t('other company manager cannot read c1', assertFails(getDoc(doc(m2, 'companies/c1'))));
await t('employee reads own company', assertSucceeds(getDoc(doc(e, 'companies/c1'))));
await t('employee cannot list users', assertFails(getDocs(query(collection(e, 'users'), where('companyId','==','c1')))));
await t('manager lists own users', assertSucceeds(getDocs(query(collection(m, 'users'), where('companyId','==','c1')))));
await t('manager cannot list other company users', assertFails(getDocs(query(collection(m, 'users'), where('companyId','==','c2')))));
await t('employee punch before device bind fails', assertFails(setDoc(doc(e, `companies/c1/attendance/${ymd}_emp1_in`), punch('in'))));
await t('employee binds device', assertSucceeds(updateDoc(doc(e, 'users/emp1'), { deviceId: 'dev1' })));
await t('employee cannot rebind device', assertFails(updateDoc(doc(e, 'users/emp1'), { deviceId: 'dev2' })));
await t('employee cannot change own role', assertFails(updateDoc(doc(e, 'users/emp1'), { role: 'manager' })));
await t('checkout before checkin fails', assertFails(setDoc(doc(e, `companies/c1/attendance/${ymd}_emp1_out`), punch('out'))));
await t('punch outside geofence fails', assertFails(setDoc(doc(e, `companies/c1/attendance/${ymd}_emp1_in`), punch('in', B.lat+0.01))));
await t('punch with wrong device fails', assertFails(setDoc(doc(e, `companies/c1/attendance/${ymd}_emp1_in`), punch('in', B.lat, B.lng, {deviceId:'x'}))));
await t('back-dated punch fails', assertFails(setDoc(doc(e, `companies/c1/attendance/${ymd}_emp1_in`), punch('in', B.lat, B.lng, {at: past}))));
await t('punch with wrong date id fails', assertFails(setDoc(doc(e, `companies/c1/attendance/20200101_emp1_in`), punch('in', B.lat, B.lng, {ymd: 20200101, ym: 202001}))));
await t('punch for another uid fails', assertFails(setDoc(doc(e, `companies/c1/attendance/${ymd}_mgr1_in`), punch('in', B.lat, B.lng, {uid:'mgr1'}))));
await t('valid check-in inside zone (100m)', assertSucceeds(setDoc(doc(e, `companies/c1/attendance/${ymd}_emp1_in`), punch('in', B.lat+0.0009))));
await t('second check-in same day fails', assertFails(setDoc(doc(e, `companies/c1/attendance/${ymd}_emp1_in`), punch('in'))));
await t('valid check-out', assertSucceeds(setDoc(doc(e, `companies/c1/attendance/${ymd}_emp1_out`), punch('out'))));
await t('employee cannot delete punch', assertFails(deleteDoc(doc(e, `companies/c1/attendance/${ymd}_emp1_in`))));
await t('employee reads own attendance', assertSucceeds(getDocs(query(collection(e, 'companies/c1/attendance'), where('uid','==','emp1'), where('ym','==',ym)))));
await t('employee cannot read all attendance', assertFails(getDocs(query(collection(e, 'companies/c1/attendance'), where('ym','==',ym)))));
await t('manager reads day attendance', assertSucceeds(getDocs(query(collection(m, 'companies/c1/attendance'), where('ymd','==',ymd)))));
await t('manager manual punch', assertSucceeds(setDoc(doc(m, `companies/c1/attendance/20261201_emp1_in`), { uid:'emp1', name:'E', branchId:'b1', type:'in', at: Timestamp.now(), ym:202612, ymd:20261201, lat:0,lng:0,accuracyM:0,remote:false,deviceId:'',note:'forgot',manual:true,by:'mgr1' })));
await t('manager cannot forge non-manual punch', assertFails(setDoc(doc(m, `companies/c1/attendance/20261202_emp1_in`), { uid:'emp1', name:'E', branchId:'b1', type:'in', at: Timestamp.now(), ym:202612, ymd:20261202, lat:0,lng:0,accuracyM:0,remote:false,deviceId:'',note:'',manual:false,by:'emp1' })));
await t('manager cannot extend subscription', assertFails(updateDoc(doc(m, 'companies/c1'), { expiresAt: Timestamp.fromMillis(Date.now()+1e12) })));
await t('manager cannot raise employee limit', assertFails(updateDoc(doc(m, 'companies/c1'), { maxEmployees: 999 })));
await t('manager edits company name', assertSucceeds(updateDoc(doc(m, 'companies/c1'), { name: 'New', contactPhone: '1', tzOffsetMin: 180 })));
await t('manager clears employee device', assertSucceeds(updateDoc(doc(m, 'users/emp1'), { deviceId: null })));
await t('manager cannot set employee device', assertFails(updateDoc(doc(m, 'users/emp1'), { deviceId: 'zzz' })));
await t('manager cannot promote employee', assertFails(updateDoc(doc(m, 'users/emp1'), { role: 'manager' })));
await t('other-company manager cannot edit emp1', assertFails(updateDoc(doc(m2, 'users/emp1'), { name: 'x' })));
// seats
const addEmp = (db, uid) => { const b = writeBatch(db); b.set(doc(db, `users/${uid}`), { companyId:'c1', role:'employee', name:'N', active:true, deviceId:null, branchId:'b1' }); b.update(doc(db,'companies/c1'), { employeeCount: increment(1), lastAdded: uid }); return b.commit(); };
await t('manager adds employee with seat', assertSucceeds(addEmp(m, 'emp2')));
await t('manager blocked at seat limit', assertFails(addEmp(m, 'emp3')));
await t('manager cannot create user without counter', assertFails(setDoc(doc(m, 'users/emp4'), { companyId:'c1', role:'employee', name:'N', active:true, deviceId:null, branchId:'b1' })));
await t('manager cannot create a manager', assertFails((() => { const b = writeBatch(m); b.set(doc(m, 'users/x9'), { companyId:'c1', role:'manager', name:'N', active:true, deviceId:null }); b.update(doc(m,'companies/c1'), { employeeCount: increment(1), lastAdded: 'x9' }); return b.commit(); })()));
await t('manager cannot fake decrement', assertFails(updateDoc(doc(m, 'companies/c1'), { employeeCount: increment(-1), lastRemoved: 'emp2' })));
await t('manager removes employee with decrement', assertSucceeds((() => { const b = writeBatch(m); b.delete(doc(m,'users/emp2')); b.update(doc(m,'companies/c1'), { employeeCount: increment(-1), lastRemoved: 'emp2' }); return b.commit(); })()));
// requests
const req = { uid:'emp1', name:'E', type:'leave', fromYmd: ymd, toYmd: ymd+1, reason:'sick', status:'pending', managerNote:'', createdAt: serverTimestamp(), decidedAt: null };
await t('employee creates request', assertSucceeds(setDoc(doc(e, 'companies/c1/requests/r1'), req)));
await t('employee cannot self-approve', assertFails(setDoc(doc(e, 'companies/c1/requests/r2'), { ...req, status:'approved' })));
await t('employee cannot approve existing', assertFails(updateDoc(doc(e, 'companies/c1/requests/r1'), { status:'approved', managerNote:'', decidedAt: serverTimestamp() })));
await t('manager approves', assertSucceeds(updateDoc(doc(m, 'companies/c1/requests/r1'), { status:'approved', managerNote:'ok', decidedAt: serverTimestamp() })));
await t('employee cannot post announcement', assertFails(addDoc(collection(e, 'companies/c1/announcements'), { title:'x', body:'y', by:'E', createdAt: serverTimestamp() })));
await t('manager posts announcement', assertSucceeds(addDoc(collection(m, 'companies/c1/announcements'), { title:'x', body:'y', by:'M', createdAt: serverTimestamp() })));
await t('manager cannot read payments', assertFails(getDocs(collection(m, 'payments'))));
await t('platform admin lists companies', assertSucceeds(getDocs(collection(admin, 'companies'))));
await t('manager cannot list companies', assertFails(getDocs(collection(m, 'companies'))));
await t('platform admin extends subscription', assertSucceeds(updateDoc(doc(admin, 'companies/c1'), { expiresAt: future })));
await t('nobody can make themselves platform admin', assertFails(setDoc(doc(stranger, 'platformAdmins/nobody'), { x: 1 })));
// expired company
await env.withSecurityRulesDisabled(ctx => updateDoc(doc(ctx.firestore(), 'companies/c1'), { expiresAt: past }));
await env.withSecurityRulesDisabled(ctx => deleteDoc(doc(ctx.firestore(), `companies/c1/attendance/${ymd}_emp1_in`)));
await env.withSecurityRulesDisabled(ctx => updateDoc(doc(ctx.firestore(), 'users/emp1'), { deviceId: 'dev1' }));
await t('expired subscription blocks punches', assertFails(setDoc(doc(e, `companies/c1/attendance/${ymd}_emp1_in`), punch('in'))));
await env.withSecurityRulesDisabled(ctx => updateDoc(doc(ctx.firestore(), 'companies/c1'), { expiresAt: future, status: 'suspended' }));
await t('suspended company blocks punches', assertFails(setDoc(doc(e, `companies/c1/attendance/${ymd}_emp1_in`), punch('in'))));
await env.withSecurityRulesDisabled(ctx => updateDoc(doc(ctx.firestore(), 'companies/c1'), { status: 'active' }));
await env.withSecurityRulesDisabled(ctx => updateDoc(doc(ctx.firestore(), 'users/emp1'), { active: false }));
await t('deactivated employee blocked', assertFails(setDoc(doc(e, `companies/c1/attendance/${ymd}_emp1_in`), punch('in'))));
await env.withSecurityRulesDisabled(ctx => updateDoc(doc(ctx.firestore(), 'users/emp1'), { active: true, allowRemote: true }));
await t('remote employee can punch away from branch', assertSucceeds(setDoc(doc(e, `companies/c1/attendance/${ymd}_emp1_in`), punch('in', 21.5, 39.2, {remote:true}))));

console.log(`\n${pass} passed, ${fail} failed`);
await env.cleanup();
process.exit(fail ? 1 : 0);
