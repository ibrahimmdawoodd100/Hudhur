#!/usr/bin/env python3
"""Builds the app pages from the ORIGINAL web apps (web/original, byte-for-byte copies
of the old Basma site) by applying a short, explicit list of patches.

Every patch is an exact text replacement that must match exactly once, so if the
original changes the build stops instead of silently doing something else.
Nothing else in the pages is touched: screens, texts, logic and data layout stay
exactly as in the old app.

Usage: python3 tools/build_web.py   (Gradle runs it before every build)
"""
import os, re, shutil, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "web", "original")
OUT = os.path.join(ROOT, "web", "build")

OLD_DIRECTORY = '''const DIRECTORY_CONFIG = {
  apiKey: "AIzaSyA569Cn0DbbJ-gZIAEtAI4-Y1qOU9Wzfps",
  authDomain: "signature-7706e.firebaseapp.com",
  databaseURL: "https://signature-7706e-default-rtdb.firebaseio.com",
  projectId: "signature-7706e",
  storageBucket: "signature-7706e.firebasestorage.app",
  messagingSenderId: "25739438341",
  appId: "1:25739438341:web:a394b046ed29d96bd36f6c"
};'''

# 1) The central directory moves from the old project (signature-7706e, untouched)
#    to the new project "hudhur".
NEW_DIRECTORY = '''const DIRECTORY_CONFIG = {
  apiKey: "AIzaSyAU9onvMxNG2NIfUANl-Wd8B65RwWQ9s40",
  authDomain: "hudhur.firebaseapp.com",
  databaseURL: "https://hudhur-default-rtdb.europe-west1.firebasedatabase.app",
  projectId: "hudhur",
  storageBucket: "hudhur.firebasestorage.app",
  messagingSenderId: "501213148597",
  appId: "1:501213148597:web:8cd9908003379a7ac695fc"
};'''

SW = '''<script>
if ('serviceWorker' in navigator) {
  window.addEventListener('load', () => {
    navigator.serviceWorker.register('./sw.js', { scope: './' }).catch(() => {});
  });
}
</script>'''

PATCHES = {
    "employee/index.html": [
        (OLD_DIRECTORY, NEW_DIRECTORY),
        # 2) Shared-hosting companies live in the directory project, whose rules only
        #    let a signed-in member of the company in: use the signed-in directory app.
        ("    if (!firebase.apps.length) firebase.initializeApp(stored.tenantConfig);\n    DB = firebase.database();",
         "    DB = (await basmaTenantApp(stored.tenantConfig, DIRECTORY_CONFIG)).database();"),
        ("    const tenantApp = firebase.initializeApp(record.tenantConfig, 'tenantApp');",
         "    const tenantApp = await basmaTenantApp(record.tenantConfig, DIRECTORY_CONFIG);"),
        # 3) The app is installed, so the website's offline cache is not needed.
        (SW, ""),
    ],
    "manager/index.html": [
        (OLD_DIRECTORY, NEW_DIRECTORY),
        # 6) Before creating an employee's login, the manager "invites" that username in
        #    the directory, so nobody else can attach an account to this company.
        ("  const password=genEmpPassword();\n",
         "  const password=genEmpPassword();\n  await basmaInvite(DIRECTORY_CONFIG, COMPANY_ID, username);\n"),
        ("function initTenantAndLoad(tenantConfig, companyId) {\n  COMPANY_ID = companyId;\n  const tenantApp = firebase.initializeApp(tenantConfig, 'tenantApp');",
         "async function initTenantAndLoad(tenantConfig, companyId) {\n  COMPANY_ID = companyId;\n  const tenantApp = await basmaTenantApp(tenantConfig, DIRECTORY_CONFIG);"),
        (SW, ""),
    ],
    "seller.html": [
        (OLD_DIRECTORY, NEW_DIRECTORY),
        # 4) The seller's own project is locked to signed-in users (see docs): sign in
        #    anonymously before the first read. Works unchanged if that is not enabled.
        ("  DB = firebase.database();\n  checkSellerPin();",
         "  DB = firebase.database();\n  basmaSellerAuth().then(checkSellerPin);"),
        # 5) Reading a shared company needs its manager's sign-in (same as the
        #    seller's existing writeSharedAsManager does for writes).
        # 6) Same for a new manager login of an existing shared company.
        ("    const username = genUsername(c.info.nameEn, c.info.nameAr);\n    const password = genPassword();\n",
         "    const username = genUsername(c.info.nameEn, c.info.nameAr);\n    const password = genPassword();\n"
         "    try { await writeSharedAsManager(cid, `companies/${cid}/dirInvites`, { [username]: true }); } catch (e) {}\n"),
        ("      const tApp = firebase.initializeApp(c.info.tenantConfig, tempAppName);",
         "      const tApp = await basmaSellerTenantApp(c, tempAppName, DIRECTORY_CONFIG, DIRECTORY_EMAIL_DOMAIN);"),
        ("    const tenantApp = firebase.initializeApp(tenantConfig, tempAppName);",
         "    const tenantApp = await basmaSellerTenantApp(c, tempAppName, DIRECTORY_CONFIG, DIRECTORY_EMAIL_DOMAIN);"),
    ],
}

CF = re.compile(r"<script>\(function\(\)\{function c\(\).*?cdn-cgi/challenge-platform.*?</script>", re.S)


def main():
    if os.path.isdir(OUT):
        shutil.rmtree(OUT)
    shutil.copytree(SRC, OUT)
    for rel, patches in PATCHES.items():
        path = os.path.join(OUT, rel)
        text = open(path, encoding="utf-8").read()
        for old, new in patches:
            n = text.count(old)
            if n != 1:
                sys.exit(f"build_web: patch for {rel} matched {n} times:\n{old[:120]}")
            text = text.replace(old, new)
        # A Cloudflare snippet the hosting added when the page was saved; not app code.
        text = CF.sub("", text)
        if "signature-7706e" in text:
            sys.exit(f"build_web: {rel} still points at the old project")
        open(path, "w", encoding="utf-8").write(text)
    for d in ("employee", "manager"):
        os.remove(os.path.join(OUT, d, "sw.js"))
    print("build_web: pages built in", OUT)


if __name__ == "__main__":
    main()
