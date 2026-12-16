#!/usr/bin/env python3
# 一键发版：版本号+1 → build → CHANGELOG → commit → push → Release → 复制到 /sdcard
# 用法：
#   python3 scripts/release.py "本次更新说明（可多行）"
#   python3 scripts/release.py --bump-only 6.4.131 "说明"   # 指定版本
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TOKEN = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN") or ""
REPO = "CSHNB6663/TFManager"
VER_FILE = os.path.join(ROOT, "app/src/main/java/com/rootterm/fm/AppVersion.java")
CHANGELOG = os.path.join(ROOT, "dist/CHANGELOG.md")
PHONE_APK_DIR = "/sdcard/Download"


def run(cmd, check=True, capture=False):
    p = subprocess.run(cmd, cwd=ROOT, shell=isinstance(cmd, str),
                       capture_output=capture, text=True)
    if check and p.returncode != 0:
        raise SystemExit("命令失败：%s\n%s" % (cmd, (p.stderr or p.stdout or "")[:800]))
    return p


def bump_version():
    s = open(VER_FILE, encoding="utf-8").read()
    m = re.search(r'NAME\s*=\s*"([0-9]+\.[0-9]+\.[0-9]+)"', s)
    if not m:
        raise SystemExit("找不到版本号")
    old = m.group(1)
    a, b, c = [int(x) for x in old.split(".")]
    c += 1
    new = "%d.%d.%d" % (a, b, c)
    code = a * 10000 + b * 100 + c
    s = re.sub(r'CODE\s*=\s*[0-9]+;', "CODE = %d;" % code, s, count=1)
    s = re.sub(r'NAME\s*=\s*"[0-9.]+";', 'NAME = "%s";' % new, s, count=1)
    open(VER_FILE, "w", encoding="utf-8").write(s)
    print("版本 %s → %s (CODE %d)" % (old, new, code))
    return new


def api(method, url, payload=None, raw=None, ctype=None):
    h = {"Authorization": "Bearer " + TOKEN,
         "Accept": "application/vnd.github+json", "User-Agent": "TF-release"}
    body = None
    if raw is not None:
        body = raw
        h["Content-Type"] = ctype or "application/octet-stream"
    elif payload is not None:
        body = json.dumps(payload).encode()
        h["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=body, headers=h, method=method)
    try:
        with urllib.request.urlopen(req, timeout=180) as r:
            return r.status, r.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()
    except Exception as e:
        return 0, str(e).encode()


def publish_release(ver, note, apk_path):
    tag = "v" + ver
    name = os.path.basename(apk_path)
    st, d = api("POST", "https://api.github.com/repos/%s/%s/releases" % tuple(REPO.split("/")), {
        "tag_name": tag, "target_commitish": "master",
        "name": "TF管理终端 " + tag, "body": note or ("v" + ver),
        "draft": False, "prerelease": False})
    rid = None
    if 200 <= st < 300:
        rid = json.loads(d)["id"]
    else:
        st2, d2 = api("GET", "https://api.github.com/repos/%s/releases/tags/%s" % (REPO, tag))
        if st2 == 200:
            rid = json.loads(d2)["id"]
            print("Release 已存在，复用")
    if not rid:
        raise SystemExit("创建 Release 失败：%s %s" % (st, d[:200]))

    # 同名 asset 先删
    st, d = api("GET", "https://api.github.com/repos/%s/releases/%s/assets" % (REPO, rid))
    if st == 200:
        for a in json.loads(d):
            if a.get("name") == name:
                api("DELETE", "https://api.github.com/repos/%s/releases/assets/%s" % (REPO, a["id"]))

    blob = open(apk_path, "rb").read()
    up = "https://uploads.github.com/repos/%s/releases/%s/assets?name=%s" % (REPO, rid, name)
    for i in range(6):
        st, d = api("POST", up, raw=blob,
                    ctype="application/vnd.android.package-archive")
        if 200 <= st < 300:
            url = json.loads(d).get("browser_download_url", "")
            print("APK 上传成功：", url)
            break
        print("上传第 %d 次失败 HTTP %s" % (i + 1, st))
        time.sleep(4)
    else:
        raise SystemExit("APK 上传失败")
    return "https://github.com/%s/releases/tag/%s" % (REPO, tag)


def main():
    args = sys.argv[1:]
    note = args[-1] if args else "常规更新"
    ver = bump_version()

    print("== 构建…")
    run("rm -rf tools/out", check=False)
    p = run("bash build.sh", check=False, capture=True)
    out = p.stdout + (p.stderr or "")
    if "BUILD OK" not in out:
        raise SystemExit("构建失败：\n" + out[-1500:])
    print([l for l in out.splitlines() if "BUILD OK" in l][-1])

    apk = os.path.join(ROOT, "dist/RootTerm-%s.apk" % ver)
    if not os.path.isfile(apk):
        raise SystemExit("找不到 " + apk)

    # CHANGELOG（防重复标题）
    s = open(CHANGELOG, encoding="utf-8").read() if os.path.exists(CHANGELOG) else "# 更新日志\n\n"
    if ("## v" + ver) not in s:
        anchor = "# 更新日志\n\n"
        s = s.replace(anchor, anchor + "## v%s\n\n%s\n\n" % (ver, note), 1)
        open(CHANGELOG, "w", encoding="utf-8").write(s)

    run(["git", "add", "-A"])
    if run(["git", "diff", "--cached", "--quiet"], check=False).returncode != 0:
        run(["git", "commit", "-q", "-m", "release v%s" % ver])
    print("== 推送…")
    for i in range(6):
        p = run("git push origin master:master", check=False, capture=True)
        if p.returncode == 0:
            print("push 成功（第 %d 次）" % (i + 1)); break
        time.sleep(4)
    else:
        raise SystemExit("push 失败（网络）")

    print("== 发布 Release…")
    page = publish_release(ver, note, apk)

    phone_apk = os.path.join(PHONE_APK_DIR, "TF管理终端-%s.apk" % ver)
    try:
        import shutil
        shutil.copy(apk, phone_apk)
        print("复制到", phone_apk)
    except Exception as e:
        print("复制到 /sdcard 失败：", e)

    print("\n完成：", page)


if __name__ == "__main__":
    main()
