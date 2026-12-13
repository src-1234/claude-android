#!/usr/bin/env bash
# 一键发布到 GitHub：建仓库 → 推源码 → 建 Release → 上传 APK
# 用法：GITHUB_TOKEN=ghp_xxx ./publish.sh
set -euo pipefail

: "${GITHUB_TOKEN:?请先设置 GITHUB_TOKEN（需要 repo 权限的 Personal Access Token）}"
REPO="${REPO:-claude-android}"
APK="${APK:-Claude-v1.0.apk}"
TAG="${TAG:-v1.0.0}"
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

OWNER=$(curl -sS -H "Authorization: token $GITHUB_TOKEN" https://api.github.com/user \
  | python3 -c 'import sys,json;print(json.load(sys.stdin)["login"])')
echo "账号：$OWNER  仓库：$REPO"

# 1) 创建仓库（已存在会返回 422，忽略）
curl -sS -o /dev/null -X POST https://api.github.com/user/repos \
  -H "Authorization: token $GITHUB_TOKEN" -H "Accept: application/vnd.github+json" \
  -d "{\"name\":\"$REPO\",\"description\":\"Claude 安卓客户端（仅 Android，APK 见 Releases）\",\"private\":false,\"auto_init\":true}" || true

# 2) 推送源码
if [ ! -d .git ]; then git init -q; fi
git add -A
git rm -r --cached build >/dev/null 2>&1 || true
git -c user.name="$OWNER" -c user.email="$OWNER@users.noreply.github.com" commit -qm "Claude Android v1.0" || true
git branch -M main
git remote remove origin >/dev/null 2>&1 || true
git remote add origin "https://${GITHUB_TOKEN}@github.com/${OWNER}/${REPO}.git"
git push -q -u origin main --force

# 3) 创建 Release
BODY='{"tag_name":"'"$TAG"'","name":"Claude '"$TAG"'（Android）","body":"- 仅支持 Android（Android 6.0+）\\n- 主界面 1:1 复刻，内置 Key，安装即用\\n- 默认 Opus 5.5 Medium，可在输入框右下角切换模型\\n- 流式回复、多轮上下文","draft":false,"prerelease":false}'
REL=$(curl -sS -X POST "https://api.github.com/repos/${OWNER}/${REPO}/releases" \
  -H "Authorization: token $GITHUB_TOKEN" -H "Accept: application/vnd.github+json" -d "$BODY")
RID=$(printf '%s' "$REL" | python3 -c 'import sys,json;d=json.load(sys.stdin);print(d.get("id",""))')
if [ -z "$RID" ]; then echo "创建 Release 失败：$REL"; exit 1; fi

# 4) 上传 APK
curl -sS -X POST "https://uploads.github.com/repos/${OWNER}/${REPO}/releases/${RID}/assets?name=${APK}" \
  -H "Authorization: token $GITHUB_TOKEN" \
  -H "Content-Type: application/vnd.android.package-archive" \
  --data-binary "@${APK}" \
  | python3 -c 'import sys,json;d=json.load(sys.stdin);print("下载地址：",d.get("browser_download_url") or d)'

echo "发布完成：https://github.com/${OWNER}/${REPO}/releases/tag/${TAG}"