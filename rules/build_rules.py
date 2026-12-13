#!/usr/bin/env python3
"""Generates database.rules.json (Realtime Database security rules).

The SAME rules file is deployed to:
  * the central directory project (directory/, seller/, and companies/ for
    "shared" hosting), and
  * every company's own Firebase project ("dedicated" hosting).

Roles inside a company live at companies/{cid}/members/{authUid}:
  {role: 'seller' | 'manager' | 'employee', employeeId?: '<employees key>'}
Run:  python3 rules/build_rules.py
"""
import json, os

C = "root.child('companies/'+$cid"
M = f"{C}+'/members/'+auth.uid)"
ROLE = f"{M}.child('role').val()"
IS_MEMBER = f"(auth != null && {M}.exists())"
IS_SELLER = f"(auth != null && {ROLE} == 'seller')"
IS_MANAGER_ONLY = f"(auth != null && {ROLE} == 'manager')"
MY_EMP = f"{M}.child('employeeId').val()"
IS_EMP = f"(auth != null && {ROLE} == 'employee')"
SUB_OK = (f"({C}+'/info/status').val() != 'suspended' && "
          f"(!{C}+'/info/expiresAt').exists() || {C}+'/info/expiresAt').val() == 0 || "
          f"{C}+'/info/expiresAt').val() > now))")
# manager or seller; managers are blocked when the subscription is off
IS_MGR = f"({IS_SELLER} || ({IS_MANAGER_ONLY} && {SUB_OK}))"
EMP_OK = f"({IS_EMP} && {SUB_OK})"
OWNER = "(auth != null && root.child('seller/owner').val() == auth.uid)"
ME = lambda var: f"({EMP_OK} && {MY_EMP} == {var})"
Q_OWN = f"({EMP_OK} && query.orderByChild == 'empId' && query.equalTo == {MY_EMP})"
# employee creating their own pending item (excuse / leave)
OWN_CREATE = (f"({EMP_OK} && !data.exists() && newData.child('empId').val() == {MY_EMP} "
              f"&& newData.child('status').val() == 'pending')")

def dir_node():
    return {"$uid": {
        ".read": f"auth != null && (auth.uid == $uid || {OWNER})",
        ".write": f"auth != null && ((auth.uid == $uid && !data.exists()) || {OWNER})",
    }}

# today/{eid}: one check-in and one check-out per day, written field by field.
DAY_CHANGED = "newData.parent().child('dateKey').val() != data.parent().child('dateKey').val()"
def today_field(extra="true"):
    return {".write": f"{IS_MGR} || ({ME('$eid')} && (!data.exists() || {DAY_CHANGED}) && ({extra}))"}

today_eid = {
    ".read": f"{IS_MGR} || {ME('$eid')}",
    ".write": IS_MGR,
    "dateKey": {".write": f"{IS_MGR} || {ME('$eid')}"},
    "empId": {".write": f"{IS_MGR} || ({ME('$eid')} && newData.val() == $eid)"},
    "empName": {".write": f"{IS_MGR} || {ME('$eid')}"},
    "warehouseId": {".write": f"{IS_MGR} || {ME('$eid')}"},
    "warehouseName": {".write": f"{IS_MGR} || {ME('$eid')}"},
    "checkIn": today_field("!newData.exists() || newData.parent().child('inTs').val() == now"),
    "inTs": today_field("!newData.exists() || newData.val() == now"),
    "locationName": today_field(),
    "delayMins": today_field(),
    "checkOut": today_field("!newData.exists() || (newData.parent().child('outTs').val() == now && "
                            "(newData.parent().child('checkIn').exists() || newData.parent().child('excuseCheckout').val() == true))"),
    "outTs": today_field("!newData.exists() || newData.val() == now"),
    # set only by the manager; the employee may only clear them on a new day
    "excuseCheckout": today_field("!newData.exists()"),
    "status": today_field("!newData.exists()"),
    "leaveDate": today_field("!newData.exists()"),
    "lat": today_field(), "lng": today_field(),
}

def own_collection(employee_fields=None):
    node = {
        ".read": f"{IS_MGR} || {Q_OWN}",
        "$k": {
            ".read": f"{IS_MGR} || ({EMP_OK} && data.child('empId').val() == {MY_EMP})",
            ".write": f"{IS_MGR} || {OWN_CREATE}",
        },
        ".indexOn": ["empId", "status"],
    }
    if employee_fields:
        node["$k"].update(employee_fields)
    return node

company = {
    ".read": IS_MGR,
    ".write": IS_SELLER,
    "members": {
        ".read": IS_MGR,
        ".indexOn": ["employeeId"],
        "$uid": {
            ".read": "auth != null && auth.uid == $uid",
            ".write": (
                # bootstrap: the seller claims an empty company
                f"(auth != null && auth.uid == $uid && !data.parent().exists() && newData.child('role').val() == 'seller' "
                f"&& (!root.child('seller/owner').exists() || {OWNER})) || "
                # a manager adds/removes employees and managers, never sellers
                f"({IS_MANAGER_ONLY} && {SUB_OK} && data.child('role').val() != 'seller' && "
                f"(!newData.exists() || newData.child('role').val() == 'employee' || newData.child('role').val() == 'manager'))"
            ),
        },
    },
    "info": {".read": IS_MEMBER},
    "vault": {".read": IS_MGR, "backupKey": {".write": f"{IS_MANAGER_ONLY} && {SUB_OK} && !data.exists()"}},
    "settings": {".read": f"{IS_MGR} || {EMP_OK}", ".write": IS_MGR},
    "warehouses": {".read": f"{IS_MGR} || {EMP_OK}", ".write": IS_MGR},
    "employees": {
        ".read": IS_MGR,
        ".write": IS_MGR,
        ".indexOn": ["empId", "status", "deviceFingerprint"],
        "$eid": {
            ".read": f"{IS_MGR} || {ME('$eid')}",
            "credId": {".write": ME('$eid')},
            "deviceFingerprint": {".write": f"{ME('$eid')} && newData.parent().parent().parent().child('devices/'+newData.val()).val() == $eid"},
            "status": {".write": f"{ME('$eid')} && data.val() == 'pending_activation' && newData.val() == 'approved'"},
        },
    },
    # one physical device -> one employee (replaces the old client-side check)
    "devices": {
        ".read": IS_MGR,
        ".write": IS_MGR,
        "$fp": {
            ".read": IS_MEMBER,
            ".write": (f"{ME('newData.val()')} && (!data.exists() || data.val() == {MY_EMP} || "
                       f"{C}+'/deviceBypassRequests/'+{MY_EMP}+'/status').val() == 'approved')"),
        },
    },
    "deviceBypassRequests": {
        ".read": IS_MGR, ".write": IS_MGR,
        "$eid": {
            ".read": ME('$eid'),
            ".write": (f"{ME('$eid')} && ((newData.exists() && newData.child('status').val() == 'pending' && "
                       f"(!data.exists() || data.child('status').val() != 'approved')) || "
                       f"(!newData.exists() && data.child('status').val() == 'approved'))"),
        },
    },
    "today": {".read": IS_MGR, ".write": IS_MGR, "$eid": today_eid},
    "records": {
        ".read": f"{IS_MGR} || {Q_OWN}",
        ".write": IS_MGR,
        ".indexOn": ["empId", "locStatus"],
        "$rid": {
            ".read": f"{IS_MGR} || ({EMP_OK} && data.child('empId').val() == {MY_EMP})",
            ".write": (f"{IS_MGR} || ({EMP_OK} && !data.exists() && newData.child('empId').val() == {MY_EMP} && "
                       f"newData.child('ts').val() == now)"),
        },
    },
    "notifications": {
        ".read": IS_MGR, ".write": IS_MGR,
        "admin": {"$nid": {".write": f"{IS_MGR} || ({EMP_OK} && !data.exists())"}},
        "$eid": {".read": f"{IS_MGR} || {ME('$eid')}", ".write": f"{IS_MGR} || {ME('$eid')}"},
    },
    "excuses": own_collection(),
    "leaves": own_collection(),
    "missions": own_collection({
        "status": {".write": f"{IS_MGR} || ({EMP_OK} && data.parent().child('empId').val() == {MY_EMP} && "
                             "((data.val() == 'assigned' && newData.val() == 'started') || (data.val() == 'started' && newData.val() == 'completed')))"},
        "startedAt": {".write": f"{IS_MGR} || ({EMP_OK} && data.parent().child('empId').val() == {MY_EMP} && !data.exists())"},
        "completedAt": {".write": f"{IS_MGR} || ({EMP_OK} && data.parent().child('empId').val() == {MY_EMP} && !data.exists())"},
    }),
    "todayPartialLeave": {".read": IS_MGR, ".write": IS_MGR, "$eid": {".read": f"{IS_MGR} || {ME('$eid')}"}},
    "partialLeaveRecords": {".read": IS_MGR, ".write": IS_MGR,
                            "$eid": {".read": f"{IS_MGR} || {ME('$eid')}", ".write": f"{IS_MGR} || {ME('$eid')}"}},
    "private_messages": {".read": IS_MGR, ".write": IS_MGR},
    "activation_tokens": {".read": IS_MGR, ".write": IS_MGR},
}
# employee reads a mission/leave/excuse list via query; the employee's own
# record of today's partial leave uses ME as well.

rules = {"rules": {
    "directory": {"managers": dir_node(), "employees": dir_node()},
    "seller": {
        ".read": OWNER, ".write": OWNER,
        "owner": {".read": "auth != null",
                  ".write": "auth != null && !data.exists() && newData.val() == auth.uid"},
    },
    "companies": {"$cid": company},
}}

out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "database.rules.json")
with open(out, "w", encoding="utf-8") as f:
    json.dump(rules, f, ensure_ascii=False, indent=2)
print("wrote", os.path.normpath(out))
