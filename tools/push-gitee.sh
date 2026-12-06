#!/usr/bin/env bash
# 把工作区镜像到 Gitee。
#
# 为什么需要这个脚本：GitHub 上的仓库是 SHA-256 对象格式（建库时选的，之后改不了），
# 而 Gitee 只支持 SHA-1，两边无法直接互相 fetch/push（会报 mismatched algorithms）。
# 所以这里维护一个 SHA-1 的镜像仓库 .gitee-mirror，用同一份工作树提交后推到 Gitee。
#
# 用法：
#   export GITEE_TOKEN=xxxxx
#   tools/push-gitee.sh ["提交说明"]
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
MIRROR="$ROOT/.gitee-mirror"
REPO="${GITEE_REPO:-Foxelf-Studio/WBCheckin}"
MSG="${1:-sync from github}"

if [ -z "${GITEE_TOKEN:-}" ]; then
  echo "请先 export GITEE_TOKEN=<Gitee 私人令牌>" >&2
  exit 1
fi

if [ ! -d "$MIRROR/.git" ]; then
  echo "初始化镜像仓库：$MIRROR"
  mkdir -p "$MIRROR"
  git -C "$MIRROR" init -q --object-format=sha1
  git -C "$MIRROR" config user.name "Foxelf-Studio"
  git -C "$MIRROR" config user.email "Foxelf-Studio@users.noreply.github.com"
  git -C "$MIRROR" branch -M main
fi

# 用 git archive 导出当前提交（自动遵守 .gitignore），保证两边文件一致
find "$MIRROR" -mindepth 1 -maxdepth 1 ! -name .git -exec rm -rf {} +
git -C "$ROOT" archive HEAD | tar -x -C "$MIRROR"

git -C "$MIRROR" add -A
if git -C "$MIRROR" diff --cached --quiet; then
  echo "镜像已是最新，无需提交"
else
  git -C "$MIRROR" commit -q -m "$MSG"
fi

# 用一次性带 token 的地址推送，推完把 remote 换回干净地址，避免 token 留在 .git/config
git -C "$MIRROR" push "https://oauth2:${GITEE_TOKEN}@gitee.com/${REPO}.git" main
git -C "$MIRROR" remote set-url origin "https://gitee.com/${REPO}.git" 2>/dev/null || true
git -C "$MIRROR" config branch.main.remote origin
git -C "$MIRROR" config branch.main.merge refs/heads/main

echo "已同步到 https://gitee.com/${REPO}"
